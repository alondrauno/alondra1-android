package com.alondra1.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.TestSupport
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.data.repository.SharedListsRepository
import com.alondra1.app.domain.Frequency
import com.alondra1.app.domain.SharedLists
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Shared-task comments, repeats and corrections as the backend contract defines them (shared lists spec V2.1 §3.1, §3.4). */
@RunWith(AndroidJUnit4::class)
class SharedListsRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repo: SharedListsRepository

    @Before fun setUp() {
        server.start()
        val session = SessionStore.inMemory(TestSupport.context(), "shared-${System.nanoTime()}")
        session.saveTokens(buildJsonObject {
            put("access_token", "token"); put("refresh_token", "refresh")
            put("user", buildJsonObject { put("id", "u1"); put("email", "owner@example.com") })
        })
        repo = SharedListsRepository(ApiClient(server.url("/").toString(), session), session)
    }

    @After fun tearDown() { server.shutdown() }

    private fun ok(body: String = "{}") = MockResponse().setResponseCode(200).setBody(body)
    private fun sent(): Pair<String, JsonObject?> = server.takeRequest().let { r ->
        "${r.method} ${r.path}" to r.body.readUtf8().takeIf { it.isNotEmpty() }?.let { Json.parseToJsonElement(it).jsonObject }
    }

    @Test fun repeatsCommentsAndCorrections() = runBlocking {
        val list = SharedLists.SharedList("l", "Training", SharedLists.Mode.INDIVIDUAL, SharedLists.Role.OWNER, 3, 1)
        repeat(9) { server.enqueue(ok()) }

        repo.addTask(list, " Run ", null, "2026-12-07", Frequency.Weekly)
        val (_, add) = sent()
        val task = add!!["task"]!!.jsonObject
        assertEquals("2026-12-07", task["dueDate"]!!.jsonPrimitive.content)
        assertEquals("Weekly", task["recurrence"]!!.jsonObject["frequency"]!!.jsonPrimitive.content)
        repo.addTask(list, "Read", null, null, Frequency.Weekly)
        assertNull("no repeat without a due date", sent().second!!["task"]!!.jsonObject["recurrence"])

        val t = SharedLists.parseTask(Json.parseToJsonElement("""{"id":"run-20261207","version":2,"deleted":false,
            "task":{"title":"Run","dueDate":"2026-12-07","recurrence":{"frequency":"Weekly","interval":1}}}""").jsonObject)
        repo.stopRepeating("l", t)
        val (patch, body) = sent()
        assertEquals("PATCH /v1/shared-lists/l/tasks/run-20261207", patch)
        assertEquals(2, body!!["base_version"]!!.jsonPrimitive.int)
        assertEquals("2026-12-07", body["task"]!!.jsonObject["dueDate"]!!.jsonPrimitive.content)
        assertNull(body["task"]!!.jsonObject["recurrence"])

        repo.comments("l", "t", "u-ana")
        assertEquals("GET /v1/shared-lists/l/tasks/t/comments?user_id=u-ana", sent().first)
        repo.addComment("l", "t", " Good start ", submission = false, forUser = "u-ana")
        val (_, first) = sent()
        repo.addComment("l", "t", "Done", submission = true, forUser = null)
        val (_, second) = sent()
        assertEquals("Good start", first!!["body"]!!.jsonPrimitive.content)
        assertEquals("u-ana", first["user_id"]!!.jsonPrimitive.content)
        assertNull(first["kind"])
        assertEquals("submission", second!!["kind"]!!.jsonPrimitive.content)
        assertNull(second["user_id"])
        assertNotEquals("each comment has its own id, so a retry cannot post twice", first["id"], second["id"])

        repo.askForCorrections("l", "t", "u-ana", "x".repeat(600))
        val (put, ask) = sent()
        assertEquals("PUT /v1/shared-lists/l/tasks/t/state", put)
        assertEquals("in_progress", ask!!["state"]!!.jsonPrimitive.content)
        assertEquals(500, ask["reason"]!!.jsonPrimitive.content.length)

        repo.deleteComment("l", "t", "c1")
        assertEquals("DELETE /v1/shared-lists/l/tasks/t/comments/c1", sent().first)
    }

    @Test fun emailSettingsAndMuting() = runBlocking {
        server.enqueue(ok("""{"assigned":true,"feedback":false,"due":true,"digest":"weekly","time_zone":"Europe/Berlin"}"""))
        assertEquals(SharedLists.EmailPrefs(true, false, true, "weekly", "Europe/Berlin"), repo.emailPrefs())
        assertEquals("GET /v1/shared-lists/notifications", sent().first)
        server.enqueue(ok("{}"))
        repo.setEmailPrefs(SharedLists.EmailPrefs(assigned = false, digest = "daily"), timeZone = "Asia/Tokyo")
        val (put, body) = sent()
        assertEquals("PUT /v1/shared-lists/notifications", put)
        assertEquals(listOf("false", "true", "true", "daily", "Asia/Tokyo"), listOf("assigned", "feedback", "due", "digest", "time_zone").map { body!![it]!!.jsonPrimitive.content })
        server.enqueue(ok("{}"))
        repo.setMuted("l", true)
        val (mute, muted) = sent()
        assertEquals("PUT /v1/shared-lists/l/mute", mute)
        assertEquals("true", muted!!["muted"]!!.jsonPrimitive.content)
        assertTrue(SharedLists.parseList(Json.parseToJsonElement("""{"id":"l","name":"x","mode":"assigned","role":"participant","member_count":2,"seq":1,"muted":true}""").jsonObject).muted)
    }
}
