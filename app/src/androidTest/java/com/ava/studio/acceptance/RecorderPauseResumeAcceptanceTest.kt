package com.ava.studio.acceptance

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.RecordingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Acceptance T15/T16 — real microphone recording state machine on the device:
 *
 * T15: record → PAUSE → RESUME → keep recording the SAME case → stop. The
 *   final duration must count ONLY the recorded audio (the paused interval is
 *   excluded), the file must be playable-sized, and nothing recorded before
 *   the pause may be lost.
 * T16: STOP ends the case; a new START creates a NEW file/case (separate
 *   temp paths), never overwriting the previous one.
 */
@RunWith(AndroidJUnit4::class)
class RecorderPauseResumeAcceptanceTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var engine: RecorderEngine

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.RECORD_AUDIO
        )
        engine = RecorderEngine(context, AudioFileManager(context))
    }

    private suspend fun awaitElapsed(minMs: Long, timeoutMs: Long): Long {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val s = engine.state.value
            if (s is RecordingState.Recording && s.elapsedMs >= minMs) return s.elapsedMs
            if (s is RecordingState.Paused && s.elapsedMs >= minMs) return s.elapsedMs
            delay(100)
        }
        return -1L
    }

    /** T15: pause excludes the paused interval; resume continues the same case. */
    @Test
    fun t15_pauseResumeContinuesSameCaseWithoutLosingAudio(): Unit = runBlocking {
        assertTrue("recording must start with mic permission", engine.start(RecordSettings()))

        val beforePause = awaitElapsed(minMs = 2_500, timeoutMs = 10_000)
        assertTrue("must record ≥2.5 s before pausing (got $beforePause)", beforePause >= 2_500)

        engine.pause()
        assertTrue("state must be Paused after pause()", engine.state.value is RecordingState.Paused)
        val pausedAt = (engine.state.value as RecordingState.Paused).elapsedMs

        delay(1_500) // the paused interval — must NOT count into the final duration

        engine.resume()
        assertTrue("state must return to Recording after resume()", engine.state.value is RecordingState.Recording)
        val resumed = (engine.state.value as RecordingState.Recording).elapsedMs
        assertTrue(
            "resume must continue from the pre-pause elapsed ($resumed vs $pausedAt)",
            resumed >= pausedAt
        )

        val afterResume = awaitElapsed(minMs = pausedAt + 2_000, timeoutMs = 15_000)
        assertTrue("must record ≥2 s more after resume (got $afterResume)", afterResume >= pausedAt + 2_000)

        val stopped = engine.stop()
        assertNotNull("stop must produce a savable recording", stopped)
        val stoppedDuration = stopped!!.durationMs
        assertTrue(
            "final duration must include pre-pause + post-resume audio " +
                "($stoppedDuration ms; paused interval excluded)",
            stoppedDuration >= pausedAt + 1_800
        )
        assertTrue(
            "final duration must NOT include the 1.5 s paused interval " +
                "($stoppedDuration ms vs elapsed ${afterResume} ms)",
            stoppedDuration <= afterResume + 800
        )
        val file = File(stopped.tempPath)
        assertTrue("final file must exist", file.exists())
        assertTrue("final file must have encoded bytes", file.length() > 1_000L)
        file.delete()
    }

    /** T16: stop finalizes the case; a new start produces a NEW file, not an overwrite. */
    @Test
    fun t16_stopThenStartCreatesNewCase(): Unit = runBlocking {
        assertTrue(engine.start(RecordSettings()))
        val first = awaitElapsed(minMs = 1_200, timeoutMs = 10_000)
        assertTrue("first case must record ≥1.2 s (got $first)", first >= 1_200)
        val stopped1 = engine.stop()
        assertNotNull(stopped1)
        val path1 = stopped1!!.tempPath
        assertTrue("first case file must exist", File(path1).exists())

        assertTrue("second start must create a new case", engine.start(RecordSettings()))
        val second = awaitElapsed(minMs = 1_200, timeoutMs = 10_000)
        assertTrue(second >= 1_200)
        val stopped2 = engine.stop()
        assertNotNull(stopped2)
        val path2 = stopped2!!.tempPath

        assertTrue("new case must be a NEW file (T16)", path1 != path2)
        assertTrue("first case must be preserved after starting a new one", File(path1).exists())
        assertTrue("second case must exist", File(path2).exists())
        File(path1).delete()
        File(path2).delete()
    }
}
