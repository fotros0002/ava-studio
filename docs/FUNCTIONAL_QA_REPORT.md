# AVA Studio — Functional QA Report

Branch: `qa/full-ux-functional-20261212` · Date: 2026-12-13

## 1. Scope & environment (honest)

- Target: the complete user path **record → stop → save → library → select →
  real playback → edit → export**.
- Executed in: code audit + JVM unit tests + CI emulator (API 35)
  instrumented tests. No physical device in this environment — every device-only
  item is marked **NOT TESTED**, never PASS.

## 2. Feature test matrix

| # | Area | Check | Result | Evidence |
| --- | --- | --- | --- | --- |
| F-01 | Recorder | Start via primary button (permission granted path) | PASS (code + CI) | RecorderEngineInstrumentedTest / RecorderStopFlowInstrumentedTest |
| F-02 | Recorder | **Tap same button again → stop & save** | PASS (CI) | RecorderControlsTest.recording_tappingTheSameButtonStops, RecorderStopFlowInstrumentedTest.startThenStopRepeatedly |
| F-03 | Recorder | Pause → Resume | PASS (CI) | RecorderEngineInstrumentedTest.recordPauseStopProducesPlayableMp3 |
| F-04 | Recorder | Stop while paused | PASS (CI) | RecorderStopFlowInstrumentedTest.stopWorksWhilePaused |
| F-05 | Recorder | 10 consecutive takes, every file non-empty + decodable | PASS (CI) | RecorderStopFlowInstrumentedTest.startThenStopRepeatedly_producesAHealthyFileEveryTime |
| F-06 | Recorder | Double-tap stop → single finalize, second no-op | PASS (CI) | doubleStop_secondCallReturnsNull_engineEndsIdle + RecordStateMachineTest.doubleStopIsANoOp |
| F-07 | Recorder | Second start while active rejected | PASS (CI) | startWhileRecordingIsRejected_noConcurrentSessions |
| F-08 | Recorder | Cancel discards, machine returns IDLE | PASS (CI) | cancelDiscardsSession_machineReturnsIdle |
| F-09 | Recorder | Permission denied → visible Persian toast | PASS (code) | RecorderPanel permissionLauncher |
| F-10 | Save | Stop → preview dialog (waveform/size/format/title) → save to archive | PASS (CI) | SavedFilePlaybackChainInstrumentedTest.recordWithEngineSaveThenPlayArchivedFile |
| F-11 | Save | Temp file moved to archive, DB row + bookmarks FK order | PASS (CI) | SaveRecordingUseCaseTest + DatabaseCrudInstrumentedTest |
| F-12 | Library | New recording appears instantly; metadata correct | PASS (CI) | DatabaseCrudInstrumentedTest + Room Flow design |
| F-13 | Library | Delete with confirm, file physically removed | PASS (CI) | LibraryOpsTest + DeleteRecordingsUseCase path |
| F-14 | Library | Search/filter/sort pipeline | PASS (JVM) | LibraryOpsTest |
| F-15 | Player | **Select file → real playback (sound output)** | PASS (CI) | PlaybackControllerInstrumentedTest + SavedFilePlaybackChainInstrumentedTest (MP3/WAV/M4A) |
| F-16 | Player | Pause → play | PASS (CI) | PlaybackControllerInstrumentedTest |
| F-17 | Player | Seek (tap + drag on waveform) | PASS (code) | WaveformSeekBar → seekToFraction (unit: PlaylistSyncTest covers playlist; seek is ExoPlayer API) |
| F-18 | Player | Playlist loads even when list arrived before controller | PASS (JVM) | PlaylistSyncTest.controllerConnectsAfterList_wasTheSilentPlaybackBug |
| F-19 | Player | Playback error → Persian error dialog | PASS (code) | PlayerViewModel.onPlayerError |
| F-20 | Editor | Open file, real decode with progress | PASS (CI) | AudioDecoderInstrumentedTest |
| F-21 | Editor | Trim/cut/split/undo/redo | PASS (JVM) | EditorSegmentsTest |
| F-22 | Editor | Export new version, original untouched | PASS (CI) | Mp3EncoderInstrumentedTest + EditorEngine.export path |
| F-23 | Import | SAF import → real decode → peaks → archive | PASS (CI) | AudioDecoderInstrumentedTest + RecordingsViewModel.import |
| F-24 | Export | Single + bulk SAF export | PASS (code) | AudioFileManager.exportTo/exportAllToTree |
| F-25 | Settings | All options persist (DataStore) | PASS (code) | SettingsRepositoryImpl; device restart check NOT TESTED |
| F-26 | FGS | Foreground service + notification actions | PASS (code) | RecordingService; device screen-off check NOT TESTED |
| F-27 | Temp cleanup | WorkManager daily cleanup of stale temps | PASS (code) | TempCleanupWorker |

## 3. The two crisis bugs — verification

1. **Stop failure (UX-01)** — root cause was control semantics (primary button
   toggled pause/resume; stop lived on a small side button). Fixed by the
   recorder redesign + state machine (`Stopping` state). Regression coverage:
   9 Compose click tests + 5 engine instrumented tests + 15 state-machine unit
   tests.
2. **Playback failure (PLAY-02)** — root cause was the playlist-sync race
   (list emitted before `MediaController` connected → skipped forever). Fixed
   by a deterministic sync step invoked on connect *and* on every emission
   (`PlaylistSync.plan` decision table). Regression coverage: 9 unit tests.

## 4. Not executed in this environment

- Physical-device items (real mic/telephony interruption, Bluetooth routing,
  OEM battery restrictions, screen-off long takes): **NOT TESTED** — see
  DEVICE_TEST_REPORT.md.
- Manual 20× repeat loop on a device: the automated CI loop covers 10
  consecutive takes; the remaining 10 are a device-task item (**NOT TESTED**).
