package com.alondra1.app.data.repository

import com.alondra1.app.auth.ApiClient
import com.alondra1.app.auth.SessionStore
import com.alondra1.app.domain.SharedLists
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.UUID

/**
 * Shared lists over the cloud API (shared lists spec V2.1 §3): no space header, access comes from list membership
 * only. Online; nothing from the person's own lists is sent.
 */
class SharedListsRepository(private val api: ApiClient, private val session: SessionStore) {
    val signedIn get() = session.state.value.signedIn

    private fun id(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun path(listId: String, rest: String = "") = "/v1/shared-lists/${id(listId)}$rest"

    suspend fun lists(): List<SharedLists.SharedList> =
        (api.call("GET", "/v1/shared-lists")["lists"] as? JsonArray).orEmpty().filterIsInstance<kotlinx.serialization.json.JsonObject>().map(SharedLists::parseList)

    suspend fun create(name: String, mode: SharedLists.Mode): SharedLists.SharedList = SharedLists.parseList(api.call("POST", "/v1/shared-lists",
        buildJsonObject { put("id", UUID.randomUUID().toString()); put("name", name.trim()); put("mode", mode.wire) }))

    suspend fun detail(listId: String) = SharedLists.parseDetail(api.call("GET", path(listId)))

    suspend fun tasks(listId: String) = SharedLists.parseTasks(api.call("GET", path(listId, "/tasks")))

    suspend fun progress(listId: String) = SharedLists.parseProgress(api.call("GET", path(listId, "/progress")))

    suspend fun invites(listId: String) = SharedLists.parseInvites(api.call("GET", path(listId, "/invites")))

    suspend fun addTask(list: SharedLists.SharedList, title: String, assigneeUserId: String?) {
        api.call("POST", path(list.id, "/tasks"), buildJsonObject {
            put("id", UUID.randomUUID().toString().replace("-", ""))
            put("task", buildJsonObject { put("title", title.trim()) })
            if (list.mode == SharedLists.Mode.ASSIGNED && !assigneeUserId.isNullOrEmpty()) put("assignee_user_id", assigneeUserId)
            if (list.mode == SharedLists.Mode.INDIVIDUAL) put("publish_to", JsonArray(listOf(JsonPrimitive("all"))))
        })
    }

    suspend fun setState(listId: String, taskId: String, state: SharedLists.State) {
        api.call("PUT", path(listId, "/tasks/${id(taskId)}/state"), buildJsonObject { put("state", state.wire) })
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
