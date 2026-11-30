package com.alondra1.app.data

import com.alondra1.app.data.telemetry.MemoryTelemetryStore
import com.alondra1.app.data.telemetry.Telemetry
import com.alondra1.app.data.telemetry.Telemetry.Event
import com.alondra1.app.data.telemetry.Telemetry.Outcome
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Optional usage statistics on Android (analytics spec §3–§6, ANA-04): the same rules as the Web app. */
class TelemetryTest {
    private var clock = Instant.parse("2026-11-30T09:00:00Z")
    private val store = MemoryTelemetryStore()
    private val sent = mutableListOf<JsonObject>()
    private val asAccount = mutableListOf<Boolean>()
    private var answer: Outcome = Outcome.Accepted
    private var signedIn = false
    private val transport = object : Telemetry.Transport {
        override suspend fun send(body: JsonObject, asAccount: Boolean): Outcome { sent += body; this@TelemetryTest.asAccount += asAccount; return answer }
    }
    private fun telemetry() = Telemetry(store, transport, "0.1.0-dev (42)", null, { clock }, { signedIn })
    private fun names(t: Telemetry) = t.pending().map { it["event_name"]!!.jsonPrimitive.content }

    @Test fun offByDefaultNothingIsQueuedOrKept() {
        val t = telemetry()
        t.track(Event.TaskCreated("myday"))
        assertTrue(t.pending().isEmpty())
        assertNull(store.get(Telemetry.INSTALLATION))
    }

    @Test fun turningOnMakesARandomIdAndRecordsOnlyRegistryValues() {
        val t = telemetry()
        t.setEnabled(true)
        t.track(Event.TaskCreated("list"))
        assertEquals(listOf("session_started", "telemetry_enabled", "app_launched", "task_created"), names(t))
        val e = t.pending().last()
        assertEquals("android", e["platform"]!!.jsonPrimitive.content)
        assertEquals("0.1.0-dev--42-", e["app_version"]!!.jsonPrimitive.content) // only safe characters, at most 32
        assertEquals("list", e["properties"]!!.jsonObject["view"]!!.jsonPrimitive.content)
        assertTrue(Regex("[0-9a-f-]{36}").matches(e["installation_id"]!!.jsonPrimitive.content))
        assertEquals("2026-11-30T09:00:00Z", e["occurred_at"]!!.jsonPrimitive.content)
        assertEquals(setOf("schema_version", "event_id", "event_name", "occurred_at", "installation_id", "session_id", "platform", "app_version", "properties"), e.keys)
    }

    @Test fun batchesAreSentAcceptedOrInvalidAreDoneRetryKeeps() = runBlocking {
        val t = telemetry()
        t.setEnabled(true)
        answer = Outcome.Retry()
        t.flush()
        assertEquals(3, t.pending().size)
        answer = Outcome.Accepted
        t.flush()
        assertTrue(t.pending().isEmpty())
        assertEquals(3, sent.last()["events"]!!.jsonArray.size)
        t.track(Event.TaskCompleted)
        answer = Outcome.Invalid
        t.flush()
        assertTrue("refused as invalid: dropped, never retried forever", t.pending().isEmpty())
    }

    @Test fun moreThanFiftyGoInSeveralBatches() = runBlocking {
        val t = telemetry()
        t.setEnabled(true)
        repeat(60) { t.track(Event.TaskCompleted) }
        t.flush()
        assertEquals(listOf(50, 13), sent.map { it["events"]!!.jsonArray.size })
    }

    @Test fun turningOffDeletesTheQueueAndTheIdAndStopsRecording() {
        val t = telemetry()
        t.setEnabled(true)
        t.setEnabled(false)
        assertTrue(t.pending().isEmpty())
        assertNull(store.get(Telemetry.INSTALLATION))
        assertNull(store.get(Telemetry.QUEUE))
        t.track(Event.TaskDeleted)
        assertTrue(t.pending().isEmpty())
        t.setEnabled(true)
        assertTrue("a new random number after opting in again", store.get(Telemetry.INSTALLATION) != null)
    }

    @Test fun aNewSessionAfterThirtyIdleMinutes() {
        val t = telemetry()
        t.setEnabled(true)
        clock = clock.plus(Duration.ofMinutes(10)); t.track(Event.TaskCompleted)
        clock = clock.plus(Duration.ofMinutes(31)); t.track(Event.TaskCompleted)
        val sessions = t.pending().map { it["session_id"]!!.jsonPrimitive.content }.distinct()
        assertEquals(2, sessions.size)
        assertEquals(2, names(t).count { it == "session_started" })
    }

    @Test fun theQueueSurvivesARestartButNotForAWeek() {
        telemetry().apply { setEnabled(true) }
        assertEquals(3, telemetry().pending().size)
        clock = clock.plus(Duration.ofDays(8))
        assertTrue(telemetry().pending().isEmpty())
    }

    @Test fun beforeSigningInStaysAGuestsAndTheSignInGoesWithTheAccount() = runBlocking {
        // Analytics spec §3.2, §3.3: queued as a guest, sent without the account even after signing in.
        val t = telemetry()
        t.setEnabled(true)
        t.track(Event.TaskCreated("myday"))
        t.track(Event.RegistrationStarted)
        signedIn = true
        t.track(Event.RegistrationDone(newAccount = false))
        t.flush()
        assertEquals(listOf(false, true), asAccount)
        val names = sent.map { b -> b["events"]!!.jsonArray.map { it.jsonObject["event_name"]!!.jsonPrimitive.content } }
        assertEquals(listOf("session_started", "telemetry_enabled", "app_launched", "task_created", "registration_start"), names[0])
        assertEquals(listOf("registration_done"), names[1])
        assertEquals("existing_account", sent[1]["events"]!!.jsonArray[0].jsonObject["properties"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
        assertTrue("the local flag is never sent", sent.none { it.toString().contains("\"_account\"") })
    }

    @Test fun signedInEventsAreDroppedAfterSigningOutNotRelabelled() = runBlocking {
        signedIn = true
        val t = telemetry()
        t.setEnabled(true)
        signedIn = false
        t.flush()
        assertTrue(sent.isEmpty())
        assertTrue(t.pending().isEmpty())
    }

    @Test fun aFatalCrashIsCountedAtTheNextStartInItsOwnSessionAndTime() {
        // Analytics spec §4 app quality: a marker as the app crashes, counted when it starts again.
        val t = telemetry()
        t.crashing()
        assertNull("off: nothing is remembered", store.get(Telemetry.CRASH))
        t.setEnabled(true)
        val crashedSession = t.pending().last()["session_id"]!!.jsonPrimitive.content
        t.crashing()
        clock = clock.plus(Duration.ofHours(3))
        val next = telemetry()
        next.recordPreviousCrash()
        assertNull(store.get(Telemetry.CRASH))
        val crash = next.pending().single { it["event_name"]!!.jsonPrimitive.content == "app_crashed" }
        assertEquals(crashedSession, crash["session_id"]!!.jsonPrimitive.content)
        assertEquals("2026-11-30T09:00:00Z", crash["occurred_at"]!!.jsonPrimitive.content)
        assertEquals("fatal", crash["properties"]!!.jsonObject["kind"]!!.jsonPrimitive.content)
        next.recordPreviousCrash()
        assertEquals("counted once", 1, next.pending().count { it["event_name"]!!.jsonPrimitive.content == "app_crashed" })
    }

    @Test fun aCrashOlderThanAWeekIsNotSent() {
        val t = telemetry()
        t.setEnabled(true)
        t.crashing()
        clock = clock.plus(Duration.ofDays(8))
        val next = telemetry()
        next.recordPreviousCrash()
        assertTrue(next.pending().none { it["event_name"]!!.jsonPrimitive.content == "app_crashed" })
    }

    @Test fun theViewOfANewTask() {
        assertEquals("myday", Telemetry.viewOf(com.alondra1.app.domain.SmartView.MY_DAY))
        assertEquals("planned", Telemetry.viewOf(com.alondra1.app.domain.SmartView.PLANNED))
        assertEquals("list", Telemetry.viewOf(null))
        assertEquals("other", Telemetry.viewOf(com.alondra1.app.domain.SmartView.ALL))
    }
}
