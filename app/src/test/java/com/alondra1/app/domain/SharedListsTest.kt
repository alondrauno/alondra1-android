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
}
