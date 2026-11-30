package com.alondra1.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.TestApp
import com.alondra1.app.TestSupport
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.data.repository.SharedListsRepository
import com.alondra1.app.domain.SharedLists
import com.alondra1.app.features.shared.SharedTaskDetail
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * A shared task's details on Android (shared lists spec V2.1 §3.1, §3.4): the repeat rule, the comment thread, a
 * participant's submission note and the owner's request for corrections, against a small model of the API.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w411dp-h891dp")
class SharedTaskCommentsUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val server = MockWebServer()
    private val sent = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    private val thread = Collections.synchronizedList(mutableListOf<String>())
    private lateinit var repo: SharedListsRepository

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                sent += "${request.method} $path" to body
                if (request.method == "POST") {
                    val o = Json.parseToJsonElement(body).jsonObject
                    thread += """{"id":"c${thread.size + 1}","task_id":"run","kind":"${o["kind"]?.jsonPrimitive?.content ?: "comment"}","body":"${o["body"]!!.jsonPrimitive.content}",
                        "author":"you","mine":true,"created_at":"2026-11-30T09:00:00Z"}"""
                }
                return MockResponse().setResponseCode(200).setBody(if (request.method == "GET") """{"comments":[${thread.joinToString(",")}]}""" else "{}")
            }
        }
        server.start()
        val session = SessionStore.inMemory(TestSupport.context(), "shared-ui-${System.nanoTime()}")
        session.saveTokens(buildJsonObject {
            put("access_token", "token"); put("refresh_token", "refresh")
            put("user", buildJsonObject { put("id", "me"); put("email", "ana@example.com") })
        })
        repo = SharedListsRepository(ApiClient(server.url("/").toString(), session), session)
    }

    @After fun tearDown() { server.shutdown() }

    private val task = SharedLists.parseTask(Json.parseToJsonElement("""{"id":"run","version":1,"deleted":false,"task":{"title":"Run 5 km",
        "dueDate":"2026-12-07","recurrence":{"frequency":"Weekly","interval":1}},"mine":{"state":"not_started"}}""").jsonObject)

    /** Shows the details as the sheet does: after each action the thread is loaded again. */
    private fun show(list: SharedLists.SharedList, progress: SharedLists.Progress?, threadUser: String?) {
        var comments by mutableStateOf(emptyList<SharedLists.Comment>())
        val reload = { comments = runBlocking { repo.comments(list.id, task.id, threadUser) } }
        reload()
        rule.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SharedTaskDetail(list, task, progress, threadUser, comments, onThread = {}, act = { _, block -> runBlocking { block() }; reload() }, repo = repo)
                }
            }
        }
    }

    @Test fun aParticipantWritesASubmissionNoteInTheirOwnThread() {
        show(SharedLists.SharedList("l", "Training", SharedLists.Mode.INDIVIDUAL, SharedLists.Role.PARTICIPANT, 3, 4), null, null)
        rule.onNodeWithText("the next one appears as a separate task", substring = true).assertExists()
        rule.onNodeWithText("Only you, the owner and editors allowed to see progress can read this thread.").assertExists()
        rule.onNodeWithText("No comments yet.").assertExists()
        rule.onNodeWithText("Stop repeating").assertDoesNotExist() // participants do not edit instructions
        rule.onNodeWithText("Ask for corrections").assertDoesNotExist()

        rule.onNodeWithTag("sharedComment").performTextInput("Ran it in 31 minutes")
        rule.onNodeWithText("This is my submission note").performClick()
        rule.onNodeWithTag("sendComment").performClick()
        rule.waitUntilAtLeastOneExists(hasText("Ran it in 31 minutes"), 5_000)
        rule.onNodeWithText("Submission", substring = true).assertExists()

        val post = Json.parseToJsonElement(sent.single { it.first.startsWith("POST") }.second).jsonObject
        assertEquals("submission", post["kind"]!!.jsonPrimitive.content)
        assertNull("a participant writes only in their own thread", post["user_id"])
    }

    @Test fun theOwnerAnswersInAParticipantsThreadAndAsksForCorrections() {
        val progress = SharedLists.Progress(0, 2, listOf(SharedLists.Person("ana@example.com", 0, 1, "u-ana"), SharedLists.Person("ben@example.com", 0, 1, "u-ben")))
        show(SharedLists.SharedList("l", "Training", SharedLists.Mode.INDIVIDUAL, SharedLists.Role.OWNER, 3, 4), progress, "u-ana")
        assertEquals("GET /v1/shared-lists/l/tasks/run/comments?user_id=u-ana", sent.first().first)
        rule.onNodeWithText("Thread with: ana@example.com").assertExists()
        rule.onNodeWithText("Stop repeating").assertExists()
        rule.onNodeWithText("This is my submission note").assertDoesNotExist()

        rule.onNodeWithTag("sharedComment").performTextInput("Add a cool-down")
        rule.onNodeWithText("Ask for corrections").performClick()
        val put = sent.single { it.first.startsWith("PUT") }
        assertEquals("PUT /v1/shared-lists/l/tasks/run/state", put.first)
        val body = Json.parseToJsonElement(put.second).jsonObject
        assertEquals(listOf("in_progress", "u-ana", "Add a cool-down"), listOf("state", "user_id", "reason").map { body[it]!!.jsonPrimitive.content })
    }
}
