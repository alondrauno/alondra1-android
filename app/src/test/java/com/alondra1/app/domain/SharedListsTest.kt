package com.alondra1.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shared lists on Android (shared lists spec V2.1 §3.7): parsing and the per-mode tick rules. */
class SharedListsTest {
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun parsesListsMembersAndTasks() {
        val d = SharedLists.parseDetail(json("""{"id":"l1","name":"Homework","mode":"individual","role":"participant","member_count":4,"seq":7,
            "members":[{"user_id":"t","label":"t***@example.com","role":"owner"},{"user_id":"me","label":"you","email":"me@example.com","role":"participant"}]}"""))
        assertEquals(SharedLists.SharedList("l1", "Homework", SharedLists.Mode.INDIVIDUAL, SharedLists.Role.PARTICIPANT, 4, 7), d.list)
        assertTrue(d.members.single { it.userId == "me" }.isMe)
        assertNull(d.members.single { it.userId == "t" }.email)
        val tasks = SharedLists.parseTasks(json("""{"tasks":[{"id":"a","version":1,"deleted":false,"task":{"title":"Exercise 1"},"state":"not_started",
            "mine":{"state":"in_progress","reason":"Show your working"}},{"id":"b","version":2,"deleted":true}],"seq":3,"has_more":false}"""))
        val t = tasks.single() // the tombstone is left out
        assertEquals(SharedLists.State.IN_PROGRESS, SharedLists.stateFor(SharedLists.Mode.INDIVIDUAL, t))
        assertEquals("Show your working", t.reopenReason)
    }

    @Test
    fun tickRulesFollowThePermissionTable() {
        val task = SharedLists.Task("t", false, "Bins", "", SharedLists.State.NOT_STARTED, "ana", null, null)
        val list = SharedLists.SharedList("l", "Chores", SharedLists.Mode.ASSIGNED, SharedLists.Role.PARTICIPANT, 3, 1)
        assertTrue(SharedLists.canTick(list, "ana", task))
        assertFalse(SharedLists.canTick(list, "ben", task))
        assertTrue(SharedLists.canTick(list.copy(role = SharedLists.Role.EDITOR), "ben", task))
        assertFalse(SharedLists.canTick(list.copy(mode = SharedLists.Mode.COLLABORATIVE, role = SharedLists.Role.VIEWER), "ana", task))
        assertTrue(SharedLists.canTick(list.copy(mode = SharedLists.Mode.COLLABORATIVE), "ben", task))
        assertFalse(SharedLists.canTick(list.copy(mode = SharedLists.Mode.INDIVIDUAL), "ana", task))
        assertTrue(SharedLists.canTick(list.copy(mode = SharedLists.Mode.INDIVIDUAL), "ana", task.copy(myState = SharedLists.State.NOT_STARTED)))
    }

    @Test
    fun takesTheCodeFromALinkOrTheCode() {
        assertEquals("a1l_abc", SharedLists.tokenFrom("a1l_abc"))
        assertEquals("a1l_abc", SharedLists.tokenFrom("  https://app.alondra1.dev/shared/join#a1l_abc "))
    }

    @Test
    fun parsesRepeatsCommentsAndWhoReadsWhichThread() {
        val t = SharedLists.parseTasks(json("""{"tasks":[{"id":"run-20261207","version":3,"deleted":false,"series_id":"run","comment_count":2,
            "task":{"title":"Run","dueDate":"2026-12-07","recurrence":{"frequency":"Weekly","interval":1,"daysOfWeek":["Monday"]}},"state":"not_started"}]}""")).single()
        assertEquals(3, t.version)
        assertEquals("2026-12-07", t.dueDate)
        assertEquals("run", t.seriesId)
        assertEquals(2, t.commentCount)
        assertEquals("Weekly on Mon", Recurrence.describe(t.recurrence))

        val comments = SharedLists.parseComments(json("""{"comments":[{"id":"c1","kind":"submission","body":"Done","author":"you","mine":true,"created_at":"2026-11-30T09:00:00Z"},
            {"id":"c2","kind":"correction","body":"Add a conclusion","author":"coach@example.com","mine":false,"created_at":"2026-11-30T10:00:00Z"}]}"""))
        assertEquals(listOf(SharedLists.CommentKind.SUBMISSION, SharedLists.CommentKind.CORRECTION), comments.map { it.kind })
        assertTrue(comments[0].mine)

        // Threads (§3.4): one per task in common lists; in individual lists the participant's own, or the one the owner picks.
        val progress = SharedLists.parseProgress(json("""{"completed":0,"total":2,"participants":[{"user_id":"u-ana","label":"ana@example.com","completed":0,"total":1},
            {"user_id":"u-ben","label":"ben@example.com","completed":0,"total":1}]}"""))
        assertEquals("u-ana", progress.people.first().userId)
        val individual = SharedLists.SharedList("l", "Homework", SharedLists.Mode.INDIVIDUAL, SharedLists.Role.OWNER, 3, 1)
        assertTrue(SharedLists.seesAll(individual, progress))
        assertTrue(SharedLists.hasThread(individual, t, seesAll = true, thread = "u-ana"))
        assertFalse(SharedLists.hasThread(individual, t, seesAll = true, thread = null))
        val participant = individual.copy(role = SharedLists.Role.PARTICIPANT)
        assertFalse(SharedLists.hasThread(participant, t, seesAll = false, thread = null)) // not published to them
        assertTrue(SharedLists.hasThread(participant, t.copy(myState = SharedLists.State.NOT_STARTED), seesAll = false, thread = null))
        val editor = individual.copy(role = SharedLists.Role.EDITOR)
        assertFalse("an editor without progress access", SharedLists.seesAll(editor, SharedLists.Progress(0, 1, listOf(SharedLists.Person("you", 0, 1)))))
        assertTrue(SharedLists.seesAll(editor, progress))
        val viewer = individual.copy(mode = SharedLists.Mode.COLLABORATIVE, role = SharedLists.Role.VIEWER)
        assertTrue("viewers read the common thread", SharedLists.hasThread(viewer, t, seesAll = false, thread = null))
        assertFalse("but do not write", SharedLists.canComment(viewer))
    }
}
