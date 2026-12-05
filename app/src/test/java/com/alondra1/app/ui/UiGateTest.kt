package com.alondra1.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.HeyGendaApp
import com.alondra1.app.MainActivity
import com.alondra1.app.TestApp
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
import kotlin.math.abs

/**
 * UI quality gate for Android (AL1-SPEC-0014 §10–§12; heygenda-strategy quality/TEST-MATRIX.md): every main screen in
 * the light and the dark theme, on a small phone, a large phone and a small phone with the largest font size, with the
 * shared synthetic dataset. On each screen:
 *
 * - accessibility: every control a person can tap has a name a screen reader can say and a touch target of at least
 *   48×48 dp (contrast of the color roles is checked by tools/design_lint.py);
 * - layout: nothing sticks out sideways past the screen, unless it is inside something that scrolls sideways (text cut
 *   off inside its box is caught by the visual review and baselines: Robolectric's text layout results are not reliable);
 * - visual: the screen is drawn to build/outputs/ui-gate/<device>/<screen>-<theme>.png and, with A1_VISUAL=1 (the CI
 *   job ui-visual, a fixed runner image), compared with the reviewed baseline in src/test/ui-baselines/<device>/.
 *
 * The phone is portrait (the app does not lock orientation; landscape and tablets are covered by
 * TabletAndOnboardingTest). The test clock is fixed (TestApp), so dates are the same in every run.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class UiGateTest(private val device: String) {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val container get() = (rule.activity.application as HeyGendaApp).container
    private fun idle(ms: Long = 100) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun waitFor(tag: String) = try {
        rule.waitUntil(10_000) { idle(); rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("timed out waiting for the node tagged '$tag'", e)
    }

    private fun tab(name: String) { waitFor("tab:$name"); rule.onNodeWithTag("tab:$name").performClick() }
    private fun tap(tag: String) { waitFor(tag); rule.onNodeWithTag(tag).performClick() }

    /** Scrolls a lazy list until the node is composed, as a person scrolls to it on a small screen. */
    private fun scrollTo(container: String, tag: String) {
        waitFor(container)
        // The list fills from the database after it appears: try again until the node is there to scroll to.
        try {
            rule.waitUntil(10_000) {
                idle()
                runCatching { rule.onNodeWithTag(container).performScrollToNode(hasTestTag(tag)) }.isSuccess
            }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("'$tag' never appeared in '$container'", e)
        }
        waitFor(tag)
    }

    @Test fun myDay() = screen("myday") { waitFor("task:Read two chapters of my book") }
    @Test fun planned() = screen("planned") { tab("Planned"); scrollTo("taskList", "task:Check passports") }
    @Test fun plannedCalendar() = screen("planned-calendar") {
        tab("Planned"); waitFor("plannedCalendar")
        rule.onNodeWithTag("plannedCalendar").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("dayHeading")
    }
    @Test fun lists() = screen("lists") { tab("Lists"); scrollTo("destinations", "list:Summer vacation") }
    @Test fun list() = screen("list") { tab("Lists"); scrollTo("destinations", "list:Summer vacation"); tap("list:Summer vacation"); waitFor("task:Check passports") }
    @Test fun taskDetail() = screen("task") {
        tab("Lists"); scrollTo("destinations", "list:Summer vacation"); tap("list:Summer vacation")
        scrollTo("taskList", "task:Make a packing list"); tap("task:Make a packing list"); waitFor("taskTitle")
    }
    @Test fun notes() = screen("notes") { tab("Notes"); waitFor("note:Packing ideas") }
    @Test fun settings() = screen("settings") {
        waitFor("tab:My Day")
        rule.onNodeWithContentDescription("Account and settings").performClick()
        waitFor("tagSettings")
    }

    /** Seeds the dataset, opens the screen, then checks it in each theme (the theme changes in place, as in Settings). */
    private fun screen(name: String, open: () -> Unit) {
        SyntheticDataset.seed(container, note = true)
        open()
        val problems = mutableListOf<String>()
        for ((mode, theme) in listOf(ThemeMode.LIGHT to "light", ThemeMode.DARK to "dark")) {
            runBlocking { container.settings.setTheme(mode) }
            settle()
            problems += accessibilityProblems().map { "$theme: $it" }
            problems += layoutProblems().map { "$theme: $it" }
            problems += visualProblems(capture("$name-$theme"), "$name-$theme")
        }
        assertTrue("$device $name:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    private fun settle() {
        idle(600)
        rule.waitForIdle()
    }

    private fun accessibilityProblems(): List<String> {
        val min = with(rule.density) { 48.dp.toPx() } - 0.5f
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { n ->
            val bounds = n.boundsInRoot
            // Only what is fully on screen: a control scrolled partly out of view (clipped by its list, the composer or
            // the bottom bar) is checked where it is fully visible.
            if (bounds.isEmpty || bounds.top < root.top || bounds.bottom > root.bottom) return@mapNotNull null
            if (bounds.height < n.size.height - 1 || bounds.width < n.size.width - 1) return@mapNotNull null
            val touch = n.touchBoundsInRoot
            when {
                label(n).isBlank() -> "unlabelled control ${describe(n)}"
                touch.width < min || touch.height < min ->
                    "small touch target ${describe(n)}: ${(touch.width / rule.density.density).toInt()}×${(touch.height / rule.density.density).toInt()} dp"
                else -> null
            }
        }
    }

    private fun layoutProblems(): List<String> {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val width = root.boundsInRoot.right
        val out = mutableListOf<String>()
        fun walk(n: SemanticsNode, inSideScroll: Boolean) {
            val scrolls = inSideScroll || n.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null
            val b = n.boundsInRoot
            if (!scrolls && !b.isEmpty && b.right > 0 && b.left < width && (b.right > width + 1 || b.left < -1)) {
                out += "cut at the screen edge: ${describe(n)}"
            }
            n.children.forEach { walk(it, scrolls) }
        }
        walk(root, false)
        return out
    }

    private fun label(n: SemanticsNode): String = listOfNotNull(
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
        n.config.getOrNull(SemanticsProperties.EditableText)?.text,
    ).joinToString(" ").trim()

    private fun describe(n: SemanticsNode) =
        (n.config.getOrNull(SemanticsProperties.TestTag) ?: label(n).ifBlank { "#${n.id}" }) + " at ${n.boundsInRoot}"

    private fun capture(name: String): Bitmap {
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        // Drawn straight from the window's view: captureToImage waits for a frame Robolectric's paused looper never sends.
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val dir = File("build/outputs/ui-gate/$device").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    /**
     * With A1_VISUAL=1: differs from the reviewed baseline in at most 0.1 % of pixels (a pixel differs when a channel
     * moves by more than 24 of 255, which absorbs anti-aliasing). A missing baseline is a failure, not a pass.
     */
    private fun visualProblems(actual: Bitmap, name: String): List<String> {
        if (System.getenv("A1_VISUAL") != "1") return emptyList()
        val file = File("src/test/ui-baselines/$device/$name.png")
        if (!file.exists()) return listOf("no reviewed baseline ${file.path} (run the ci workflow with visual_candidates)")
        val expected = BitmapFactory.decodeFile(file.path)
        if (expected.width != actual.width || expected.height != actual.height) {
            return listOf("$name: size ${actual.width}×${actual.height}, baseline ${expected.width}×${expected.height}")
        }
        val a = IntArray(actual.width * actual.height).also { actual.getPixels(it, 0, actual.width, 0, 0, actual.width, actual.height) }
        val e = IntArray(a.size).also { expected.getPixels(it, 0, expected.width, 0, 0, expected.width, expected.height) }
        var differing = 0
        for (i in a.indices) {
            val x = a[i]; val y = e[i]
            if (x != y && (0..24 step 8).any { s -> abs(((x shr s) and 0xFF) - ((y shr s) and 0xFF)) > 24 }) differing++
        }
        val ratio = differing.toDouble() / a.size
        return if (ratio > 0.001) listOf("$name: ${"%.2f".format(ratio * 100)} % of pixels differ from the baseline (see build/outputs/ui-gate/$device)") else emptyList()
    }
}

@Config(application = TestApp::class, qualifiers = "w360dp-h640dp-xhdpi")
class UiGateSmallPhoneTest : UiGateTest("small-phone")

@Config(application = TestApp::class, qualifiers = "w412dp-h915dp-xhdpi")
class UiGateLargePhoneTest : UiGateTest("large-phone")

@Config(application = TestApp::class, qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2.0f)
class UiGateLargeFontTest : UiGateTest("large-font")
