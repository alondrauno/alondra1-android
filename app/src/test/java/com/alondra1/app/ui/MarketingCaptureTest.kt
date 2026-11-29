package com.alondra1.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.Alondra1App
import com.alondra1.app.MainActivity
import com.alondra1.app.TestApp
import com.alondra1.app.data.settings.BackgroundCatalog
import com.alondra1.app.data.settings.BackgroundSettings
import com.alondra1.app.data.settings.ThemeMode
import com.alondra1.app.domain.Frequency
import com.alondra1.app.domain.RecurrenceRule
import com.alondra1.app.domain.SmartView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * Marketing captures for the public website (AL1-SPEC-0014 §9), rendered from the real app UI (not edited) on a
 * 390×844 dp phone at 3× density: My Day and the Summer vacation list, each in the light and the dark theme, with the
 * approved mountain background turned on in Settings → Background (the app's own setting; Android starts without a
 * picture). The data is the shared synthetic dataset of alondra1-www config/screenshot-dataset.json, version 1.
 * Written to `app/build/outputs/marketing/` (uploaded by CI); alondra1-www records them in config/screenshots.json.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarketingCaptureTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = (rule.activity.application as Alondra1App).container

    private fun idle(ms: Long = 100) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun waitFor(tag: String) = try {
        rule.waitUntil(10_000) {
            idle()
            rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("timed out waiting for the node tagged '$tag'", e)
    }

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

    private fun seed() = runBlocking {
        val today = container.time.today()
        val ids = mutableMapOf<String, String>()
        // One second per task keeps the creation order (and so the sort order) the same in every run and theme.
        val clock = container.time as com.alondra1.app.core.FixedTimeSource
        fun tick() { clock.clock = java.time.Clock.offset(clock.clock, java.time.Duration.ofSeconds(1)) }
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
        container.settings.setBackground(BackgroundSettings(image = BackgroundCatalog.DEFAULT))
    }

    @Test fun light() = capture(ThemeMode.LIGHT, "light")

    @Test fun dark() = capture(ThemeMode.DARK, "dark")

    /** One theme per test, so each starts from a fresh activity on My Day. */
    private fun capture(mode: ThemeMode, theme: String) {
        seed()
        runBlocking { container.settings.setTheme(mode) }
        waitFor("task:Read two chapters of my book")
        waitFor("workspace-background") // the mountain picture is decoded off the main thread
        record("android-myday-$theme")
        waitFor("tab:Lists"); rule.onNodeWithTag("tab:Lists").performClick()
        waitFor("list:Summer vacation"); rule.onNodeWithTag("list:Summer vacation").performClick()
        waitFor("task:Check passports")
        waitFor("workspace-background")
        record("android-lists-$theme")
    }

    private fun record(name: String) {
        idle(600)
        rule.waitForIdle()
        val dir = File("build/outputs/marketing").apply { mkdirs() }
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 10_000)
    }
}
