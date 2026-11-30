package com.alondra1.app.data.telemetry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Optional usage statistics (analytics spec §3–§6), the same as the Web app: off by default, on only when the person
 * turns them on in Settings → Privacy. Sends counts of actions, never content: event names and fixed values from the
 * server's registry (alondra1-backend internal/analytics/registry.go). The installation id is random, made only after
 * opting in, and deleted when turning it off; nothing is queued before consent. Sending never blocks the app: a bounded
 * queue, batches, backoff, and the oldest events dropped under pressure.
 */
class Telemetry(
    private val store: Store,
    private val transport: Transport?,
    private val version: String,
    private val scope: CoroutineScope?,
    private val now: () -> Instant = Instant::now,
    /** Signed in now: recorded events remember it (analytics spec §3.2: before signing in stays a guest's). */
    private val signedIn: () -> Boolean = { false },
) {
    /** Where the choice, the random id and the queue are kept (SharedPreferences in the app). */
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String?)
        /** Written before returning (the crash marker: the process ends right after). */
        fun putNow(key: String, value: String?) = put(key, value)
    }

    /**
     * Sends one batch: Accepted, Invalid (refused as invalid: drop) or Retry (later, after [retryAfterSeconds]).
     * [asAccount]: with the account's token (events recorded signed in); otherwise without one, also when signed in now.
     */
    interface Transport {
        suspend fun send(body: JsonObject, asAccount: Boolean): Outcome
    }

    sealed interface Outcome {
        data object Accepted : Outcome
        data object Invalid : Outcome
        data class Retry(val retryAfterSeconds: Long? = null) : Outcome
    }

    /** The events this app sends and their allowed values (a subset of the server registry). */
    sealed class Event(val name: String, val props: Map<String, Any> = emptyMap()) {
        data object Enabled : Event("telemetry_enabled")
        data class Launched(val first: Boolean) : Event("app_launched", mapOf("first_launch" to first))
        data object SessionStarted : Event("session_started")
        data class TaskCreated(val view: String) : Event("task_created", mapOf("view" to view))
        data object TaskCompleted : Event("task_completed")
        data object TaskReopened : Event("task_reopened")
        data object TaskDeleted : Event("task_deleted")
        data object ListCreated : Event("list_created")
        data class GateShown(val gate: String) : Event("magic_gate_shown", mapOf("gate" to gate))
        data class GateDismissed(val gate: String) : Event("magic_gate_dismissed", mapOf("gate" to gate))
        data class GateClicked(val gate: String, val action: String) : Event("magic_gate_clicked", mapOf("gate" to gate, "action" to action))
        data class PlanResult(val result: String) : Event("magic_plan_result", mapOf("result" to result))
        data class SharedListCreated(val mode: String) : Event("shared_list_created", mapOf("mode" to mode))
        data object SharedListJoined : Event("shared_list_joined")
        data object RegistrationStarted : Event("registration_start")
        /** A crash (§4 app quality): fatal = the app ended. No message, stack or file. */
        data class Crashed(val kind: String) : Event("app_crashed", mapOf("kind" to kind))
        data class RegistrationDone(val newAccount: Boolean) : Event("registration_done", mapOf("kind" to if (newAccount) "new_account" else "existing_account"))
    }

    private val lock = Mutex()
    private var queue: MutableList<JsonObject> = load()
    private var session: Pair<String, Instant>? = null
    private var timer: Job? = null
    private var backoffSeconds = 0L

    val enabled: Boolean get() = store.get(ENABLED) == "on"

    /** Turns statistics on (a new random installation id) or off (deletes the queue and the id). */
    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        if (on) {
            store.put(ENABLED, "on")
            store.put(INSTALLATION, UUID.randomUUID().toString())
            track(Event.Enabled)
            track(Event.Launched(first = true))
        } else {
            store.put(ENABLED, null)
            store.put(INSTALLATION, null)
            store.put(QUEUE, null)
            synchronized(this) { queue = mutableListOf() }
            timer?.cancel(); timer = null
        }
    }

    /**
     * The app is crashing: remembers when and in which session (only with statistics on), so the next start can count it
     * in that session. Called from the uncaught-exception handler: writes synchronously and never throws.
     */
    fun crashing() {
        runCatching {
            if (!enabled) return
            val id = synchronized(this) { session?.first } ?: return
            store.putNow(CRASH, "${now().truncatedTo(ChronoUnit.SECONDS)} $id")
        }
    }

    /** At start: a crash the last run left behind is recorded with its own session and time, then forgotten. */
    fun recordPreviousCrash() {
        val marker = store.get(CRASH) ?: return
        store.put(CRASH, null)
        val installation = store.get(INSTALLATION) ?: return
        if (!enabled) return
        val (at, id) = marker.split(" ", limit = 2).let { runCatching { Instant.parse(it[0]) to it[1] }.getOrNull() } ?: return
        if (at.isBefore(now().minus(MAX_AGE_DAYS, ChronoUnit.DAYS))) return
        synchronized(this) {
            val current = session
            session = id to at
            push(installation, Event.Crashed("fatal"), at)
            session = current
        }
        schedule(30)
    }

    /** Records one event if statistics are on (never otherwise). */
    fun track(event: Event) {
        if (!enabled) return
        val installation = store.get(INSTALLATION) ?: return
        val at = now()
        synchronized(this) {
            val current = session
            if (current == null || java.time.Duration.between(current.second, at).toMinutes() >= SESSION_IDLE_MINUTES) {
                session = UUID.randomUUID().toString() to at
                if (event !is Event.SessionStarted) push(installation, Event.SessionStarted, at)
            }
            session = session!!.first to at
            push(installation, event, at)
        }
        schedule(if (queue.size >= 20) 0 else 30)
    }

    private fun push(installation: String, event: Event, at: Instant) {
        queue += buildJsonObject {
            put("schema_version", 1)
            put("event_id", UUID.randomUUID().toString())
            put("event_name", event.name)
            put("occurred_at", at.truncatedTo(ChronoUnit.SECONDS).toString())
            put("installation_id", installation)
            put("session_id", session!!.first)
            put("platform", "android")
            put("app_version", appVersion())
            if (event.props.isNotEmpty()) put("properties", JsonObject(event.props.mapValues { (_, v) -> primitive(v) }))
            if (signedIn()) put(ACCOUNT, true) // local only, removed before sending
        }
        if (queue.size > MAX_QUEUE) queue = queue.takeLast(MAX_QUEUE).toMutableList() // the oldest go first
        save()
    }

    private fun primitive(v: Any): JsonElement = when (v) {
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    private fun appVersion(): String = version.replace(Regex("[^0-9A-Za-z.+-]"), "-").take(32).ifEmpty { "dev" }

    private fun schedule(delaySeconds: Long) {
        val scope = scope ?: return
        if (timer?.isActive == true || !enabled || transport == null) return
        timer = scope.launch {
            delay(maxOf(delaySeconds, backoffSeconds) * 1000)
            timer = null
            flush()
        }
    }

    /** Sends what is queued, a batch at a time. Failures keep the events for later (bounded); never throws. */
    suspend fun flush() {
        val transport = transport ?: return
        lock.withLock {
            while (enabled) {
                // One kind per batch: events recorded as a guest go without the account, signed-in ones with it.
                val batch = synchronized(this) {
                    val asAccount = queue.firstOrNull()?.containsKey(ACCOUNT) == true
                    queue.take(BATCH).takeWhile { it.containsKey(ACCOUNT) == asAccount }
                }
                if (batch.isEmpty()) return
                val asAccount = batch.first().containsKey(ACCOUNT)
                val wire = batch.map { JsonObject(it - ACCOUNT) }
                // Recorded signed in but signed out since: never relabelled as a guest's; dropped.
                val outcome = if (asAccount && !signedIn()) Outcome.Invalid
                    else runCatching { transport.send(buildJsonObject { put("events", JsonArray(wire)) }, asAccount) }.getOrElse { Outcome.Retry() }
                when (outcome) {
                    Outcome.Accepted, Outcome.Invalid -> {
                        // Accepted, or refused as invalid: either way these events are done (never retried forever).
                        synchronized(this) { queue = queue.drop(batch.size).toMutableList(); save() }
                        backoffSeconds = 0
                    }
                    is Outcome.Retry -> {
                        val next = minOf(maxOf(backoffSeconds * 2, 30), 30 * 60L)
                        backoffSeconds = maxOf(outcome.retryAfterSeconds ?: 0, next)
                        schedule(backoffSeconds)
                        return
                    }
                }
            }
        }
    }

    /** What is waiting to be sent (tests and diagnostics). */
    fun pending(): List<JsonObject> = synchronized(this) { queue.toList() }

    private fun load(): MutableList<JsonObject> {
        if (store.get(ENABLED) != "on") return mutableListOf()
        val cutoff = now().minus(MAX_AGE_DAYS, ChronoUnit.DAYS)
        return runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(store.get(QUEUE) ?: "[]").let { it as JsonArray }.map { it.jsonObject }
                .filter { e -> runCatching { Instant.parse(e["occurred_at"]!!.jsonPrimitive.content) }.getOrNull()?.isAfter(cutoff) == true }
                .toMutableList()
        }.getOrElse { mutableListOf() }
    }

    private fun save() = store.put(QUEUE, JsonArray(queue).toString())

    companion object {
        const val ENABLED = "telemetry"
        const val INSTALLATION = "telemetry_installation"
        const val QUEUE = "telemetry_queue"
        const val CRASH = "telemetry_crash"
        private const val ACCOUNT = "_account"
        private const val MAX_QUEUE = 1000
        private const val MAX_AGE_DAYS = 7L
        private const val BATCH = 50
        private const val SESSION_IDLE_MINUTES = 30L

        /** The view a new task was added in, as the registry names it. */
        fun viewOf(view: com.alondra1.app.domain.SmartView?): String = when (view) {
            com.alondra1.app.domain.SmartView.MY_DAY -> "myday"
            com.alondra1.app.domain.SmartView.IMPORTANT -> "important"
            com.alondra1.app.domain.SmartView.PLANNED -> "planned"
            null -> "list"
            else -> "other"
        }
    }
}
