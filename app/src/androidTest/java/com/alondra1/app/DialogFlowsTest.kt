package com.alondra1.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.alondra1.app.data.local.EventEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flows that need a real device or emulator (text entry in dialogs, which Robolectric cannot drive). The shared Notes
 * editor is not part of the Android app any more: standalone Notes are a desktop module (Todo-first desktop spec §8).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DialogFlowsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val container get() = (rule.activity.application as HeyGendaApp).container

    /** Todo-first desktop spec §8 (T23): an event has no Meeting notes action, and there is no Notes tab. */
    @Test fun anEventHasNoMeetingNotesAndThereIsNoNotesTab() {
        val now = java.time.Instant.now()
        val event = runBlocking { container.calendar.save(EventEntity(id = "", title = "Planning", description = "Room 4", allDay = true,
            startDate = java.time.LocalDate.now(), endDate = java.time.LocalDate.now(), timeZoneId = "UTC", createdUtc = now, modifiedUtc = now)) }
        rule.waitUntilAtLeastOneExists(hasTestTag("tab:Planned"), 10_000)
        assertEquals(0, rule.onAllNodes(hasTestTag("tab:Notes")).fetchSemanticsNodes().size)
        rule.onNodeWithTag("tab:Planned").performClick()
        // The switch through its accessibility click, until the calendar shows (a tap during the tab transition is dropped).
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasTestTag("monthTitle")).fetchSemanticsNodes().isNotEmpty() || run {
                rule.onAllNodes(hasTestTag("plannedCalendar")).fetchSemanticsNodes().isNotEmpty() &&
                    run { rule.onNodeWithTag("plannedCalendar").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); false }
            }
        }
        rule.waitUntilAtLeastOneExists(hasText(event.title), 10_000)
        rule.onAllNodes(hasText(event.title))[0].performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("eventTitle"), 10_000)
        assertEquals(0, rule.onAllNodes(hasTestTag("meetingNotes")).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("Meeting notes")).fetchSemanticsNodes().size)
    }

    /** FEATURES_EXTENSION Part B §2: create a tag from the picker on a task, pick it again on a second task, remove it. */
    @Test fun tagPickerCreatesPicksAndRemovesTags() {
        runBlocking {
            container.todo.addTask("Book the ferry", view = com.alondra1.app.domain.SmartView.MY_DAY)
            container.todo.addTask("Pack", view = com.alondra1.app.domain.SmartView.MY_DAY)
        }
        fun openTask(title: String) {
            // Tests share one app process: the start tab is whatever the previous test left open.
            rule.waitUntilAtLeastOneExists(hasTestTag("tab:My Day"), 10_000)
            rule.onNodeWithTag("tab:My Day").performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag("task:$title"), 10_000)
            rule.onNodeWithTag("task:$title").performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag("addTag"), 10_000)
            rule.onNodeWithTag("addTag").performScrollTo().performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag("tagQuery"), 10_000)
        }
        openTask("Book the ferry")
        rule.onNodeWithTag("tagQuery").performTextInput("Travel")
        rule.waitUntilAtLeastOneExists(hasTestTag("createTag"), 10_000)
        rule.onNodeWithTag("createTag").performClick()
        rule.onNodeWithText("Done").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("tag:Travel"), 10_000)
        rule.onNodeWithContentDescription("Back").performClick()

        openTask("Pack")
        rule.onNodeWithTag("tagQuery").performTextInput("trav")
        rule.waitUntilAtLeastOneExists(hasTestTag("pick:Travel"), 10_000)
        rule.onNodeWithTag("pick:Travel").performClick()
        rule.onNodeWithText("Done").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("tag:Travel"), 10_000)
        assertEquals(1, runBlocking { container.tags.tags().size })
        assertEquals(2, runBlocking { container.tags.links().size })

        rule.onNodeWithContentDescription("Remove tag Travel").performClick()
        rule.waitUntil(10_000) { runBlocking { container.tags.links().size } == 1 }
    }
}
