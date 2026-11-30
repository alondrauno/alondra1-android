package com.alondra1.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.BuildConfig
import com.alondra1.app.MainActivity
import com.alondra1.app.TestApp
import com.alondra1.app.TestSupport
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.data.repository.SharedListsRepository
import com.alondra1.app.domain.SharedLists
import com.alondra1.app.features.shared.SharedInvites
import com.alondra1.app.features.shared.SharedListsSection
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections
import android.os.Looper
import java.time.Duration
import org.robolectric.Shadows.shadowOf

/**
 * Invitation links opening the Android app (shared lists spec V2.1 §3.3): the email's Web link (App Links) and the
 * app's own scheme from the Web join page both reach MainActivity, and Shared lists shows the invitation at once.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w411dp-h891dp")
class SharedInviteLinkTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val server = MockWebServer()
    private val token = "a1l_Abc-def_0123456789xyz"

    @After fun tearDown() { SharedInvites.pending.value = null; server.shutdown() }

    @Test fun readsTheCodeOnlyFromThisBuildsLinks() {
        val (host, scheme) = BuildConfig.WEB_HOST to BuildConfig.LINK_SCHEME
        assertEquals(token, SharedLists.inviteFromLink("https://$host/shared/join#$token", host, scheme))
        assertEquals(token, SharedLists.inviteFromLink("$scheme://shared/join#$token", host, scheme))
        assertEquals(token, SharedLists.inviteFromLink("$scheme://shared/join?token=$token", host, scheme))
        listOf(
            "https://elsewhere.example/shared/join#$token", // another host
            "http://$host/shared/join#$token", // not https
            "https://$host/shared/other#$token",
            "https://$host/shared/join?token=$token", // the Web link carries the code only after #
            "$scheme://task/x#$token",
            "https://$host/shared/join#a1l_short",
            "https://$host/shared/join#not-a-code-at-all-xxxx",
            null,
        ).forEach { assertNull(it, SharedLists.inviteFromLink(it, host, scheme)) }
    }

    @Test fun bothKindsOfLinkOpenTheApp() {
        val pm = TestSupport.context().packageManager
        listOf("https://${BuildConfig.WEB_HOST}/shared/join#$token", "${BuildConfig.LINK_SCHEME}://shared/join#$token").forEach { link ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(TestSupport.context().packageName)
            val handlers = pm.queryIntentActivities(intent, 0).map { it.activityInfo.name }
            assertTrue("$link → $handlers", MainActivity::class.java.name in handlers)
        }
    }

    @Test fun sharedListsShowsTheInvitationFromALink() {
        val previewed = Collections.synchronizedList(mutableListOf<String>())
        val requests = Collections.synchronizedList(mutableListOf<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path.also { requests += it.orEmpty() }) {
                "/v1/shared-lists" -> MockResponse().setBody("""{"lists":[]}""")
                "/v1/shared-list-invites/preview" -> {
                    previewed += request.body.readUtf8()
                    MockResponse().setBody("""{"list_name":"Book club","mode":"individual","role":"participant","invited_by":"o***@example.com"}""")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val session = SessionStore.inMemory(TestSupport.context(), "invite-${System.nanoTime()}")
        session.saveTokens(buildJsonObject {
            put("access_token", "token"); put("refresh_token", "refresh")
            put("user", buildJsonObject { put("id", "me"); put("email", "ana@example.com") })
        })
        val repo = SharedListsRepository(ApiClient(server.url("/").toString(), session), session)
        val container = TestSupport.container()
        rule.setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                MaterialTheme { SharedListsSection(repo, signedIn = true, onSignIn = {}) }
            }
        }
        rule.mainClock.autoAdvance = false // the dialog's window keeps Robolectric's Compose clock from settling
        SharedInvites.pending.value = token // as MainActivity leaves it when a link arrives
        // The Join dialog is its own window, which Robolectric does not lay out for semantics checks (see
        // SharedTaskCommentsUiTest): the invitation is checked where it goes, the preview request with its code.
        val until = System.currentTimeMillis() + 10_000
        while (previewed.isEmpty() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(20)
        }
        assertTrue("previewed: $previewed", previewed.single().contains(token))
        assertNull("taken once", SharedInvites.pending.value)
        assertTrue("nothing joined by the link alone", requests.none { it.contains("/accept") })
    }
}
