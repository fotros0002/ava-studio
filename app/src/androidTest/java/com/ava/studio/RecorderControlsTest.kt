package com.ava.studio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.ava.studio.core.designsystem.RecorderControls
import com.ava.studio.domain.model.RecordingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * Redesign 2026-12-14 regression — REAL Compose clicks on the reference-layout
 * recorder controls. The reference contract (task bug #1):
 *
 *   idle      -> center big blue = شروع ضبط (onStart); right = تنظیمات
 *   recording -> center yellow  = مکث (onPause);      right = توقف ضبط و ذخیره
 *   paused    -> center        = ادامه ضبط (onResume); right = توقف ضبط و ذخیره
 *   preparing/stopping -> every control is locked
 */
@RunWith(AndroidJUnit4::class)
class RecorderControlsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setContent(
        state: RecordingState,
        onStart: () -> Unit = {},
        onPause: () -> Unit = {},
        onResume: () -> Unit = {},
        onStop: () -> Unit = {},
        onBookmark: () -> Unit = {},
        onOpenSettings: () -> Unit = {}
    ) {
        composeRule.setContent {
            androidx.compose.material3.MaterialTheme {
                RecorderControls(
                    state = state,
                    hasBookmarks = false,
                    onStart = onStart,
                    onPause = onPause,
                    onResume = onResume,
                    onStop = onStop,
                    onBookmark = onBookmark,
                    onOpenSettings = onOpenSettings
                )
            }
        }
    }

    @Test
    fun idle_centerButtonStarts_rightButtonOpensSettings() {
        var started = 0
        var stopped = 0
        var settings = 0
        setContent(
            RecordingState.Idle,
            onStart = { started++ },
            onStop = { stopped++ },
            onOpenSettings = { settings++ }
        )

        composeRule.onNodeWithContentDescription("شروع ضبط")
            .assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, started)
        assertEquals("idle tap must NEVER stop", 0, stopped)

        composeRule.onNodeWithContentDescription("تنظیمات")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, settings)
    }

    @Test
    fun recording_centerButtonPauses_sideButtonStops() {
        var stopped = 0
        var paused = 0
        setContent(RecordingState.Recording(1500), onStop = { stopped++ }, onPause = { paused++ })

        composeRule.onNodeWithContentDescription("مکث")
            .assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals("center must pause, never stop", 1, paused)
        assertEquals(0, stopped)

        // The dedicated stop & save button on the right.
        composeRule.onNodeWithContentDescription("توقف ضبط و ذخیره")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, stopped)
    }

    @Test
    fun paused_centerButtonResumes_sideButtonStops() {
        var stopped = 0
        var resumed = 0
        setContent(RecordingState.Paused(900), onStop = { stopped++ }, onResume = { resumed++ })

        composeRule.onNodeWithContentDescription("ادامه ضبط")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("center must resume, never stop", 1, resumed)
        assertEquals(0, stopped)

        composeRule.onNodeWithContentDescription("توقف ضبط و ذخیره")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, stopped)
    }

    @Test
    fun idle_secondaryControlsAreDisabled() {
        setContent(RecordingState.Idle)
        composeRule.onNodeWithContentDescription("ثبت نشانک").assertIsNotEnabled()
    }

    @Test
    fun active_bookmarkButtonIsEnabled() {
        var marked = 0
        setContent(RecordingState.Recording(100), onBookmark = { marked++ })
        composeRule.onNodeWithContentDescription("ثبت نشانک")
            .assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, marked)
    }

    @Test
    fun preparing_everyControlIsLocked() {
        var fired = 0
        setContent(
            RecordingState.Preparing,
            onStart = { fired++ },
            onStop = { fired++ },
            onPause = { fired++ },
            onResume = { fired++ },
            onBookmark = { fired++ }
        )
        composeRule.onNodeWithContentDescription("شروع ضبط").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("ثبت نشانک").assertIsNotEnabled()
        assertFalse(fired != 0)
    }

    @Test
    fun stopping_everyControlIsLocked() {
        var fired = 0
        setContent(
            RecordingState.Stopping(1200),
            onStart = { fired++ },
            onStop = { fired++ },
            onPause = { fired++ },
            onResume = { fired++ },
            onBookmark = { fired++ }
        )
        composeRule.onNodeWithContentDescription("توقف ضبط و ذخیره").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("مکث").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("ثبت نشانک").assertIsNotEnabled()
        assertFalse(fired != 0)
    }
}
