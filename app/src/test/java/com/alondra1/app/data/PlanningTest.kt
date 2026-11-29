package com.alondra1.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.TestSupport
import com.alondra1.app.domain.Planning
import com.alondra1.app.domain.TaskJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** FEATURES_EXTENSION Part A on Android: the Plan for me request and preview, and saving a plan as tasks. */
@RunWith(AndroidJUnit4::class)
class PlanningTest {
    private val plan = Json.parseToJsonElement("""
        {"title":"Weekend","description":"Calm","tasks":[
          {"title":"Groceries","description":"Market","suggestedDate":"2026-11-28","estimatedMinutes":45,"priority":"high","subtasks":[{"title":"Bread"},{"title":"Fruit"}]},
          {"title":"Walk","suggestedDate":null,"estimatedMinutes":60},
          {"title":"Call grandma"}]}
    """).jsonObject

    @Test fun draftRoundTripsAndDropsBlankRows() {
        val d = Planning.draftOf(plan)
        assertEquals(3, d.tasks.size)
        assertEquals(LocalDate.parse("2026-11-28"), d.tasks[0].date)
        assertEquals(listOf("Bread", "Fruit"), d.tasks[0].subtasks)
        assertTrue(d.tasks[0].important)
        val edited = d.copy(tasks = d.tasks.mapIndexed { i, t -> if (i == 1) t.copy(title = " ") else t })
        val back = Planning.planOf(edited)["tasks"]!!.jsonArray
        assertEquals(listOf("Groceries", "Call grandma"), back.map { it.jsonObject["title"]!!.jsonPrimitive.content })
    }

    @Test fun requestHasFreshIdsAndPreviousPlanOnlyWhenRevising() {
        val d = Planning.draftOf(plan)
        val a = Planning.requestBody(" weekend ", Planning.Period.WEEKEND, Planning.Detail.QUICK, Planning.Mode.CREATE, "en-US", "Europe/Berlin", previous = d)
        val b = Planning.requestBody("weekend", Planning.Period.WEEKEND, Planning.Detail.QUICK, Planning.Mode.REFINE, "en-US", "Europe/Berlin", instruction = " cheaper ", previous = d)
        assertNotEquals(a["requestId"], b["requestId"])
        assertEquals("weekend", a["topic"]!!.jsonPrimitive.content)
        assertEquals("android", a["platform"]!!.jsonPrimitive.content)
        assertNull(a["previousPlan"]); assertNull(a["instruction"])
        assertEquals("cheaper", b["instruction"]!!.jsonPrimitive.content)
        assertEquals(3, (b["previousPlan"] as JsonObject)["tasks"]!!.jsonArray.size)
    }

    @Test fun messagesAndUsageHaveNoCosts() {
        assertTrue(Planning.errorMessage("FEATURE_DISABLED", "x").contains("unavailable"))
        assertEquals("You've used this month's plans.", Planning.errorMessage("QUOTA_EXCEEDED", "You've used this month's plans."))
        val u = Json.parseToJsonElement("""{"available":true,"quota":{"plan":"free","scope":"user","limit":10,"used":3,"remaining":7,"resets_at":"2026-12-01T00:00:00Z"},"limits":{"per_minute":3,"per_hour":10,"per_utc_day":20}}""").jsonObject
        val lines = Planning.usageLines(u) { "1 Dec" }
        assertEquals("3 of 10 plans used this month by you", lines[0])
        assertEquals("7 plans left · resets 1 Dec", lines[1])
        assertFalse(lines.joinToString().contains("$"))
    }

    @Test fun savesSelectedRowsOnceAndUndoRemovesThem() = runBlocking<Unit> {
        val c = TestSupport.container()
        val d = Planning.draftOf(plan).let { it.copy(tasks = it.tasks.mapIndexed { i, t -> if (i == 2) t.copy(include = false) else t }) }
        val saved = c.todo.savePlan("s1", "Weekend", null, d.tasks, includeDates = false, myDay = false)
        assertEquals(saved, c.todo.savePlan("s1", "Weekend", null, d.tasks, includeDates = false, myDay = false))
        val tasks = c.db.tasks().inList(saved.listId).sortedBy { it.position }
        assertEquals(listOf("Groceries", "Walk"), tasks.map { it.title })
        assertTrue(tasks.none { it.completed || it.dueDate != null || it.myDayDate != null || it.remindersJson != "[]" })
        assertEquals("Market", tasks[0].notes)
        assertEquals(listOf("Bread", "Fruit"), TaskJson.steps(tasks[0].stepsJson).map { it.title })

        val home = c.todo.createList("Home")
        c.todo.addTask("Existing", listId = home.id)
        val added = c.todo.savePlan("s2", null, home.id, d.tasks, includeDates = true, myDay = true)
        val inHome = c.db.tasks().inList(home.id).sortedBy { it.position }
        assertEquals(listOf("Existing", "Groceries", "Walk"), inHome.map { it.title })
        assertEquals(LocalDate.parse("2026-11-28"), inHome[1].dueDate)
        assertEquals(c.time.today(), inHome[1].myDayDate)

        c.todo.undoPlan(added)
        assertEquals(listOf("Existing"), c.db.tasks().inList(home.id).filter { it.deletedUtc == null }.map { it.title })
        c.todo.undoPlan(saved)
        assertNull(c.db.taskLists().get(saved.listId)?.takeIf { it.deletedUtc == null })

        assertThrows(IllegalArgumentException::class.java) { runBlocking { c.todo.savePlan("s3", null, home.id, d.tasks.map { it.copy(include = false) }, false, false) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { c.todo.savePlan("s4", null, "missing", d.tasks, false, false) } }
    }

    // Analytics spec §8.1/§8.2: the plan gate follows the server; the words are the same on every client.
    @Test
    fun planGateFollowsTheServer() {
        fun json(s: String) = Json.parseToJsonElement(s).jsonObject
        assertFalse(Planning.entitled(json("""{"enabled":true,"quota":{"plan":"free","limit":0,"entitled":false}}""")))
        assertTrue(Planning.entitled(json("""{"enabled":true,"quota":{"plan":"personal","limit":100,"entitled":true}}""")))
        assertTrue(Planning.entitled(json("""{"enabled":true,"quota":{"plan":"free","limit":10}}""")))
        assertEquals(Planning.GATE_PLAN_BODY, Planning.errorMessage("PLAN_REQUIRED", "x"))
        val usage = json("""{"available":true,"quota":{"plan":"free","scope":"user","limit":0,"used":0,"remaining":0,"resets_at":"2026-12-01T00:00:00Z","entitled":false}}""")
        assertEquals(listOf("Plan for me is part of Personal and Friends & Family. Your plan doesn't include it."), Planning.usageLines(usage) { it })
    }
}
