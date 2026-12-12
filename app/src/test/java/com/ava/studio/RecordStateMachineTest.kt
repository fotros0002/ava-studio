package com.ava.studio

import com.ava.studio.domain.model.RecordingState
import com.ava.studio.domain.model.RecordStateMachine.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the recording state machine (UX-01 fix).
 * Every legal and illegal transition of [RecordStateMachine] is pinned here;
 * these tests run on the JVM in CI.
 */
class RecordStateMachineTest {

    // ---- legal transition table ----

    @Test
    fun startIsLegalOnlyFromIdle() {
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Idle, Command.START))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Recording(0), Command.START))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Paused(0), Command.START))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Preparing, Command.START))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Stopping(0), Command.START))
    }

    @Test
    fun startTransitionsIdleToPreparing() {
        assertEquals(
            RecordingState.Preparing,
            RecordStateMachineTestHelper.apply(RecordingState.Idle, Command.START)
        )
    }

    @Test
    fun prepareOkTransitionsToRecording() {
        assertEquals(
            RecordingState.Recording(0),
            RecordStateMachineTestHelper.apply(RecordingState.Preparing, Command.PREPARE_OK)
        )
    }

    @Test
    fun prepareFailReturnsToIdle() {
        assertEquals(
            RecordingState.Idle,
            RecordStateMachineTestHelper.apply(RecordingState.Preparing, Command.PREPARE_FAIL)
        )
    }

    @Test
    fun pauseIsLegalOnlyWhileRecording() {
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Recording(5), Command.PAUSE))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Idle, Command.PAUSE))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Paused(5), Command.PAUSE))
    }

    @Test
    fun resumeIsLegalOnlyWhilePaused() {
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Paused(5), Command.RESUME))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Recording(5), Command.RESUME))
    }

    @Test
    fun stopIsLegalFromRecordingAndPaused_notFromIdleOrBusy() {
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Recording(5), Command.STOP))
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Paused(5), Command.STOP))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Idle, Command.STOP))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Preparing, Command.STOP))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Stopping(5), Command.STOP))
    }

    @Test
    fun stopTransitionsToStopping_thenFinalizeReturnsToIdle() {
        // The machine is explicit: the elapsed clock comes from the caller
        // (the engine passes durationMs()), not implicitly from the source state.
        assertEquals(
            RecordingState.Stopping(500),
            RecordStateMachineTestHelper.apply(RecordingState.Recording(500), Command.STOP, elapsed = 500)
        )
        // The only legal way out of STOPPING is the finalize step (file written
        // or discarded) — exactly what the engine does after closing encoders.
        assertEquals(
            RecordingState.Idle,
            RecordStateMachineTestHelper.apply(RecordingState.Stopping(500), Command.FINALIZE)
        )
    }

    @Test
    fun cancelIsLegalOnlyWhileRecordingOrPaused() {
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Idle, Command.CANCEL))
        // Cancelling during PREPARING would race the in-flight start(); the UI
        // locks it and the machine rejects it (safe no-op).
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Preparing, Command.CANCEL))
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Recording(0), Command.CANCEL))
        assertTrue(RecordStateMachineTestHelper.legal(RecordingState.Paused(0), Command.CANCEL))
        assertFalse(RecordStateMachineTestHelper.legal(RecordingState.Stopping(0), Command.CANCEL))
    }

    // ---- the two crisis regressions ----

    @Test
    fun doubleStopIsANoOp_secondCallReturnsNull() {
        var s: RecordingState = RecordingState.Recording(1000)
        s = RecordStateMachineTestHelper.apply(s, Command.STOP)!! // first tap
        // second tap on the same button while STOPPING: must be rejected
        assertNull(RecordStateMachineTestHelper.apply(s, Command.STOP))
    }

    @Test
    fun startWhileStoppingIsRejected() {
        val s = RecordStateMachineTestHelper.apply(RecordingState.Recording(10), Command.STOP)!!
        assertNull(RecordStateMachineTestHelper.apply(s, Command.START))
    }

    @Test
    fun pauseWhileStoppingIsRejected() {
        val s = RecordStateMachineTestHelper.apply(RecordingState.Recording(10), Command.STOP)!!
        assertNull(RecordStateMachineTestHelper.apply(s, Command.PAUSE))
    }

    // ---- full happy-path walk ----

    @Test
    fun fullHappyPathIdleToSaved() {
        var s: RecordingState = RecordingState.Idle
        s = RecordStateMachineTestHelper.apply(s, Command.START)!!      // PREPARING
        s = RecordStateMachineTestHelper.apply(s, Command.PREPARE_OK)!! // RECORDING
        s = RecordStateMachineTestHelper.apply(s, Command.PAUSE, 700)!! // PAUSED
        s = RecordStateMachineTestHelper.apply(s, Command.RESUME, 700)!! // RECORDING
        s = RecordStateMachineTestHelper.apply(s, Command.STOP, 1200)!! // STOPPING
        assertEquals(RecordingState.Idle, RecordStateMachineTestHelper.apply(s, Command.FINALIZE)!!)
    }

    // ---- helpers predicates ----

    @Test
    fun isActiveOnlyForRecordingAndPaused() {
        assertTrue(RecordStateMachineTestHelper.active(RecordingState.Recording(0)))
        assertTrue(RecordStateMachineTestHelper.active(RecordingState.Paused(0)))
        assertFalse(RecordStateMachineTestHelper.active(RecordingState.Idle))
        assertFalse(RecordStateMachineTestHelper.active(RecordingState.Preparing))
        assertFalse(RecordStateMachineTestHelper.active(RecordingState.Stopping(0)))
    }

    @Test
    fun isBusyOnlyForPreparingAndStopping() {
        assertTrue(RecordStateMachineTestHelper.busy(RecordingState.Preparing))
        assertTrue(RecordStateMachineTestHelper.busy(RecordingState.Stopping(0)))
        assertFalse(RecordStateMachineTestHelper.busy(RecordingState.Recording(0)))
        assertFalse(RecordStateMachineTestHelper.busy(RecordingState.Idle))
    }

    @Test
    fun illegalCommandIsANullNoOp_neverCrashes() {
        // STOP from IDLE (the classic "user taps stop twice very fast") must be a
        // safe no-op, never an exception.
        assertNull(RecordStateMachineTestHelper.apply(RecordingState.Idle, Command.STOP))
        assertNull(RecordStateMachineTestHelper.apply(RecordingState.Idle, Command.PAUSE))
        assertNull(RecordStateMachineTestHelper.apply(RecordingState.Idle, Command.RESUME))
        assertNull(RecordStateMachineTestHelper.apply(RecordingState.Recording(0), Command.RESUME))
    }
}

/** Thin adapter so the tests read like the domain API without exposing internals. */
private object RecordStateMachineTestHelper {
    fun legal(state: RecordingState, command: Command): Boolean =
        com.ava.studio.domain.model.RecordStateMachine.isLegal(state, command)

    fun apply(state: RecordingState, command: Command, elapsed: Long = 0L): RecordingState? =
        com.ava.studio.domain.model.RecordStateMachine.transition(state, command, elapsed)

    fun active(state: RecordingState): Boolean =
        com.ava.studio.domain.model.RecordStateMachine.isActive(state)

    fun busy(state: RecordingState): Boolean =
        com.ava.studio.domain.model.RecordStateMachine.isBusy(state)
}
