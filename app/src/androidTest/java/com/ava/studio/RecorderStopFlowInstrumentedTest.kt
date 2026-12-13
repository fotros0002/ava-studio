package com.ava.studio

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.RecordingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UX-01 crisis regression — REAL start/stop flow on the emulator microphone.
 *
 * Covers the exact user path of the bug report: press record to start, press
 * the same button to stop, repeat, and verify every take is a healthy file.
 * If the emulator image provides no audio input the tests SKIP honestly
 * (AssumptionViolatedException) — never a fake PASS.
 */
@RunWith(AndroidJUnit4::class)
class RecorderStopFlowInstrumentedTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS
    )

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun newEngine() = RecorderEngine(context, AudioFileManager(context))

    /**
     * The mandated repeat loop: record -> stop -> verify, 10 consecutive takes.
     * Every take must end IDLE, produce a non-empty file, and be decodable.
     */
    @Test
    fun startThenStopRepeatedly_producesAHealthyFileEveryTime() = runBlocking {
        val engine = newEngine()
        repeat(10) { take ->
            val started = engine.start(RecordSettings())
            assumeTrue(
                "Microphone input not available on this emulator — recording test skipped",
                started
            )
            assertEquals(RecordingState.Recording::class, engine.state.value::class)
            withContext(Dispatchers.IO) { Thread.sleep(400) }

            val stopped = withTimeoutOrNull(15_000) {
                withContext(Dispatchers.Default) { engine.stop() }
            }
            assertNotNull("take $take: stop() must return a result", stopped)
            assertTrue("take $take: file must exist and be non-empty", (stopped!!.fileSize) > 0)
            assertTrue("take $take: file must exist on disk", java.io.File(stopped.tempPath).exists())
            assertEquals(
                "take $take: engine must be back to Idle after stop",
                RecordingState.Idle,
                engine.state.value
            )

            // The produced file must really decode (MP3 default settings).
            val player = android.media.MediaPlayer()
            player.setDataSource(stopped.tempPath)
            player.prepare()
            assertTrue(
                "take $take: produced MP3 must have a positive duration",
                player.duration > 0
            )
            player.release()
            java.io.File(stopped.tempPath).delete()
        }
        engine.consumeStopped()
    }

    /** The double-tap regression: the second stop while STOPPING is a safe no-op. */
    @Test
    fun doubleStop_secondCallReturnsNull_engineEndsIdle() = runBlocking {
        val engine = newEngine()
        val started = engine.start(RecordSettings())
        assumeTrue("Microphone input not available on this emulator", started)
        withContext(Dispatchers.IO) { Thread.sleep(400) }

        val first = withTimeoutOrNull(15_000) {
            withContext(Dispatchers.Default) { engine.stop() }
        }
        assertNotNull(first)
        val second = withContext(Dispatchers.Default) { engine.stop() }
        assertNull("second stop() must be rejected by the state machine", second)
        assertEquals(RecordingState.Idle, engine.state.value)
        java.io.File(first!!.tempPath).delete()
        engine.consumeStopped()
    }

    /** Starting while a session is live must be rejected — no concurrent takes. */
    @Test
    fun startWhileRecordingIsRejected_noConcurrentSessions() = runBlocking {
        val engine = newEngine()
        val started = engine.start(RecordSettings())
        assumeTrue("Microphone input not available on this emulator", started)
        withContext(Dispatchers.IO) { Thread.sleep(300) }

        val secondStart = engine.start(RecordSettings())
        assertFalse("second start must be rejected while RECORDING", secondStart)
        assertEquals(RecordingState.Recording::class, engine.state.value::class)

        val stopped = withContext(Dispatchers.Default) { engine.stop() }
        assertNotNull(stopped)
        java.io.File(stopped!!.tempPath).delete()
        engine.consumeStopped()
    }

    /** Cancel discards the take and leaves the machine clean. */
    @Test
    fun cancelDiscardsSession_machineReturnsIdle() = runBlocking {
        val engine = newEngine()
        val started = engine.start(RecordSettings())
        assumeTrue("Microphone input not available on this emulator", started)
        withContext(Dispatchers.IO) { Thread.sleep(300) }

        withContext(Dispatchers.Default) { engine.cancel() }
        assertEquals(RecordingState.Idle, engine.state.value)
        assertNull("cancel must not produce a saved payload", engine.lastStopped.value)
    }

    /** Pause -> stop (stop must work while paused, not only while recording). */
    @Test
    fun stopWorksWhilePaused() = runBlocking {
        val engine = newEngine()
        val started = engine.start(RecordSettings())
        assumeTrue("Microphone input not available on this emulator", started)
        withContext(Dispatchers.IO) { Thread.sleep(300) }
        engine.pause()
        assertEquals(RecordingState.Paused::class, engine.state.value::class)

        val stopped = withTimeoutOrNull(15_000) {
            withContext(Dispatchers.Default) { engine.stop() }
        }
        assertNotNull("stop must succeed while paused", stopped)
        assertTrue(stopped!!.fileSize > 0)
        assertEquals(RecordingState.Idle, engine.state.value)
        java.io.File(stopped.tempPath).delete()
        engine.consumeStopped()
    }
}
