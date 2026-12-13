# BUG_REGISTER — AVA Studio Device-Based QA

Branch: `qa/full-ux-functional-20261212` · PR #3 · Base: `main`
Scope: bugs found by real-device (GitHub Actions KVM emulator, API 35 x86_64 google_apis, Pixel 2 profile) black-box QA plus the scripted instrumented-test gate.
Status vocabulary: `FIXED (commit)` · `OPEN` · `BLOCKED (tooling)` · `DOCUMENTED (by design)`.

| ID | Severity | Component | Title | Status |
|---|---|---|---|---|
| BUG-001 | Critical | RecorderEngine | pause → resume recordings silently lose all post-resume audio | FIXED (0cdc899) |
| BUG-002 | High (a11y) | RecordingOrb | primary record control invisible to accessibility (no contentDescription / Role) | FIXED (60744c4) |
| BUG-003 | High | PlayerViewModel / PlaybackService | MediaController `future.get()` on the main thread deadlocks and produces a 20 s ANR of PlaybackService | FIXED (09a1382, 72ad34f) |
| QA-DEF-001 | Low | qa driver | `mark()` called without status argument crashed the driver (`set -u` unbound `$3`) | FIXED (cebcbf7) |
| QA-DEF-002 | Low | qa driver | helper stdout (`NOMATCH …`) evaluated as bash arithmetic → `unbound variable` crash | FIXED (d27a3b1) |
| QA-DEF-003 | Low | qa driver | `run-as find \( … \)` unescaped on the device shell → file counts always 0 (FILE-01 false FAIL) | FIXED (aee3297) |
| QA-DEF-004 | Low | qa helper | `wait` used `pattern` before assignment → every `waitui` crashed (false FAIL storm) | FIXED (ce69431) |
| UX-01 | Medium | Record tab | secondary controls (pause/resume/bookmark/stop) render below the fold; require one scroll | DOCUMENTED (design keeps the orb as primary) |
| UX-02 | Low | environment | emulator mic HAL unstable (`pcm_readi was late` × 49 188, `pcmRead failure` × 7 477 in one session) | DOCUMENTED (engine survived; no data loss after BUG-001) |
| QA-TOL-01 | Tooling | qa driver | Persian text cannot be typed via `adb input text` → full search query not exercised | BLOCKED (SEARCH-01; search logic covered by JVM unit tests + ASCII filtering SEARCH-02/03) |
| QA-TOL-02 | Tooling | qa driver | RTL switch target for «ضبط استریو» not hit by coordinate taps → preference digest unchanged | OPEN (SET-02 reported BLOCKED; manual verification recommended) |
| BUG-004 | High | RecorderEngine | recorder never claimed audio focus — an incoming phone call / alarm did NOT pause an ongoing recording (the take kept "recording" while the system routed the mic elsewhere) | FIXED (6d32193-lineage; verified on device: CALL-01, NOAUTO-01, RES-01) |
| UX-03 | Medium | DashboardViewModel | saving a take closed the dialog with zero feedback — the user could never tell the take landed in the archive | FIXED (Toast «… در آرشیو ذخیره شد» after the use case completes; verified: SAVE-MSG-01 + toast_during.png) |
| QA-DEF-006 | Low | qa drivers | single blind scroll cannot reveal the below-fold controls row (swipes over the live spectrum get consumed) → CANCEL-01/E2E-04 flakes (runs 49086027508, 49086027508-lineage, 49102455251) | FIXED (find_scroll_tap + stale-session recovery in both drivers) |
| QA-DEF-007 | Low | qa driver | SET-02 stereo row located with scroll_top (which can never reach the Recording panel below the General panel) → SET-02 BLOCKED, SET-04 cascade | FIXED (scroll-walk; SET-02+SET-04 PASS in runs 49106196946/49111821115) |
| QA-DEF-008 | Low | qa driver | archive files are UUID-named — `sort | tail -1` silently validated the wrong file for SET-04/FMT-MP3 | FIXED (pull_new_file diffs the before/after listing) |
| QA-DEF-009 | Low | qa driver | async archive copy: `find` lists the file while bytes are still written → 0-byte pull (run 49111821115 FMT-MP3-01) | FIXED (retry until non-empty) |

## BUG-001 — pause → resume truncation (Critical)

**Found by:** CI run 49056099691, `RecorderEngineInstrumentedTest.recordPauseStopProducesPlayableMp3` on emulator-5554 (API 35):
`java.lang.AssertionError: duration=1152` (assert 1200..4000).

**Root cause:** `1152 ms = 27 × 2048 frames / 48 kHz` — exactly the pre-pause segment. `recordLoop()` treated any `read() <= 0` as fatal and broke the capture loop. `pause()` calls `audioRecord.stop()` while the worker can still be blocked inside `read()`; that in-flight call then returns 0, silently killing the thread. After `resume()` no frames were ever read again: the post-resume segment never reached the encoder. Real user data loss on every pause → resume → stop recording.

**Fix:** treat zero/short reads at a pause/stop boundary as recoverable (`continue`), recover `ERROR_DEAD_OBJECT` by restarting capture, and only fail after ~5 s of persistent dead input while live (`MAX_DEAD_READS = 250 × 20 ms`). No test was weakened — the existing instrumented test is the regression gate.

**Regression evidence:** 41/41 instrumented tests green in runs 49065826936, 49061231103, 49070286854, 49072755312; engine logs (`AvaRecorder`) show repeated full record → pause → resume → stop cycles producing real MP3s (e.g. `resume() ok … restart=true` → `stop() ok: durationMs=128346 bytes=3081024`).

## BUG-002 — recording orb invisible to accessibility (High)

**Found by:** CI run 49061231094 — every `contentDescription` tap on the record screen was `NOMATCH`; screenshots showed the app never left READY; no AudioRecord activity in logcat.

**Root cause:** the primary start/stop control on the dashboard and record tab is `RecordingOrb` — a `Canvas` with `pointerInput { detectTapGestures }`. It exposed no `contentDescription`, no `Role.Button`; screen readers and UI automation could neither identify nor target it.

**Fix:** `.semantics { role = Role.Button; contentDescription = … }` with the same label convention as `RecorderControls` (`شروع ضبط` / `توقف ضبط و ذخیره` / `پایان ضبط و ذخیره`).

**Regression evidence:** PERM-01/02 (real system permission dialogs), REC-01…06 all PASS in runs 49070286814, 49072755317 and the final run.

## BUG-003 — PlaybackService ANR via main-thread future.get() (High)

**Found by:** CI run 49061231094 E2E-02; logcat:
`ANR in com.ava.studio … Reason: executing service com.ava.studio/.audio.playback.PlaybackService, waited 20001ms`.

**Root cause:** `PlayerViewModel.init` resolved the `MediaController` future with `future.get()` on `Dispatchers.Main`. The controller handshake (and PlaybackService's own callbacks) need that same main thread → deadlock → the system kills the session after 20 s. Opening the player froze the app; E2E-03/04/05 failed as a cascade.

**Fix:** resolve the future off-main (`addListener` with a direct executor), then wire the controller on Main via `viewModelScope`. First push used `Executors.newDirectExecutorService()` (unavailable on Android, compile error in run 49064931533) — replaced with a plain `Executor` SAM.

**Regression evidence:** CRASH-01 `no FATAL EXCEPTION / ANR for the whole session` in runs 49065826935 (25 min), 49070286814, 49072755317 and the final run; PLAY-01 PASS (playback frames advance; also `media_session` state cross-check).

## BUG-004 — recorder ignores audio focus: calls never pause a take (High)

**Found by:** design review of the final release matrix (requirement: «بررسی تماس تلفنی و وقفه‌های سیستمی») against `RecorderEngine` — no `AudioManager`/`AudioFocusRequest` usage anywhere in the recording path; confirmed on the emulator where a simulated incoming call (`adb emu gsm call`) left the take in «در حال ضبط».

**Root cause:** `start()` never requested audio focus and no focus listener existed. On real devices an incoming call routes the mic away from the app; the take kept growing while effectively capturing nothing usable, and the user was never informed.

**Fix (commit lineage 9fb1f4a):** `RecorderEngine.start()` now requests `AUDIOFOCUS_GAIN` (USAGE_MEDIA / CONTENT_TYPE_SPEECH, `setWillPauseWhenDucked(true)`); any focus loss (`LOSS`, `LOSS_TRANSIENT`, `LOSS_TRANSIENT_CAN_DUCK`) pauses the session. Deliberate design: no auto-resume after the loss is gone — the user resumes. `releaseResources()` abandons focus (verified: focus stack empty after stop — RES-01).

**Regression evidence:** instrumented 41/41 green (runs 49098030237, 49106196926, 49116906339-lineage); on-device CALL-01 PASS (logcat `audio focus loss` + status pill «ضبط متوقف شده», `20_call_paused_recording.png`), NOAUTO-01 PASS, CALL-02 PASS (playback pauses via ExoPlayer focus), CALL-RES-01 PASS.

## UX-03 — save flow had no success feedback (Medium)

**Found by:** final matrix requirement «بررسی پیام ذخیره موفق» — after tapping «ذخیره در آرشیو» the dialog simply closed; nothing told the user the file was archived.

**Fix:** `DashboardViewModel.saveRecording` shows a `LENGTH_LONG` Toast (««$title» در آرشیو ذخیره شد») **after** `saveRecordingUseCase` completes, so the message is always truthful.

**Verification evidence:** SAVE-MSG-01 PASS via toast-strip pixel-diff + screenshots `toast_during.png` / `toast_after.png` (run 49111821115, 49116906339).
