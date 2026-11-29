package com.alondra1.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Shared lists (shared lists spec V2.1 §3; alondra1-backend contract/openapi.yaml, tag shared-lists): lists shared
 * between registered people, free, outside every space. The server decides every permission; these rules only shape
 * the screen. Shared tasks have no attachments.
 */
object SharedLists {
    enum class Mode(val wire: String, val label: String, val help: String) {
        COLLABORATIVE("collaborative", "Together", "Everyone works on the same tasks: one tick for everybody (a shopping list)."),
        ASSIGNED("assigned", "Assigned", "Each task can be assigned to one person, who ticks it off (household chores)."),
        INDIVIDUAL("individual", "Each on their own", "Everyone gets their own copy of each task and their own progress (homework, training)."),
    }

    enum class Role(val wire: String, val label: String, val help: String) {
        OWNER("owner", "Owner", "manages the list"),
        EDITOR("editor", "Editor", "writes and assigns tasks"),
        PARTICIPANT("participant", "Participant", "completes tasks"),
        VIEWER("viewer", "Viewer", "can only read"),
    }

    enum class State(val wire: String) { NOT_STARTED("not_started"), IN_PROGRESS("in_progress"), COMPLETED("completed") }

    data class SharedList(val id: String, val name: String, val mode: Mode, val role: Role, val memberCount: Int, val seq: Long)
    data class Member(val userId: String, val label: String, val email: String?, val role: Role, val isMe: Boolean)
    data class Detail(val list: SharedList, val members: List<Member>)
    data class Task(
        val id: String, val deleted: Boolean, val title: String, val notes: String, val state: State?, val assigneeUserId: String?,
        val myState: State?, val reopenReason: String?,
    )
    data class Invite(val id: String, val email: String, val role: Role, val expiresAt: String)
    data class Person(val label: String, val completed: Int, val total: Int)
    data class Progress(val completed: Int, val total: Int, val people: List<Person>)
    data class Preview(val listName: String, val mode: Mode, val role: Role, val invitedBy: String)

    fun mode(s: String?) = Mode.entries.firstOrNull { it.wire == s } ?: Mode.COLLABORATIVE
    fun role(s: String?) = Role.entries.firstOrNull { it.wire == s } ?: Role.PARTICIPANT
    fun state(s: String?) = State.entries.firstOrNull { it.wire == s }

    fun canEdit(r: Role) = r == Role.OWNER || r == Role.EDITOR

    /** What a member sees as the task's state: their own in individual mode, the shared one otherwise. */
    fun stateFor(mode: Mode, t: Task): State = (if (mode == Mode.INDIVIDUAL) t.myState else t.state) ?: State.NOT_STARTED

    /** Whether this member may tick the task (§3.2). */
    fun canTick(list: SharedList, myUserId: String?, t: Task): Boolean = list.role != Role.VIEWER && when (list.mode) {
        Mode.COLLABORATIVE -> true
        Mode.ASSIGNED -> canEdit(list.role) || (myUserId != null && t.assigneeUserId == myUserId)
        Mode.INDIVIDUAL -> t.myState != null
    }

    /** The invitation code from the email (a1l_…), or the whole link: the code is the part after #. */
    fun tokenFrom(pasted: String): String {
        val s = pasted.trim()
        val hash = s.lastIndexOf('#')
        return if (hash >= 0) s.substring(hash + 1).trim() else s
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0

    fun parseList(o: JsonObject) = SharedList(o.str("id").orEmpty(), o.str("name").orEmpty(), mode(o.str("mode")), role(o.str("role")),
        o.int("member_count"), (o["seq"] as? JsonPrimitive)?.longOrNull ?: 0)

    fun parseDetail(o: JsonObject) = Detail(parseList(o), (o["members"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
        Member(it.str("user_id").orEmpty(), it.str("label").orEmpty(), it.str("email"), role(it.str("role")), it.str("label") == "you")
    })

    fun parseTask(o: JsonObject): Task {
        val task = o["task"] as? JsonObject
        val mine = o["mine"] as? JsonObject
        return Task(o.str("id").orEmpty(), (o["deleted"] as? JsonPrimitive)?.booleanOrNull == true, task?.str("title").orEmpty(), task?.str("notes").orEmpty(),
            state(o.str("state")), o.str("assignee_user_id"), mine?.let { state(it.str("state")) ?: State.NOT_STARTED }, mine?.str("reason")?.takeIf { it.isNotBlank() })
    }

    fun parseTasks(o: JsonObject) = (o["tasks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map(::parseTask).filterNot { it.deleted }

    fun parseProgress(o: JsonObject) = Progress(o.int("completed"), o.int("total"),
        (o["participants"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { Person(it.str("label").orEmpty(), it.int("completed"), it.int("total")) })

    fun parseInvites(o: JsonObject) = (o["invites"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
        Invite(it.str("id").orEmpty(), it.str("email").orEmpty(), role(it.str("role")), it.str("expires_at").orEmpty())
    }

    fun parsePreview(o: JsonObject) = Preview(o.str("list_name").orEmpty(), mode(o.str("mode")), role(o.str("role")), o.str("invited_by").orEmpty())
}
