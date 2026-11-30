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

    data class SharedList(val id: String, val name: String, val mode: Mode, val role: Role, val memberCount: Int, val seq: Long,
        /** The caller muted this list's emails. */
        val muted: Boolean = false)

    /** Which shared-list emails the account gets (§3.7). */
    data class EmailPrefs(val assigned: Boolean = true, val feedback: Boolean = true, val due: Boolean = true, val digest: String = "off", val timeZone: String = "UTC")

    fun parseEmailPrefs(o: JsonObject) = EmailPrefs((o["assigned"] as? JsonPrimitive)?.booleanOrNull ?: true, (o["feedback"] as? JsonPrimitive)?.booleanOrNull ?: true,
        (o["due"] as? JsonPrimitive)?.booleanOrNull ?: true, o.str("digest") ?: "off", o.str("time_zone") ?: "UTC")
    data class Member(val userId: String, val label: String, val email: String?, val role: Role, val isMe: Boolean)
    data class Detail(val list: SharedList, val members: List<Member>)
    data class Task(
        val id: String, val deleted: Boolean, val title: String, val notes: String, val state: State?, val assigneeUserId: String?,
        val myState: State?, val reopenReason: String?,
        val version: Int = 1,
        val dueDate: String? = null,
        /** The repeat rule: the server makes each next instance as a separate task (§3.1); only the newest carries it. */
        val recurrence: RecurrenceRule? = null,
        /** Set on later instances of a repeating task: the series' first task. */
        val seriesId: String? = null,
        /** The comments this member can read (their own thread in "each on their own" lists). */
        val commentCount: Int = 0,
        /** The instructions as the server sent them, so an edit keeps every field. */
        val content: JsonObject? = null,
    )

    enum class CommentKind(val wire: String, val label: String) {
        COMMENT("comment", ""), SUBMISSION("submission", "Submission"), CORRECTION("correction", "Corrections requested"),
    }

    /** A comment on a shared task: text only (§3.4, §3.9). Author is "you", an email, a redacted email or "former member". */
    data class Comment(val id: String, val kind: CommentKind, val body: String, val author: String, val mine: Boolean, val createdAt: String,
        /** Written on this device and not yet sent (offline). */
        val pending: Boolean = false)
    data class Invite(val id: String, val email: String, val role: Role, val expiresAt: String)
    data class Person(val label: String, val completed: Int, val total: Int, val userId: String = "")
    data class Progress(val completed: Int, val total: Int, val people: List<Person>)
    data class Preview(val listName: String, val mode: Mode, val role: Role, val invitedBy: String)

    fun mode(s: String?) = Mode.entries.firstOrNull { it.wire == s } ?: Mode.COLLABORATIVE
    fun role(s: String?) = Role.entries.firstOrNull { it.wire == s } ?: Role.PARTICIPANT
    fun state(s: String?) = State.entries.firstOrNull { it.wire == s }

    fun canEdit(r: Role) = r == Role.OWNER || r == Role.EDITOR

    /**
     * Who reads every participant's thread in "each on their own" lists: the owner, and editors the server shows other
     * people's progress to.
     */
    fun seesAll(list: SharedList, progress: Progress?): Boolean = list.role == Role.OWNER ||
        (list.role == Role.EDITOR && progress?.people.orEmpty().any { it.label != "you" })

    /** Whether this member has a comment thread for the task (one per task, or their own / a chosen participant's). */
    fun hasThread(list: SharedList, t: Task, seesAll: Boolean, thread: String?): Boolean = list.mode != Mode.INDIVIDUAL ||
        (list.role == Role.PARTICIPANT && t.myState != null) || (seesAll && thread != null)

    fun canComment(list: SharedList): Boolean =
        if (list.mode == Mode.INDIVIDUAL) list.role == Role.PARTICIPANT || canEdit(list.role) else list.role != Role.VIEWER

    /** What a member sees as the task's state: their own in individual mode, the shared one otherwise. */
    fun stateFor(mode: Mode, t: Task): State = (if (mode == Mode.INDIVIDUAL) t.myState else t.state) ?: State.NOT_STARTED

    /** Whether this member may tick the task (§3.2). */
    fun canTick(list: SharedList, myUserId: String?, t: Task): Boolean = list.role != Role.VIEWER && when (list.mode) {
        Mode.COLLABORATIVE -> true
        Mode.ASSIGNED -> canEdit(list.role) || (myUserId != null && t.assigneeUserId == myUserId)
        Mode.INDIVIDUAL -> t.myState != null
    }

    private val inviteToken = Regex("^a1l_[A-Za-z0-9_-]{10,124}$")

    /**
     * The invitation code in a link that opened the app (§3.3): the Web link from the email (https://<webHost>/shared/join#…)
     * or this build's own scheme (<scheme>://shared/join#… or ?token=…). Anything else is not an invitation.
     */
    fun inviteFromLink(link: String?, webHost: String, scheme: String): String? {
        val uri = runCatching { java.net.URI(link?.trim() ?: return null) }.getOrNull() ?: return null
        val web = uri.scheme == "https" && uri.host.equals(webHost, ignoreCase = true) && uri.path?.trimEnd('/') == "/shared/join"
        val ours = uri.scheme.equals(scheme, ignoreCase = true) && uri.host == "shared" && uri.path?.trimEnd('/') == "/join"
        if (!web && !ours) return null
        val token = uri.fragment?.takeIf { it.isNotEmpty() }
            ?: uri.query?.split('&')?.firstOrNull { it.startsWith("token=") }?.removePrefix("token=")?.takeIf { ours }
        return token?.takeIf { inviteToken.matches(it) }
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
        o.int("member_count"), (o["seq"] as? JsonPrimitive)?.longOrNull ?: 0, (o["muted"] as? JsonPrimitive)?.booleanOrNull == true)

    fun parseDetail(o: JsonObject) = Detail(parseList(o), (o["members"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
        Member(it.str("user_id").orEmpty(), it.str("label").orEmpty(), it.str("email"), role(it.str("role")), it.str("label") == "you")
    })

    fun parseTask(o: JsonObject): Task {
        val task = o["task"] as? JsonObject
        val mine = o["mine"] as? JsonObject
        return Task(o.str("id").orEmpty(), (o["deleted"] as? JsonPrimitive)?.booleanOrNull == true, task?.str("title").orEmpty(), task?.str("notes").orEmpty(),
            state(o.str("state")), o.str("assignee_user_id"), mine?.let { state(it.str("state")) ?: State.NOT_STARTED }, mine?.str("reason")?.takeIf { it.isNotBlank() },
            version = o.int("version").coerceAtLeast(1),
            dueDate = task?.str("dueDate"),
            recurrence = (task?.get("recurrence") as? JsonObject)?.let { TaskJson.recurrence(it.toString()) },
            seriesId = o.str("series_id")?.takeIf { it.isNotBlank() },
            commentCount = o.int("comment_count"),
            content = task,
        )
    }

    fun parseComments(o: JsonObject) = (o["comments"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map(::parseComment)

    fun parseComment(o: JsonObject) = Comment(o.str("id").orEmpty(), CommentKind.entries.firstOrNull { it.wire == o.str("kind") } ?: CommentKind.COMMENT,
        o.str("body").orEmpty(), o.str("author").orEmpty(), (o["mine"] as? JsonPrimitive)?.booleanOrNull == true, o.str("created_at").orEmpty())

    fun parseTasks(o: JsonObject) = (o["tasks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map(::parseTask).filterNot { it.deleted }

    fun parseProgress(o: JsonObject) = Progress(o.int("completed"), o.int("total"),
        (o["participants"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { Person(it.str("label").orEmpty(), it.int("completed"), it.int("total"), it.str("user_id").orEmpty()) })

    fun parseInvites(o: JsonObject) = (o["invites"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
        Invite(it.str("id").orEmpty(), it.str("email").orEmpty(), role(it.str("role")), it.str("expires_at").orEmpty())
    }

    fun parsePreview(o: JsonObject) = Preview(o.str("list_name").orEmpty(), mode(o.str("mode")), role(o.str("role")), o.str("invited_by").orEmpty())
}
