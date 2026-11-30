package com.alondra1.app.data.telemetry

import android.content.Context
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.ApiException
import com.alondra1.app.auth.SessionStore
import kotlinx.serialization.json.JsonObject

/** The choice, the random id and the queue in the app's own preferences (never backed up with account data). */
class PrefsTelemetryStore(context: Context) : Telemetry.Store {
    private val prefs = context.getSharedPreferences("alondra1-telemetry", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    override fun putNow(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }
}

/** For tests and builds without a cloud: kept in memory. */
class MemoryTelemetryStore : Telemetry.Store {
    private val values = mutableMapOf<String, String>()
    override fun get(key: String): String? = synchronized(values) { values[key] }
    override fun put(key: String, value: String?) { synchronized(values) { if (value == null) values.remove(key) else values[key] = value } }
}

/**
 * POST /v1/telemetry/events: events recorded signed in with the account's token (the server derives the account key; an
 * invalid session is refused, never counted as a guest); events recorded as a guest without one, even when signed in now.
 */
class ApiTelemetryTransport(private val api: ApiClient, private val session: SessionStore) : Telemetry.Transport {
    override suspend fun send(body: JsonObject, asAccount: Boolean): Telemetry.Outcome = try {
        if (asAccount) api.call("POST", "/v1/telemetry/events", body) else api.anonymous("POST", "/v1/telemetry/events", body)
        Telemetry.Outcome.Accepted
    } catch (e: ApiException) {
        when (e.status) {
            400 -> Telemetry.Outcome.Invalid
            429 -> Telemetry.Outcome.Retry(60)
            else -> Telemetry.Outcome.Retry()
        }
    }
}
