# AVA Studio — Bug Register (UX/Functional round 2026-12-13)

Branch: `qa/full-ux-functional-20261212` · Base: `qa/full-qa-20261212` @ `193ef00`
Severity: **P0** data loss / crash · **P1** main feature broken · **P2** important UX/functional · **P3** cosmetic

## BUG-UX-01 — Record button cannot stop the recording (user crisis) — **P1 — FIXED**

| Field | Value |
| --- | --- |
| Page/feature | Recorder (Dashboard panel + Record tab) |
| Description | Tapping the "record" button again did not stop the recording. The orb and the 76 dp primary button cycled start→pause→resume; stop existed only on a small side button. Users experienced "I press record and can never stop it". |
| Repro | 1) Open Record tab. 2) Tap the big orb/button → recording starts. 3) Tap the same button again → it only pauses/resumes, never stops. 4) Stop is reachable only via the small red side button the user does not associate with the primary control. |
| Expected | The primary record control stops the recording when tapped again (zero ambiguity). |
| Actual | Primary control toggled pause/resume; stop was hidden on a secondary control. |
| Root cause | Control semantics of `RecorderPanel` — the engine's `stop()` itself worked; the UI never invoked it from the primary control. |
| Files | `feature/dashboard/RecorderPanel.kt`, `core/designsystem/Components.kt` (new `RecorderControls`), `domain/model/Models.kt`, `domain/model/RecordStateMachine.kt` (new), `audio/recording/RecorderEngine.kt` |
| Fix | Primary button + orb = start ↔ stop&save; dedicated pause/resume secondary; PREPARING/STOPPING states added to the machine; controls lock while busy; explicit Persian hint texts; state machine guards make double-tap a no-op. |
| Regression tests | `RecordStateMachineTest` (15 JVM), `RecorderControlsTest` (9 Compose click tests incl. `recording_tappingTheSameButtonStops`), `RecorderStopFlowInstrumentedTest` (5 real-engine tests incl. 10-take loop, double-stop) |
| Re-test | **GREEN** — CI run 49013864403 @ acec160: RecorderControlsTest 9/9, RecorderStopFlowInstrumentedTest 5/5 on emulator API 35 |

## BUG-PLAY-02 — Playback does nothing / silent (user crisis) — **P1 — FIXED**

| Field | Value |
| --- | --- |
| Page/feature | Player |
| Description | After saving a recording, opening the player often showed no media; pressing play did nothing (no sound, no crash). |
| Repro | 1) Record + save a file. 2) Open Player (or Library → play). 3) Room's list emitted while `MediaController` was still connecting. 4) The old collector skipped the sync (`controller ?: return`) and never retried → zero media items → play button inert. |
| Expected | Playlist is always loaded when the controller connects, regardless of emission order; play outputs real audio. |
| Actual | Silent empty player whenever the list won the race (the common case). |
| Root cause | One-shot collector without a post-connect sync step in `PlayerViewModel.init`. |
| Files | `feature/player/PlayerViewModel.kt`, `feature/player/PlaylistSync.kt` (new pure planner) |
| Fix | `syncPlaylistIfNeeded()` runs after controller connection AND on every archive emission; decision table (`NONE/CLEAR/SET_ITEMS` with keep-current semantics) extracted into pure, unit-tested `PlaylistSync`. |
| Regression tests | `PlaylistSyncTest` (9 JVM tests, incl. `controllerConnectsAfterList_wasTheSilentPlaybackBug`), `SavedFilePlaybackChainInstrumentedTest` (encode→archive→real playback of MP3/WAV/M4A + engine-record→save→play) |
| Re-test | **GREEN** — CI run 49013864403 @ acec160: SavedFilePlaybackChainInstrumentedTest 4/4 (MP3/WAV/M4A real playback) |

## BUG-ENG-03 — No reentrancy guard on stop/cancel (double-tap finalize race) — **P1 — FIXED**

| Field | Value |
| --- | --- |
| Page/feature | RecorderEngine |
| Description | `stop()` flipped the state to IDLE only after finalizing; two rapid taps launched two concurrent finalize passes over the same temp file/encoder. |
| Repro | Rapid double-tap on stop during an active recording. |
| Expected | Exactly one finalize; the second call is a safe no-op. |
| Actual | Two concurrent `stop()` bodies raced (encoder close + file rename). |
| Root cause | No intermediate STOPPING state / no entry guard. |
| Files | `audio/recording/RecorderEngine.kt`, `domain/model/RecordStateMachine.kt` |
| Fix | `stop()`/`cancel()` enter STOPPING synchronously; illegal commands are rejected via the pure transition table; `recordLoop` no longer overwrites non-RECORDING states. |
| Regression tests | `RecordStateMachineTest.doubleStopIsANoOp_secondCallReturnsNull`, `startWhileStoppingIsRejected`, `pauseWhileStoppingIsRejected`; `RecorderStopFlowInstrumentedTest.doubleStop_secondCallReturnsNull_engineEndsIdle` |
| Re-test | **GREEN** — CI run 49013864403 @ acec160 (unit 88/88, instrumented 41/41) |

## BUG-ENG-04 — `start()` on the main thread, no preparing feedback — **P2 — FIXED**

| Field | Value |
| --- | --- |
| Description | `engine.start()` (AudioRecord build, MediaCodec configure/start for M4A) ran on the UI thread with zero feedback; slow devices janked/ANR'd and the button felt dead. The `Preparing` state existed but was never used. |
| Files | `feature/dashboard/DashboardViewModel.kt`, `audio/recording/RecorderEngine.kt` |
| Fix | Start moved to the Default dispatcher; engine enters PREPARING synchronously (double-start guard + UI spinner/notification strings). Failure paths always return the machine to IDLE and free resources. |
| Regression tests | `RecordStateMachineTest.prepareOkTransitionsToRecording/prepareFailReturnsToIdle`; CI emulator start/stop flows. |
| Re-test | **GREEN** — CI run 49013864403 @ acec160 (unit 88/88, instrumented 41/41) |

## BUG-SVC-05 — FGS notification unaware of PREPARING/STOPPING — **P2 — FIXED**

| Field | Value |
| --- | --- |
| Description | Notification `when(state)` had no branches for the new machine states; PREPARING/STOPPING fell to the generic app-name title with no context. |
| Files | `audio/recording/RecordingService.kt`, `res/values/strings.xml` |
| Fix | Explicit `در حال آماده‌سازی ضبط…` / `در حال پایان ضبط…` notification titles; no actions during busy states. |
| Regression tests | Covered by compile-time exhaustiveness + CI emulator smoke. |
| Re-test | **GREEN** — CI run 49013864403 @ acec160 (unit 88/88, instrumented 41/41) |

## Bugs carried over from the previous round

All 22 register entries of `docs/QA_FINAL_REPORT.md` (branch
`qa/full-qa-20261212`) remain fixed on this branch (it is the direct parent).

## Open items (not bugs)

- Empty-list edge: when every recording is deleted during playback the player
  now clears instead of resurrecting stale items (behavior change, tested).
- `SavePreviewDialog` intentionally has no plain dismiss: the user must choose
  Save / Discard / Re-record — prevents silent data loss (documented decision).
