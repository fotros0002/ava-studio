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
 * UX-01 redesign regression — REAL Compose clicks on the redesigned recorder
 * controls. The core user complaint was: "I tap the record button to start,
 * I tap the same button again and nothing stops." These tests pin the new
 * zero-ambiguity contract of [RecorderControls]:
 *
 *   idle      -> tap the big button  = onStart
 *   recording -> tap the SAME button = onStop
 *   paused    -> tap the SAME button = onStop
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
        onBookmark: () -> Unit = {}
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
                    onBookmark = onBookmark
                )
            }
        }
    }

    @Test
    fun idle_primaryButtonIsStart_clickFiresOnStart_notOnStop() {
        var started = 0
        var stopped = 0
        setContent(RecordingState.Idle, onStart = { started++ }, onStop = { stopped++ })

        composeRule.onNodeWithContentDescription("شروع ضبط")
            .assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, started)
        assertEquals("idle tap must NEVER stop", 0, stopped)
    }

    @Test
    fun recording_tappingTheSameButtonStops() {
        var stopped = 0
        var paused = 0
        setContent(RecordingState.Recording(1500), onStop = { stopped++ }, onPause = { paused++ })

        // The primary button now reads "توقف ضبط و ذخیره" — stop & save.
        composeRule.onNodeWithContentDescription("توقف ضبط و ذخیره")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, stopped)
        assertEquals("the primary button must not pause", 0, paused)
    }

    @Test
    fun paused_tappingTheSameButtonEndsTheRecording() {
        var stopped = 0
        var resumed = 0
        setContent(RecordingState.Paused(900), onStop = { stopped++ }, onResume = { resumed++ })

        composeRule.onNodeWithContentDescription("پایان ضبط و ذخیره")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, stopped)
        assertEquals("the primary button must not resume", 0, resumed)
    }

    @Test
    fun recording_pauseButtonIsASeparateControl() {
        var paused = 0
        var stopped = 0
        setContent(
            RecordingState.Recording(100),
            onPause = { paused++ },
            onStop = { stopped++ }
        )
        composeRule.onNodeWithContentDescription("مکث")
            .assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, paused)
        assertEquals(0, stopped)
    }

    @Test
    fun paused_pauseButtonBecomesResume() {
        var resumed = 0
        setContent(RecordingState.Paused(100), onResume = { resumed++ })
        composeRule.onNodeWithContentDescription("ادامه ضبط")
            .assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, resumed)
    }

    @Test
    fun idle_secondaryControlsAreDisabled() {
        setContent(RecordingState.Idle)
        composeRule.onNodeWithContentDescription("مکث").assertIsNotEnabled()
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
        // The primary button is disabled while preparing…
        composeRule.onNodeWithContentDescription("شروع ضبط").assertIsNotEnabled()
        // …and the secondaries are disabled because the session is not active.
        composeRule.onNodeWithContentDescription("مکث").assertIsNotEnabled()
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
