package com.alondra1.app.data.repository

import com.alondra1.app.auth.AccountRepository
import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.ApiException
import com.alondra1.app.auth.SessionStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A planning failure with the server's code and, for some codes, the extra fields of the error envelope. */
class PlanningException(val code: String, message: String, val question: String? = null, val resetsAt: String? = null) : Exception(message)

/**
 * Plan for me over the cloud API (FEATURES_EXTENSION Part A): needs a signed-in account. The space is the synced one,
 * or the personal space when sync is off. Only the user's typed request and the shown plan are sent.
 */
class PlanningRepository(private val api: ApiClient, private val session: SessionStore, private val account: AccountRepository) {
    val signedIn get() = session.state.value.signedIn

    private suspend fun tenant(): String = session.state.value.tenantId ?: account.personalSpace().id

    suspend fun generate(body: JsonObject): JsonObject = guarded { api.call("POST", "/v1/planning/generate", body, tenant())["plan"]!!.jsonObject }

    suspend fun usage(): JsonObject = guarded { api.call("GET", "/v1/planning/usage", tenant = tenant()) }

    /** GET /v1/planning/quota: whether the space's plan includes Plan for me (quota.entitled). */
    suspend fun quota(): JsonObject = guarded { api.call("GET", "/v1/planning/quota", tenant = tenant()) }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        val err = e.body // the error object of the envelope
        throw PlanningException(e.code, e.message ?: "", err?.get("question")?.jsonPrimitive?.contentOrNull, err?.get("resets_at")?.jsonPrimitive?.contentOrNull)
    }
}
