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

    private fun seed() {
        SyntheticDataset.seed(container)
        runBlocking { container.settings.setBackground(BackgroundSettings(image = BackgroundCatalog.DEFAULT)) }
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
