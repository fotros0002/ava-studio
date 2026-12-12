package com.ava.studio.domain.model

/**
 * Pure transition table of the AVA recording state machine.
 *
 * Kept free of Android dependencies so every legal/illegal transition can be
 * unit-tested on the JVM (RecordStateMachineTest). The engine consults it for
 * every state change, so the UI can never observe a nonsense sequence such as
 * RECORDING -> PAUSED without a live session, or two concurrent STOPPING runs.
 *
 * Legal transitions:
 *   IDLE      -> PREPARING              (start requested)
 *   PREPARING -> RECORDING | IDLE       (init succeeded / init failed)
 *   RECORDING -> PAUSED | STOPPING | IDLE (pause / stop / fatal error)
 *   PAUSED    -> RECORDING | STOPPING | IDLE (resume / stop / fatal error)
 *   STOPPING  -> IDLE                   (file finalized or discarded)
 */
object RecordStateMachine {

    /** Commands the UI/engine can issue against the machine. */
    enum class Command { START, PREPARE_OK, PREPARE_FAIL, PAUSE, RESUME, STOP, CANCEL, FINALIZE, FATAL_ERROR }

    /** The single source of truth for "which command is legal from which state". */
    fun isLegal(state: RecordingState, command: Command): Boolean = when (command) {
        Command.START -> state is RecordingState.Idle
        Command.PREPARE_OK -> state is RecordingState.Preparing
        Command.PREPARE_FAIL -> state is RecordingState.Preparing
        Command.PAUSE -> state is RecordingState.Recording
        Command.RESUME -> state is RecordingState.Paused
        Command.STOP -> state is RecordingState.Recording || state is RecordingState.Paused
        // CANCEL is legal only while a session is live. Cancelling during
        // PREPARING would race the in-flight start() (which runs off the main
        // thread) and could leave a session running after the user cancelled —
        // so during PREPARING the UI locks cancel too, and the command is a
        // safe no-op here.
        Command.CANCEL -> state is RecordingState.Recording || state is RecordingState.Paused
        // FINALIZE closes the STOPPING step once the file is written (or
        // discarded) — the only legal way out of STOPPING.
        Command.FINALIZE -> state is RecordingState.Stopping
        Command.FATAL_ERROR -> state is RecordingState.Recording || state is RecordingState.Paused
    }

    /**
     * Applies [command] to [state]; returns the next state, or null when the
     * command is illegal (callers must treat null as "no-op", never crash).
     */
    fun transition(state: RecordingState, command: Command, elapsedMs: Long = 0L): RecordingState? {
        if (!isLegal(state, command)) return null
        return when (command) {
            Command.START -> RecordingState.Preparing
            Command.PREPARE_OK -> RecordingState.Recording(elapsedMs)
            Command.PREPARE_FAIL -> RecordingState.Idle
            Command.PAUSE -> RecordingState.Paused(elapsedMs)
            Command.RESUME -> RecordingState.Recording(elapsedMs)
            Command.STOP -> RecordingState.Stopping(elapsedMs)
            Command.CANCEL -> RecordingState.Stopping(elapsedMs)
            Command.FINALIZE -> RecordingState.Idle
            Command.FATAL_ERROR -> RecordingState.Idle
        }
    }

    /** True when the session is visibly active (recording or paused). */
    fun isActive(state: RecordingState): Boolean =
        state is RecordingState.Recording || state is RecordingState.Paused

    /** True while a start/stop cycle is in flight and controls must be locked. */
    fun isBusy(state: RecordingState): Boolean =
        state is RecordingState.Preparing || state is RecordingState.Stopping
}
