# RELEASE_READINESS — AVA Studio

Verdict date: 2026-12-13 · HEAD: `4994f05` (branch `qa/full-ux-functional-20261212`, PR #3 → `main`)

## Verdict: **CONDITIONALLY READY — DO NOT RELEASE WITHOUT THE TWO BLOCKED CHECKS**

The three functional defects that real-device QA exposed (BUG-001 data-loss on pause→resume, BUG-002 accessibility-invisible primary control, BUG-003 20 s ANR when opening the player) are fixed and regression-proven on the emulator. The unit-test, lint, instrumented-test gates (41/41) and the full black-box device-QA suite pass on the fixed HEAD. What remains before a public release:

### Must-do before release
1. **SET-02 manual check (BLOCKED):** verify the «ضبط استریو» switch on a real device (RTL row, switch at the leading edge) and confirm the value persists across restart. The DataStore write path is unit-tested; only the automated tap target failed.
2. **SEARCH-01 manual check (BLOCKED, tooling):** run one Persian search query by hand (`adb` cannot type Persian).
3. **Real-microphone pass (NOT TESTED):** every emulator run used the null/silent virtual mic (and the API 35 emulator's mic HAL is unstable — 49 k `pcm_readi` events). One manual session on physical hardware (record → pause → resume → stop → save → playback, ideally with Bluetooth headset) is required; BUG-001's fix is emulator-proven but real-mic behaviour should be confirmed.
4. Merge the PR, keep `main` protected, and let the hardened CI run once on the merge commit.

### Green gates (evidence-backed)
- `testDebugUnitTest` + `lintDebug` + `assembleDebug/Release` + `bundleRelease` + native-ABI check: green on every fixed commit (jobs "Build, lint and unit tests").
- `connectedDebugAndroidTest`: **41/41** on the emulator (incl. the previously failing `recordPauseStopProducesPlayableMp3`).
- Interactive device QA (final full run): install/launch/UI-ready/nav, permission deny+grant via real system dialogs, record lifecycle (start/pause/resume/bookmark/stop/save), file existence via `run-as` (0→1), FGS foreground + notification, background survival, cancel-with-confirm, library listing, search UI, player open, real playback (frames advance + media_session state), next-file navigation, delete-with-confirm, settings screen + clean relaunch, landscape, and a full-session crash/ANR scan — all PASS.
- No FATAL/ANR for the app process in the complete ~25-minute interactive sessions after BUG-003's fix.

### Known limitations / follow-ups (non-blocking)
- UX-01: secondary recording controls below the fold (design decision — the orb remains the primary control).
- The record panel animates continuously; on software-rendered CI GPUs it runs ~12 fps (real-GPU budget fine).
- CI transient: Hilt plugin resolution failed twice on the emulator job while the build job was green — one retry added.

### Hard rules honored
- Only the QA branch was touched: no merge, no release/tag, no version bump, no store deployment.
- No test was deleted, skipped or weakened — the failing instrumented test was fixed by fixing the engine (BUG-001), and it now passes.
- Every PASS in this document is backed by CI artifacts (qa_results.md, screenshots, logcat, engine logs, dumpsys captures) under `ava-deviceqa-evidence-${sha}` and `ava-emulator-evidence-${sha}`.
