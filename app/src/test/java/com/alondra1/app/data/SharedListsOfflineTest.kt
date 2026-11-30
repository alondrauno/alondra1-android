package com.alondra1.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.TestSupport
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.data.repository.MemorySharedListsCache
import com.alondra1.app.data.repository.SharedListsRepository
import com.alondra1.app.domain.SharedLists
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * Shared lists offline on Android (shared lists spec V2.1 §3.5): the copy opens offline, queued ticks, tasks and
 * comments are sent in order, refusals are dropped with a notice, and lists the account lost leave the device.
 */
@RunWith(AndroidJUnit4::class)
class SharedListsOfflineTest {
    private val server = MockWebServer()
    @Volatile private var online = true
    @Volatile private var member = true
    @Volatile private var portal = false
    private val refuse = Collections.synchronizedSet(mutableSetOf<String>())
    private val tasks = Collections.synchronizedList(mutableListOf<JsonObject>())
    private val comments = Collections.synchronizedList(mutableListOf<String>())
    private val calls = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var seq = 1L
    private val cache = MemorySharedListsCache()
    private lateinit var session: SessionStore

    private fun task(id: String, title: String, state: String = "not_started", s: Long = 1) =
        Json.parseToJsonElement("""{"id":"$id","version":1,"deleted":false,"seq":$s,"state":"$state","task":{"title":"$title"}}""").jsonObject

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!online) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                if (portal) return MockResponse().setResponseCode(200).setBody("<html>Sign in to the Wi-Fi</html>")
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                calls += "$method $path"
                val body = request.body.readUtf8().takeIf { it.isNotEmpty() }?.let { Json.parseToJsonElement(it).jsonObject }
                fun ok(s: String) = MockResponse().setResponseCode(200).setBody(s)
                val notFound = MockResponse().setResponseCode(404).setBody("""{"error":{"code":"NOT_FOUND","message":"No such shared list or item."}}""")
                if (path == "/v1/shared-lists") return ok(if (member) """{"lists":[{"id":"l1","name":"Groceries","mode":"collaborative","role":"editor","member_count":2,"seq":1}]}""" else """{"lists":[]}""")
                if (!member) return notFound
                val p = path.removePrefix("/v1/shared-lists/l1")
                return when {
                    p == "" -> ok("""{"id":"l1","name":"Groceries","mode":"collaborative","role":"editor","member_count":2,"seq":1,"members":[{"user_id":"me","label":"you","role":"editor"}]}""")
                    p.startsWith("/tasks?after=") -> {
                        val after = p.substringAfter("=").toLong()
                        ok("""{"tasks":[${tasks.filter { it["seq"]!!.jsonPrimitive.long > after }.joinToString(",")}],"seq":$seq,"has_more":false}""")
                    }
                    p == "/progress" -> ok("""{"completed":0,"total":0,"participants":[]}""")
                    p == "/tasks" && method == "POST" -> {
                        val t = task(body!!["id"]!!.jsonPrimitive.content, body["task"]!!.jsonObject["title"]!!.jsonPrimitive.content, s = ++seq)
                        tasks += t; ok(t.toString())
                    }
                    p.endsWith("/state") -> {
                        val id = p.split("/")[2]
                        if (id in refuse) return MockResponse().setResponseCode(403).setBody("""{"error":{"code":"FORBIDDEN","message":"Your role in this list does not allow this."}}""")
                        val i = tasks.indexOfFirst { it["id"]!!.jsonPrimitive.content == id }
                        if (i < 0) return notFound
                        tasks[i] = task(id, tasks[i]["task"]!!.jsonObject["title"]!!.jsonPrimitive.content, body!!["state"]!!.jsonPrimitive.content, ++seq)
                        ok(tasks[i].toString())
                    }
                    p.contains("/comments") && method == "POST" -> {
                        val c = """{"id":"${body!!["id"]!!.jsonPrimitive.content}","kind":"comment","body":"${body["body"]!!.jsonPrimitive.content}","author":"you","mine":true,"created_at":"2026-11-30T12:00:00Z"}"""
                        comments += c; ok(c)
                    }
                    p.contains("/comments") -> ok("""{"comments":[${comments.joinToString(",")}]}""")
                    else -> notFound
                }
            }
        }
        server.start()
        session = SessionStore.inMemory(TestSupport.context(), "shared-offline-${System.nanoTime()}")
        session.saveTokens(buildJsonObject {
            put("access_token", "token"); put("refresh_token", "refresh")
            put("user", buildJsonObject { put("id", "acct"); put("email", "me@example.com") })
        })
    }

    @After fun tearDown() { server.shutdown() }

    /** A new repository over the same saved copy, as when the app is opened again. */
    private fun repo() = SharedListsRepository(ApiClient(server.url("/").toString(), session), session, cache)
    private val groceries = SharedLists.SharedList("l1", "Groceries", SharedLists.Mode.COLLABORATIVE, SharedLists.Role.EDITOR, 2, 1)

    @Test fun theCopyOpensOfflineAndQueuedChangesAreSentInOrder() = runBlocking {
        tasks += task("milk", "Milk")
        repo().apply { lists(); refresh("l1") }

        online = false
        val offline = repo()
        assertEquals(listOf("Groceries"), offline.lists().map { it.name })
        assertTrue(offline.offline)
        offline.setState("l1", "milk", SharedLists.State.COMPLETED)
        val bread = offline.addTask(groceries, "Bread", null)
        offline.addComment("l1", "milk", "Oat milk please", submission = false, forUser = null)
        assertEquals(3, offline.pending())
        val copy = offline.refresh("l1")!!
        assertEquals(listOf("Milk" to SharedLists.State.COMPLETED, "Bread" to SharedLists.State.NOT_STARTED), copy.tasks.map { it.title to it.state })
        assertEquals(setOf("milk", bread), copy.pendingTaskIds)
        assertEquals(1 to 2, copy.progress!!.completed to copy.progress!!.total)
        assertTrue(offline.cachedThread("l1", "milk", "")!!.single().pending)

        online = true
        calls.clear()
        val back = repo()
        val synced = back.refresh("l1")!!
        assertEquals(listOf("PUT /v1/shared-lists/l1/tasks/milk/state", "POST /v1/shared-lists/l1/tasks", "POST /v1/shared-lists/l1/tasks/milk/comments"),
            calls.filterNot { it.startsWith("GET") })
        assertEquals(0, back.pending())
        assertTrue(synced.pendingTaskIds.isEmpty())
        assertEquals(listOf("milk" to SharedLists.State.COMPLETED, bread to SharedLists.State.NOT_STARTED), synced.tasks.map { it.id to it.state })
        assertEquals(1, comments.size)
    }

    @Test fun onlyTheLastTickWaitsAndARefusedChangeIsDroppedWithANotice() = runBlocking {
        tasks += task("bins", "Bins")
        val r = repo()
        r.refresh("l1")
        online = false
        r.setState("l1", "bins", SharedLists.State.COMPLETED)
        r.setState("l1", "bins", SharedLists.State.IN_PROGRESS)
        assertEquals(1, r.pending())

        online = true
        refuse += "bins" // the role changed to viewer meanwhile
        val after = r.refresh("l1")!!
        assertEquals(0, r.pending())
        assertEquals(SharedLists.State.NOT_STARTED, after.tasks.single().state)
        assertEquals(listOf("Your tick on “Bins” was not applied: Your role in this list does not allow this."), r.notices())
        r.dismissNotices()
        assertTrue(r.notices().isEmpty())
    }

    @Test fun aListTheAccountLostLeavesTheDeviceAndLoggingOutDeletesTheCopy() = runBlocking {
        tasks += task("milk", "Milk")
        val r = repo()
        r.lists(); r.refresh("l1"); r.refreshThread("l1", "milk", "")
        assertTrue(cache.documents.getValue("acct").contains("Milk"))
        member = false
        assertTrue(r.lists().isEmpty())
        assertNull(r.cached("l1"))
        assertFalse(cache.documents.getValue("acct").contains("Milk"))
        assertNull(r.refresh("l1"))

        r.forgetThisDevice()
        assertFalse(cache.documents.containsKey("acct"))
    }

    @Test fun theChangeCursorBringsOnlyChangesAndRemovesDeletedTasks() = runBlocking {
        tasks += task("a", "A"); tasks += task("b", "B")
        val r = repo()
        r.refresh("l1")
        tasks[1] = Json.parseToJsonElement("""{"id":"b","version":2,"deleted":true,"seq":${++seq}}""").jsonObject
        calls.clear()
        val after = r.refresh("l1")!!
        assertTrue(calls.contains("GET /v1/shared-lists/l1/tasks?after=1"))
        assertEquals(listOf("a"), after.tasks.map { it.id })
    }

    @Test fun anAnswerThatIsNotTheServersNeverEmptiesTheCopy() = runBlocking {
        tasks += task("milk", "Milk")
        val r = repo()
        r.lists(); r.refresh("l1")
        portal = true // a Wi-Fi sign-in page answers in the server's place
        assertEquals(listOf("l1"), r.lists().map { it.id })
        assertTrue(r.offline)
        assertEquals("Milk", r.refresh("l1")!!.tasks.single().title)
    }
}
