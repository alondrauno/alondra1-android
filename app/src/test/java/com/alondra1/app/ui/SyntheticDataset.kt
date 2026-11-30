package com.alondra1.app.ui

import com.alondra1.app.AppContainer
import com.alondra1.app.core.FixedTimeSource
import com.alondra1.app.domain.Frequency
import com.alondra1.app.domain.RecurrenceRule
import com.alondra1.app.domain.SmartView
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration

/**
 * The shared synthetic dataset (alondra1-www config/screenshot-dataset.json, version 1; the same in alondra1-web
 * ui/dataset.json): fictional, no personal data, dates relative to the test clock's day. Used by the marketing
 * captures and the UI quality gate, so both show the same data.
 */
object SyntheticDataset {
    private data class Item(val title: String, val done: Boolean = false, val important: Boolean = false, val due: Long? = null,
                            val steps: List<String> = emptyList(), val weekly: Boolean = false)

    private val lists = listOf(
        "Weekly groceries" to listOf(Item("Fresh vegetables", done = true), Item("Milk"), Item("Coffee beans"), Item("Bread")),
        "Summer vacation" to listOf(Item("Book flights", done = true), Item("Reserve accommodation", done = true),
            Item("Check passports", important = true, due = 3), Item("Make a packing list", steps = listOf("Clothes", "Chargers", "Sunscreen")),
            Item("Plan airport transfer")),
        "Exam preparation" to listOf(Item("Review lecture notes", done = true), Item("Read chapter 4"), Item("Take a practice test", due = 2),
            Item("Make flashcards")),
        "Household chores" to listOf(Item("Vacuum the living room"), Item("Water the plants", weekly = true), Item("Take out the recycling")),
        "Weekend party" to listOf(Item("Send invitations", done = true), Item("Order the cake"), Item("Buy decorations"), Item("Make a playlist")),
    )

    /** Enters the dataset through the app's repositories, one second apart so the order is the same in every run. */
    fun seed(container: AppContainer, note: Boolean = false) = runBlocking {
        val today = container.time.today()
        val ids = mutableMapOf<String, String>()
        val clock = container.time as FixedTimeSource
        fun tick() { clock.clock = Clock.offset(clock.clock, Duration.ofSeconds(1)) }
        suspend fun add(item: Item, listId: String?, view: SmartView?) {
            tick()
            val task = container.todo.addTask(item.title, listId = listId, view = view, dueDate = item.due?.let { today.plusDays(it) },
                important = item.important)
            item.steps.forEach { container.todo.addStep(task.id, it) }
            if (item.weekly) container.todo.setRecurrence(task.id, RecurrenceRule(Frequency.Weekly))
            if (item.done) container.todo.setCompleted(task.id, true)
        }
        for ((name, items) in lists) {
            val list = container.todo.createList(name)
            ids[name] = list.id
            items.forEach { add(it, list.id, null) }
        }
        tick()
        val groceries = container.todo.addTask("Buy groceries for the week", listId = ids["Weekly groceries"], dueDate = today)
        container.todo.setMyDay(groceries.id, true)
        add(Item("Read two chapters of my book"), null, SmartView.MY_DAY)
        add(Item("Go for a 30-minute run", done = true), null, SmartView.MY_DAY)
        add(Item("Call Anna about Saturday", important = true), null, SmartView.MY_DAY)
        add(Item("Plan the weekend"), null, SmartView.MY_DAY)
        if (note) {
            tick()
            container.notes.create("Packing ideas", text = "Light jacket, adapters, the blue backpack")
        }
    }
}
