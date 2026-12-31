package com.ava.studio.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ava.studio.core.designsystem.AvaTheme
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.StoppedRecording
import com.ava.studio.feature.dashboard.SavePreviewDialogShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * P0-C regression test of Issue #7: the old preview dialog put four buttons in
 * the confirm/dismiss slots which Material3 renders on ONE horizontal row, so
 * the buttons collided on real devices. The reworked layout must keep every
 * action visible, tappable and NON-OVERLAPPING — at normal and large font
 * scales — and every action must actually fire its callback.
 */
@RunWith(AndroidJUnit4::class)
class SavePreviewDialogUiTest {

    private fun fakeStopped() = StoppedRecording(
        tempPath = "/tmp/nothing.mp3",
        suggestedTitle = "ضبط آزمایشی",
        durationMs = 65_000,
        fileSize = 512 * 1024,
        format = AudioFormat.MP3,
        bitrateKbps = 192,
        sampleRateHz = 48_000,
        peaks = (1..80).map { 0.2f + 0.6f * kotlin.math.abs(kotlin.math.sin(it / 3f)) },
        bookmarks = emptyList()
    )

    @get:org.junit.Rule
    val rule = createComposeRule()

    private fun setShell(callbacks: MutableMap<String, Int>, fontScale: Float = 1.0f) {
        val stopped = fakeStopped()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2.625f, fontScale = fontScale)
            ) {
                AvaTheme {
                    SavePreviewDialogShell(
                        stopped = stopped,
                        onPlay = { callbacks.merge("play", 1, Int::plus) },
                        onStopPlay = { callbacks.merge("stopPlay", 1, Int::plus) },
                        onSave = { callbacks.merge("save_$it", 1, Int::plus) },
                        onTranscribe = { callbacks.merge("transcribe_$it", 1, Int::plus) },
                        onRedo = { callbacks.merge("redo", 1, Int::plus) },
                        onDelete = { callbacks.merge("delete", 1, Int::plus) }
                    )
                }
            }
        }
    }

    private fun assertActionsDoNotOverlap() {
        val labels = listOf("ذخیره در آرشیو", "تبدیل به متن", "ضبط مجدد", "حذف")
        val nodes = labels.map { label ->
            rule.onNodeWithText(label)
                .assertIsDisplayed()
                .fetchSemanticsNode()
        }
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val a = nodes[i].boundsInRoot
                val b = nodes[j].boundsInRoot
                val intersects = a.left < b.right && b.left < a.right &&
                    a.top < b.bottom && b.top < a.bottom
                assertFalse(
                    "action buttons overlap: «${labels[i]}» $a × «${labels[j]}» $b",
                    intersects
                )
            }
        }
    }

    @Test
    fun a_actionsAreVisibleAndNeverOverlapAtDefaultFontScale() {
        setShell(mutableMapOf())
        assertActionsDoNotOverlap()
    }

    @Test
    fun b_actionsAreVisibleAndNeverOverlapAtLargeFontScale() {
        setShell(mutableMapOf(), fontScale = 1.5f)
        assertActionsDoNotOverlap()
    }

    @Test
    fun c_everyActionFiresItsRealCallback() {
        val callbacks = mutableMapOf<String, Int>()
        setShell(callbacks)

        rule.onNodeWithText("ذخیره در آرشیو").performClick()
        rule.onNodeWithText("تبدیل به متن").performClick()
        rule.onNodeWithText("ضبط مجدد").performClick()
        rule.onNodeWithText("حذف").performClick()
        rule.onNodeWithText("پخش").performClick()
        rule.onNodeWithText("توقف پخش").performClick()

        // The name field keeps the suggested title; save/transcribe must pass it.
        assertEquals(1, callbacks["save_ضبط آزمایشی"])
        assertEquals(1, callbacks["transcribe_ضبط آزمایشی"])
        assertEquals(1, callbacks["redo"])
        assertEquals(1, callbacks["delete"])
        assertEquals(1, callbacks["play"])
        assertEquals(1, callbacks["stopPlay"])
    }

    @Test
    fun d_blankTitleFallsBackToSuggestedTitle() {
        val callbacks = mutableMapOf<String, Int>()
        setShell(callbacks)
        rule.onNodeWithText("ضبط آزمایشی").performTextClearance()
        rule.onNodeWithText("ذخیره در آرشیو").performClick()
        assertTrue(
            "blank title must fall back to the suggested title",
            callbacks.containsKey("save_ضبط آزمایشی")
        )
    }
}
