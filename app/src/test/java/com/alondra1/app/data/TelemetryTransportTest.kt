package com.alondra1.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.TestSupport
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.data.telemetry.ApiTelemetryTransport
import com.alondra1.app.data.telemetry.MemoryTelemetryStore
import com.alondra1.app.data.telemetry.Telemetry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A guest sends without a token, an account with its own; 400 drops the batch, 429 and outages keep it. */
@RunWith(AndroidJUnit4::class)
class TelemetryTransportTest {
    private val server = MockWebServer()
    private lateinit var session: SessionStore
    private lateinit var transport: ApiTelemetryTransport

    @Before fun setUp() {
        server.start()
        session = SessionStore.inMemory(TestSupport.context(), "telemetry-${System.nanoTime()}")
        transport = ApiTelemetryTransport(ApiClient(server.url("/").toString(), session), session)
    }

    @After fun tearDown() { server.shutdown() }

    private fun ok() = MockResponse().setResponseCode(200).setBody("""{"accepted":1,"duplicates":0,"rejected":[]}""")

    @Test fun guestsSendWithoutATokenAccountsWithTheirs() = runBlocking {
        server.enqueue(ok())
        assertEquals(Telemetry.Outcome.Accepted, transport.send(buildJsonObject { put("events", "x") }, asAccount = false))
        val guest = server.takeRequest()
        assertEquals("/v1/telemetry/events", guest.path)
        assertNull(guest.getHeader("Authorization"))

        session.saveTokens(buildJsonObject {
            put("access_token", "token"); put("refresh_token", "refresh")
            put("user", buildJsonObject { put("id", "u1"); put("email", "maya@example.com") })
        })
        server.enqueue(ok())
        transport.send(buildJsonObject { put("events", "x") }, asAccount = true)
        assertEquals("Bearer token", server.takeRequest().getHeader("Authorization"))
        // Events recorded as a guest go without the token even now that an account is signed in.
        server.enqueue(ok())
        transport.send(buildJsonObject { put("events", "x") }, asAccount = false)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun refusalsAndOutages() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"code":"INVALID_BATCH","message":"x"}}"""))
        assertEquals(Telemetry.Outcome.Invalid, transport.send(buildJsonObject {}, asAccount = false))
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"code":"RATE_LIMITED","message":"x"}}"""))
        assertEquals(Telemetry.Outcome.Retry(60), transport.send(buildJsonObject {}, asAccount = false))
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(transport.send(buildJsonObject {}, asAccount = false) is Telemetry.Outcome.Retry)
    }

    @Test fun endToEndThroughTheQueue() = runBlocking {
        val t = Telemetry(MemoryTelemetryStore(), transport, "0.1.0", null)
        t.setEnabled(true)
        server.enqueue(ok())
        t.flush()
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"telemetry_enabled\"") && body.contains("\"platform\":\"android\""))
        assertTrue(t.pending().isEmpty())
    }
}
