package com.alondra1.app.data.repository

import android.content.Context
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.ApiException
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.domain.Frequency
import com.alondra1.app.domain.SharedLists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** Where this device keeps an account's shared lists: one protected document per account. */
interface SharedListsCache {
    fun load(account: String): String?
    fun save(account: String, document: String)
    fun delete(account: String)
}

class MemorySharedListsCache : SharedListsCache {
    val documents = mutableMapOf<String, String>()
    override fun load(account: String) = documents[account]
    override fun save(account: String, document: String) { documents[account] = document }
    override fun delete(account: String) { documents.remove(account) }
}

/**
 * The copy in the app's no-backup storage (never in a device backup or transfer), encrypted with a key in the Android
 * Keystore (androidx.security EncryptedFile, as the session's EncryptedSharedPreferences); one file per account, named
 * by a hash of its id.
 */
class EncryptedFileSharedListsCache(private val context: Context) : SharedListsCache {
    private val dir = java.io.File(context.noBackupFilesDir, "shared-lists").apply { mkdirs() }
    private val key by lazy {
        androidx.security.crypto.MasterKey.Builder(context).setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
    }

    private fun file(account: String) = java.io.File(dir, MessageDigest.getInstance("SHA-256").digest(account.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(32) + ".bin")

    private fun encrypted(f: java.io.File) = androidx.security.crypto.EncryptedFile.Builder(context, f, key,
        androidx.security.crypto.EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB).build()

    override fun load(account: String): String? = file(account).takeIf { it.exists() }?.let { f ->
        runCatching { encrypted(f).openFileInput().use { it.readBytes().decodeToString() } }.getOrNull()
    }

    override fun save(account: String, document: String) {
        val f = file(account)
        f.delete() // EncryptedFile writes only new files
        encrypted(f).openFileOutput().use { it.write(document.encodeToByteArray()) }
    }

    override fun delete(account: String) { file(account).delete() }
}

/** One list as this device has it: the server's copy with queued changes laid over it. */
data class SharedListCopy(
    val detail: SharedLists.Detail, val tasks: List<SharedLists.Task>, val progress: SharedLists.Progress?, val invites: List<SharedLists.Invite>,
    val syncedAt: String, val pendingTaskIds: Set<String>,
)

/**
 * Shared lists over the cloud API (shared lists spec V2.1 §3): no space header, access comes from list membership
 * only; nothing from the person's own lists is sent.
 *
 * This device keeps a copy per account (§3.5), with the same rules as the Web and Windows apps: lists, people, tasks
 * (refreshed with the change cursor), progress, invitations and opened comment threads can be read offline; ticks, new
 * tasks and comments made offline wait in a queue and are sent in order. The copy holds the server's data only and the
 * queue is laid over it when read, so a change the server refuses (access ended, role changed, task deleted) simply
 * disappears, with a notice saying which and why. Lists the account lost are removed at the next successful refresh; a
 * device that stays offline keeps its copy until then. Logging out deletes it.
 */
class SharedListsRepository(
    private val api: ApiClient,
    private val session: SessionStore,
    private val cache: SharedListsCache = MemorySharedListsCache(),
    private val now: () -> Instant = Instant::now,
) {
    val signedIn get() = session.state.value.signedIn

    /** The last request could not reach the server. */
    var offline = false
        private set

    @Serializable
    data class Op(val id: String, val listId: String, val at: String, val kind: String, val taskId: String, val state: String? = null,
        val body: JsonObject? = null, val thread: String = "")

    @Serializable
    data class ListDoc(val detail: JsonObject, val tasks: List<JsonObject>, val seq: Long, val progress: JsonObject? = null,
        val invites: JsonArray = JsonArray(emptyList()), val syncedAt: String)

    @Serializable
    data class Doc(
        val lists: List<JsonObject> = emptyList(), val cache: Map<String, ListDoc> = emptyMap(), val threads: Map<String, List<JsonObject>> = emptyMap(),
        val queue: List<Op> = emptyList(), val notices: List<String> = emptyList(), val syncedAt: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Mutex()
    private var loaded: Pair<String, Doc>? = null

    private fun account(): String? = session.userId()

    private suspend fun doc(): Doc {
        val account = account() ?: return Doc()
        loaded?.takeIf { it.first == account }?.let { return it.second }
        val d = withContext(Dispatchers.IO) { cache.load(account) }?.let { runCatching { json.decodeFromString(Doc.serializer(), it) }.getOrNull() } ?: Doc()
        loaded = account to d
        return d
    }

    private suspend fun save(d: Doc) {
        val account = account() ?: return
        loaded = account to d
        withContext(Dispatchers.IO) { cache.save(account, json.encodeToString(Doc.serializer(), d)) }
    }

    private fun id(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun path(listId: String, rest: String = "") = "/v1/shared-lists/${id(listId)}$rest"
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun isNetwork(e: Throwable) = (e is ApiException && e.isNetwork) || e is java.io.IOException
    private fun refused(e: Throwable) = e is ApiException && !e.isNetwork && e.status in 400..499 && e.status !in setOf(401, 408, 429)

    // ---- status ----

    suspend fun pending(): Int = doc().queue.size
    suspend fun notices(): List<String> = doc().notices
    suspend fun dismissNotices() = lock.withLock { save(doc().copy(notices = emptyList())) }
    private fun Doc.notice(text: String) = copy(notices = (notices + text).takeLast(20))

    // ---- reading ----

    suspend fun cachedLists(): List<SharedLists.SharedList> = doc().lists.map(SharedLists::parseList)

    /** The list as cached with queued changes on top; null when it was never opened on this device. */
    suspend fun cached(listId: String): SharedListCopy? {
        val d = doc()
        val cached = d.cache[listId] ?: return null
        val detail = SharedLists.parseDetail(cached.detail)
        val me = detail.members.firstOrNull { it.isMe }
        val tasks = cached.tasks.map(SharedLists::parseTask).filterNot { it.deleted }.toMutableList()
        val pending = mutableSetOf<String>()
        for (op in d.queue.filter { it.listId == listId }) {
            when (op.kind) {
                "task" -> if (tasks.none { it.id == op.taskId }) {
                    val content = op.body?.get("task") as? JsonObject
                    val t = SharedLists.parseTask(buildJsonObject {
                        put("id", op.taskId); put("version", 0); put("deleted", false); put("state", "not_started")
                        content?.let { put("task", it) }
                        op.body?.str("assignee_user_id")?.let { put("assignee_user_id", it) }
                    })
                    tasks += if (detail.list.mode == SharedLists.Mode.INDIVIDUAL && me?.role == SharedLists.Role.PARTICIPANT) t.copy(myState = SharedLists.State.NOT_STARTED) else t
                    pending += op.taskId
                }
                "state" -> {
                    val i = tasks.indexOfFirst { it.id == op.taskId }
                    if (i >= 0) {
                        val state = SharedLists.state(op.state) ?: SharedLists.State.NOT_STARTED
                        tasks[i] = if (detail.list.mode == SharedLists.Mode.INDIVIDUAL) tasks[i].copy(myState = state) else tasks[i].copy(state = state)
                        pending += op.taskId
                    }
                }
                "comment" -> {
                    val i = tasks.indexOfFirst { it.id == op.taskId }
                    if (i >= 0) tasks[i] = tasks[i].copy(commentCount = tasks[i].commentCount + 1)
                }
            }
        }
        var progress = cached.progress?.let(SharedLists::parseProgress)
        // Common lists count tasks, so their progress follows the queued ticks; individual progress is the server's.
        if (detail.list.mode != SharedLists.Mode.INDIVIDUAL)
            progress = SharedLists.Progress(tasks.count { it.state == SharedLists.State.COMPLETED }, tasks.size, progress?.people.orEmpty())
        val invites = SharedLists.parseInvites(buildJsonObject { put("invites", cached.invites) })
        return SharedListCopy(detail, tasks, progress, invites, cached.syncedAt, pending)
    }

    private fun threadKey(listId: String, taskId: String, thread: String) = "$listId|$taskId|$thread"

    /** A comment thread as cached plus queued comments (thread: the participant the owner reads, or ""). */
    suspend fun cachedThread(listId: String, taskId: String, thread: String): List<SharedLists.Comment>? {
        val d = doc()
        val cached = d.threads[threadKey(listId, taskId, thread)]
        val queued = d.queue.filter { it.kind == "comment" && it.listId == listId && it.taskId == taskId && it.thread == thread }.map { op ->
            SharedLists.Comment(op.body?.str("id").orEmpty(), if (op.body?.str("kind") == "submission") SharedLists.CommentKind.SUBMISSION else SharedLists.CommentKind.COMMENT,
                op.body?.str("body").orEmpty(), "you", true, "", pending = true)
        }
        if (cached == null && queued.isEmpty()) return null
        return cached.orEmpty().map(SharedLists::parseComment) + queued
    }

    // ---- refreshing ----

    /** Sends queued changes, then refreshes the lists; lists no longer available leave this device. Offline: the copy. */
    suspend fun lists(): List<SharedLists.SharedList> = lock.withLock {
        replayLocked()
        try {
            // An answer without the list (a Wi-Fi sign-in page, a proxy) is not the server's: never prune on it.
            val lists = (api.call("GET", "/v1/shared-lists")["lists"] as? JsonArray ?: throw java.io.IOException("not the shared-list API")).filterIsInstance<JsonObject>()
            val ids = lists.mapNotNull { it.str("id") }.toSet()
            var d = doc()
            for (old in d.lists) old.str("id")?.takeIf { it !in ids }?.let { d = d.forget(it, old.str("name")) }
            save(d.copy(lists = lists, syncedAt = now().toString()))
            offline = false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (!isNetwork(e)) throw e
            offline = true
        }
        cachedLists()
    }

    /**
     * Refreshes one list (people, tasks changed since the cached change number, progress, owners' invitations). Null when
     * the account can no longer open it (it then leaves this device); offline, the cached copy.
     */
    suspend fun refresh(listId: String): SharedListCopy? = lock.withLock {
        replayLocked()
        try {
            val d = doc()
            val cached = d.cache[listId]
            val detail = api.call("GET", path(listId)).takeIf { it.str("id") == listId } ?: throw java.io.IOException("not the shared-list API")
            val tasks = linkedMapOf<String, JsonObject>()
            cached?.tasks?.forEach { tasks[it.str("id").orEmpty()] = it }
            var seq = cached?.seq ?: 0L
            for (page in 0 until 100) {
                val feed = api.call("GET", path(listId, "/tasks?after=$seq"))
                (feed["tasks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach { t ->
                    val tid = t.str("id").orEmpty()
                    if ((t["deleted"] as? JsonPrimitive)?.booleanOrNull == true) tasks.remove(tid) else tasks[tid] = t
                }
                seq = (feed["seq"] as? JsonPrimitive)?.longOrNull ?: seq
                if ((feed["has_more"] as? JsonPrimitive)?.booleanOrNull != true) break
            }
            val progress = api.call("GET", path(listId, "/progress"))
            val invites = if (detail.str("role") == "owner") (api.call("GET", path(listId, "/invites"))["invites"] as? JsonArray) ?: JsonArray(emptyList()) else JsonArray(emptyList())
            val ordered = tasks.values.sortedBy { (it["seq"] as? JsonPrimitive)?.longOrNull ?: 0 }
            save(d.copy(cache = d.cache + (listId to ListDoc(detail, ordered, seq, progress, invites, now().toString()))))
            offline = false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            when {
                e is ApiException && e.status == 404 -> {
                    val d = doc()
                    save(d.forget(listId, d.lists.firstOrNull { it.str("id") == listId }?.str("name")))
                    return@withLock null
                }
                isNetwork(e) -> offline = true
                else -> throw e
            }
        }
        cached(listId)
    }

    suspend fun refreshThread(listId: String, taskId: String, thread: String): List<SharedLists.Comment> = lock.withLock {
        replayLocked()
        try {
            val out = api.call("GET", path(listId, "/tasks/${id(taskId)}/comments") + (thread.takeIf { it.isNotEmpty() }?.let { "?user_id=" + id(it) } ?: ""))
            val d = doc()
            save(d.copy(threads = d.threads + (threadKey(listId, taskId, thread) to (out["comments"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>())))
            offline = false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (!isNetwork(e)) throw e
            offline = true
        }
        cachedThread(listId, taskId, thread).orEmpty()
    }

    /** Removes a list from the copy with its threads and queued changes (a notice when some were waiting). */
    private fun Doc.forget(listId: String, name: String?): Doc {
        val dropped = queue.count { it.listId == listId }
        val next = copy(queue = queue.filterNot { it.listId == listId }, cache = cache - listId, threads = threads.filterKeys { !it.startsWith("$listId|") },
            lists = lists.filterNot { it.str("id") == listId })
        return if (dropped == 0) next else next.notice("You no longer have access to “${name ?: "a shared list"}”; $dropped ${if (dropped == 1) "change was" else "changes were"} not applied.")
    }

    // ---- changes that work offline ----

    private suspend fun enqueue(op: Op) = lock.withLock {
        val d = doc()
        // A newer tick of the same task replaces an older one that has not been sent.
        val queue = if (op.kind == "state") d.queue.filterNot { it.kind == "state" && it.listId == op.listId && it.taskId == op.taskId } else d.queue
        save(d.copy(queue = queue + op))
    }

    private fun op(listId: String, kind: String, taskId: String, state: String? = null, body: JsonObject? = null, thread: String = "") =
        Op(UUID.randomUUID().toString(), listId, now().toString(), kind, taskId, state, body, thread)

    suspend fun setState(listId: String, taskId: String, state: SharedLists.State) {
        enqueue(op(listId, "state", taskId, state = state.wire))
        replay()
    }

    /** Adds a task; with a due date (YYYY-MM-DD) it may repeat (the server makes each next instance, §3.1). Returns its id. */
    suspend fun addTask(list: SharedLists.SharedList, title: String, assigneeUserId: String?, dueDate: String? = null, repeat: Frequency? = null): String {
        val taskId = UUID.randomUUID().toString().replace("-", "")
        enqueue(op(list.id, "task", taskId, body = buildJsonObject {
            put("id", taskId)
            put("task", buildJsonObject {
                put("title", title.trim())
                if (!dueDate.isNullOrBlank()) {
                    put("dueDate", dueDate)
                    if (repeat != null) put("recurrence", buildJsonObject { put("frequency", repeat.name); put("interval", 1) })
                }
            })
            if (list.mode == SharedLists.Mode.ASSIGNED && !assigneeUserId.isNullOrEmpty()) put("assignee_user_id", assigneeUserId)
            if (list.mode == SharedLists.Mode.INDIVIDUAL) put("publish_to", JsonArray(listOf(JsonPrimitive("all"))))
        }))
        replay()
        return taskId
    }

    /** Writes a comment (or the participant's submission note); thread: the participant the owner writes to, or "". */
    suspend fun addComment(listId: String, taskId: String, text: String, submission: Boolean, forUser: String?) {
        enqueue(op(listId, "comment", taskId, thread = forUser.orEmpty(), body = buildJsonObject {
            put("id", UUID.randomUUID().toString())
            put("body", text.trim())
            if (submission) put("kind", "submission")
            if (forUser != null) put("user_id", forUser)
        }))
        replay()
    }

    /** Sends queued changes in order. */
    suspend fun replay() = lock.withLock { replayLocked() }

    private suspend fun replayLocked() {
        while (true) {
            val op = doc().queue.firstOrNull() ?: return
            var sent: JsonObject? = null
            var notice: String? = null
            try {
                when (op.kind) {
                    "state" -> api.call("PUT", path(op.listId, "/tasks/${id(op.taskId)}/state"), buildJsonObject { put("state", op.state) })
                    "task" -> api.call("POST", path(op.listId, "/tasks"), op.body)
                    else -> sent = api.call("POST", path(op.listId, "/tasks/${id(op.taskId)}/comments"), op.body)
                }
                offline = false
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (!refused(e)) { offline = isNetwork(e); return } // offline, signed out or busy: keep it for later
                val why = if ((e as ApiException).status == 404) "the list or the task is no longer available to you." else e.message.orEmpty()
                notice = "${describe(doc(), op)}: $why"
            }
            var d = doc()
            d = d.copy(queue = d.queue.filterNot { it.id == op.id })
            if (notice != null) d = d.notice(notice)
            // A sent comment joins the cached thread as the server answered it; ticks and tasks come back with the next refresh.
            val key = threadKey(op.listId, op.taskId, op.thread)
            if (sent != null && d.threads.containsKey(key)) d = d.copy(threads = d.threads + (key to d.threads[key].orEmpty() + sent))
            save(d)
        }
    }

    private fun describe(d: Doc, op: Op): String {
        val title = if (op.kind == "task") (op.body?.get("task") as? JsonObject)?.str("title")
            else d.cache[op.listId]?.tasks?.firstOrNull { it.str("id") == op.taskId }?.let { (it["task"] as? JsonObject)?.str("title") }
        val t = title ?: "a task"
        return when (op.kind) {
            "state" -> "Your tick on “$t” was not applied"
            "task" -> "“$t” was not added"
            else -> "Your comment on “$t” was not sent"
        }
    }

    /** Before logging out: sends what it can, then deletes this device's copy. */
    suspend fun forgetThisDevice() {
        runCatching { replay() }
        val account = account() ?: return
        lock.withLock {
            loaded = null
            withContext(Dispatchers.IO) { cache.delete(account) }
        }
    }

    // ---- online only ----

    /** Which shared-list emails the account gets (§3.7). */
    suspend fun emailPrefs(): SharedLists.EmailPrefs = SharedLists.parseEmailPrefs(api.call("GET", "/v1/shared-lists/notifications"))

    /** Saves the preferences with this device's time zone, for the morning due-today email. */
    suspend fun setEmailPrefs(p: SharedLists.EmailPrefs, timeZone: String = java.time.ZoneId.systemDefault().id) {
        api.call("PUT", "/v1/shared-lists/notifications", buildJsonObject {
            put("assigned", p.assigned); put("feedback", p.feedback); put("due", p.due); put("digest", p.digest); put("time_zone", timeZone)
        })
    }

    suspend fun setMuted(listId: String, muted: Boolean) { api.call("PUT", path(listId, "/mute"), buildJsonObject { put("muted", muted) }) }

    suspend fun create(name: String, mode: SharedLists.Mode): SharedLists.SharedList = SharedLists.parseList(api.call("POST", "/v1/shared-lists",
        buildJsonObject { put("id", UUID.randomUUID().toString()); put("name", name.trim()); put("mode", mode.wire) }))

    /** Removes the repeat rule from the newest instance (owners and editors); earlier instances keep their history. */
    suspend fun stopRepeating(listId: String, task: SharedLists.Task) {
        val content = JsonObject((task.content ?: buildJsonObject { put("title", task.title) }) - "recurrence")
        api.call("PATCH", path(listId, "/tasks/${id(task.id)}"), buildJsonObject { put("base_version", task.version); put("task", content) })
    }

    private fun comments(listId: String, taskId: String) = path(listId, "/tasks/${id(taskId)}/comments")

    /** One comment thread straight from the server (see [refreshThread] for the cached one). */
    suspend fun comments(listId: String, taskId: String, forUser: String?) =
        SharedLists.parseComments(api.call("GET", comments(listId, taskId) + (forUser?.let { "?user_id=" + id(it) } ?: "")))

    suspend fun deleteComment(listId: String, taskId: String, commentId: String) { api.call("DELETE", comments(listId, taskId) + "/" + id(commentId)) }

    /** Reopens a participant's task with the reason; the server adds it to their thread as a correction request. */
    suspend fun askForCorrections(listId: String, taskId: String, userId: String, reason: String) {
        api.call("PUT", path(listId, "/tasks/${id(taskId)}/state"), buildJsonObject {
            put("state", "in_progress"); put("user_id", userId); put("reason", reason.trim().take(500))
        })
    }

    suspend fun deleteTask(listId: String, taskId: String) { api.call("DELETE", path(listId, "/tasks/${id(taskId)}")) }

    suspend fun invite(listId: String, email: String, role: SharedLists.Role) {
        api.call("POST", path(listId, "/invites"), buildJsonObject { put("email", email.trim()); put("role", role.wire) })
    }

    suspend fun revokeInvite(listId: String, inviteId: String) { api.call("DELETE", path(listId, "/invites/${id(inviteId)}")) }

    /** Removes a member (owner), or with the caller's own id leaves the list. */
    suspend fun removeMember(listId: String, userId: String) { api.call("DELETE", path(listId, "/members/${id(userId)}")) }

    suspend fun delete(listId: String) { api.call("DELETE", path(listId)) }

    suspend fun preview(token: String) =
        SharedLists.parsePreview(api.call("POST", "/v1/shared-list-invites/preview", buildJsonObject { put("token", token) }))

    suspend fun accept(token: String) =
        SharedLists.parseList(api.call("POST", "/v1/shared-list-invites/accept", buildJsonObject { put("token", token) }))

    suspend fun decline(token: String) { api.call("POST", "/v1/shared-list-invites/decline", buildJsonObject { put("token", token) }) }
}
