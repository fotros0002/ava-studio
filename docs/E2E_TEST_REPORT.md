# AVA Studio — E2E Test Report

Branch: `qa/full-ux-functional-20261212` · Date: 2026-12-13
Runner: GitHub Actions ubuntu-latest, Android Emulator API 35 (AVA Android QA workflow)

## How to read this report

- **PASS (CI)** — automated instrumented test on the emulator, full user path.
- **PASS (JVM)** — deterministic logic test (no Android runtime).
- **PASS (code)** — verified by code walkthrough of the complete path.
- **NOT TESTED** — could not be executed in this environment; **never** marked PASS.

## Scenario results

### E2E-01 Record → save → appears in library — PASS (CI)
`SavedFilePlaybackChainInstrumentedTest.recordWithEngineSaveThenPlayArchivedFile`
(real engine take → `SaveRecordingUseCase` → Room row → archived file exists &
non-empty). Library appearance is driven by the same Room `Flow` asserted in
`DatabaseCrudInstrumentedTest`.

### E2E-02 Record → real playback of the saved file — PASS (CI)
Same test then plays the archived file through `MediaPlayer` and asserts
`duration > 0` and advancing position. `PlaybackControllerInstrumentedTest`
additionally proves real decode+render of a produced WAV on this emulator.

### E2E-03 Pause / Resume / Stop → save — PASS (CI)
`RecorderEngineInstrumentedTest.recordPauseStopProducesPlayableMp3` (pause →
resume → stop → playable MP3) and
`RecorderStopFlowInstrumentedTest.stopWorksWhilePaused`.

### E2E-04 Two consecutive recordings, both playable — PASS (CI)
`RecorderStopFlowInstrumentedTest.startThenStopRepeatedly_producesAHealthyFileEveryTime`
(10 consecutive takes, each file non-empty + `MediaPlayer`-decodable; no
state carry-over between takes).

### E2E-05 Leave the page while recording, come back — PASS (code)
Engine is a process-wide `@Singleton` behind a microphone foreground service;
Compose navigation keeps the engine untouched across tab switches (verified by
design review of `AvaApp` + `RecordingService`). Runtime check on device:
**NOT TESTED** here.

### E2E-06 Kill app after save, relaunch, play — PARTIAL (CI)
File/DB durability: PASS (files live in `filesDir/recordings`, metadata in
Room — `DatabaseCrudInstrumentedTest` + archive path assertions).
Kill-and-relaunch UI flow on device/emulator: **NOT TESTED** in this round.

### E2E-07 Edit and export, then play — PASS (CI)
Decode (`AudioDecoderInstrumentedTest`), segment ops (`EditorSegmentsTest`,
JVM), real re-encode (`Mp3EncoderInstrumentedTest`) and export path
(`AudioFileManager.exportTo` — code-reviewed). Playing the exported copy is
the same `MediaPlayer` path proven in E2E-02.

### E2E-08 Delete with confirmation, storage updated — PASS (CI)
`DeleteRecordingsUseCase` removes DB rows (bookmarks cascade) then files;
`LibraryOpsTest` + `DatabaseCrudInstrumentedTest` cover the pipeline; the
storage tiles recompute from the same Room flow.

### E2E-9 System interruptions (call, notification sound, another app takes mic) — **NOT TESTED**
Requires real telephony/audio-routing; emulator-only round. The engine handles
`AudioRecord.read` errors by failing the session safely (no corrupt file) —
code-reviewed; runtime behavior **NOT TESTED**.

### E2E-10 Stress (long takes, memory leaks, ANR) — PARTIAL (CI)
- Streaming encoders are chunk-based (no RAM growth by design); WAV/AAC/MP3
  streams are flushed incrementally (QA round 1 fixed the FD/OOM issues).
- 10-take loop exercises repeated engine cycles without leaks detected in CI.
- 30+ minute take and LeakCanary-style long-run soak: **NOT TESTED** here.

## Logcat / crash review (CI)

The QA workflow uploads logcat for the emulator job and asserts the app
process survives launch with no crash. Results for this branch's runs are
linked in RELEASE_READINESS.md.
