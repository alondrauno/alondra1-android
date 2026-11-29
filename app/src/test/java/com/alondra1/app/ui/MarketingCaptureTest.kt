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
 * Landing V4 §4.2: the Android picture for the landing and Downloads pages, rendered from the real app UI (not
 * edited) on a 390×844 dp phone at 3× density, with the same fictional data as the landing page's travel example.
 * Written to `app/build/outputs/marketing/`; alondra1-www records the build and date in config/screenshots.json.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarketingCaptureTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = (rule.activity.application as Alondra1App).container

    private fun waitFor(tag: String) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun seed() = runBlocking {
        val today = container.time.today()
        val trip = container.todo.createList("Summer vacation")
        val ids = listOf("Book flights", "Reserve accommodation", "Check passports", "Make a packing list", "Plan airport transfer")
            .mapIndexed { i, title ->
                container.todo.addTask(title, listId = trip.id, dueDate = if (i == 2) today.plusDays(3) else null, important = i == 2).id
            }
        ids.take(2).forEach { container.todo.setCompleted(it, true) }
        container.todo.addTask("Take a morning walk", view = SmartView.MY_DAY)
        container.todo.addTask("Pick up groceries", view = SmartView.MY_DAY, dueDate = today)
    }

    @Test fun travelList() {
        seed()
        waitFor("tab:Lists"); rule.onNodeWithTag("tab:Lists").performClick()
        waitFor("list:Summer vacation"); rule.onNodeWithTag("list:Summer vacation").performClick()
        waitFor("task:Check passports")
        record("android-travel")
    }

    @Test fun myDay() {
        seed()
        waitFor("task:Take a morning walk")
        record("android-myday")
    }

    private fun record(name: String) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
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
