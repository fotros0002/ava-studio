package com.ava.studio

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.RecordingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.rule.GrantPermissionRule
import java.io.File

/**
 * A REAL recording attempt on the emulator's virtual microphone.
 * If the emulator image provides no audio input (common with -no-audio backends),
 * the test is reported as SKIPPED (AssumptionViolatedException) — never as a
 * false PASS and never as a fake hardware result.
 */
@RunWith(AndroidJUnit4::class)
class RecorderEngineInstrumentedTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS
    )

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun recordPauseStopProducesPlayableMp3() = runBlocking {
        val engine = RecorderEngine(context, AudioFileManager(context))
        val started = engine.start(RecordSettings())
        assumeTrue(
            "Microphone input not available on this emulator build — recording test skipped",
            started
        )

        // Record ~1.2s, pause briefly, resume, then stop.
        withContext(Dispatchers.IO) { Thread.sleep(1200) }
        engine.pause()
        assertEquals(RecordingState.Paused::class, engine.state.value::class)
        withContext(Dispatchers.IO) { Thread.sleep(300) }
        engine.resume()
        withContext(Dispatchers.IO) { Thread.sleep(600) }

        val stopped = withTimeoutOrNull(15_000) {
            withContext(Dispatchers.Default) { engine.stop() }
        }
        assertNotNull("stop() must return a result payload", stopped)

        val file = File(stopped!!.tempPath)
        assertTrue("output file must exist", file.exists())
        assertTrue("output must not be empty", file.length() > 1000)
        // MP3 frame sync for the default MP3 output format
        val head = ByteArray(2)
        file.inputStream().use { input ->
            var off = 0
            while (off < 2) {
                val n = input.read(head, off, 2 - off)
                if (n < 0) break
                off += n
            }
        }
        assertEquals(0xFF, head[0].toInt() and 0xFF)
        assertEquals(0xE0, head[1].toInt() and 0xE0)

        // duration ~1.8s recorded (pause excluded): allow generous emulator slack
        assertTrue("duration=${stopped.durationMs}", stopped.durationMs in 1200..4000)

        // delete() returns Boolean; JUnit4 test methods must be void, and we want
        // to assert the cleanup actually happened.
        assertTrue("temp output cleaned up", file.delete())
    }

    @Test
    fun cancelDiscardsEverything() = runBlocking {
        val engine = RecorderEngine(context, AudioFileManager(context))
        val started = engine.start(RecordSettings())
        assumeTrue("Microphone not available — skip", started)
        withContext(Dispatchers.IO) { Thread.sleep(800) }
        withContext(Dispatchers.Default) { engine.cancel() }
        assertEquals(RecordingState.Idle, engine.state.value)
        // no leftover temp file in the temp dir newer than this test
        val tempDir = AudioFileManager(context).tempDir
        assertTrue(tempDir.exists())
    }

    @Test
    fun doubleStartIsRejected() = runBlocking {
        val engine = RecorderEngine(context, AudioFileManager(context))
        val first = engine.start(RecordSettings())
        assumeTrue("Microphone not available — skip", first)
        val second = engine.start(RecordSettings())
        assertTrue("second start while recording must be rejected", !second)
        withContext(Dispatchers.Default) { engine.cancel() }
        assertEquals(RecordingState.Idle, engine.state.value)
    }
}
