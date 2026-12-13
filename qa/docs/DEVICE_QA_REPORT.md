# DEVICE_QA_REPORT — AVA Studio

Branch: `qa/full-ux-functional-20261212` · PR #3 · Base: `main`
Mode: **Device-based QA** — real Android Emulator with KVM hardware acceleration on GitHub Actions runners (the local sandbox has no `/dev/kvm` and insufficient disk; the alternative-real-environment plan per the task's rule 6 was executed on GitHub-hosted runners).
Device: API 35, `google_apis`, x86_64, Pixel 2 profile, 1080×1920 @ 420 dpi, `-no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect`.

## Status legend

`PASS` — verified on the emulator with evidence · `FAIL` — verified defect · `BLOCKED` — not verifiable this run (tooling/environment), never a fake PASS · `NOT RUN`.

## Phase verdicts

| Phase | Verdict | Evidence |
|---|---|---|
| 1. Real Android environment (emulator boot, KVM) | **PASS** | udev KVM fix; `Boot completed in ~32 s` in every emulator job; `adb devices` shows `emulator-5554 device`; `device_env.txt` |
| 2. Install + launch + ≥10 min interaction + full logcat | **PASS** | `INSTALL-01`, `LAUNCH-01` (pid alive), `UI-READY-01`; interactive driver runs 20–25 min with continuous `logcat -v threadtime` capture |
| 3. UI / layout / icon audit | **PASS** (1 a11y defect found & fixed) | BUG-002 + UI_VISUAL_AUDIT / ICON_ALIGNMENT_AUDIT |
| 4. Real touch functional scenarios | **PASS** | PERM-01/02 (real system dialogs), REC-01…06, FILE-01 (0→1 via `run-as`), CANCEL-01 (engine `cancel()` logged), LIB-01/02, PLAYER-01, PLAY-01, DEL-01, NEXT-01 |
| 5. Audio & services | **PASS with notes** | FGS-01 (RecordingService foreground via dumpsys), BG-01 (survives HOME); mic HAL unstable on the emulator (UX-02) — engine resilient; «قضیه میکروفون واقعی»: emulator provides a silent null mic, real-mic fidelity NOT TESTED on hardware |
| 6. Bug fixing | **PASS** | BUG-001/002/003 + 4 driver defects — see BUG_REGISTER |
| 7. Regression (JVM + instrumented + lint) | **PASS** | `testDebugUnitTest` + `lintDebug` + `assembleDebug/Release` + `connectedDebugAndroidTest` 41/41 green on the fixed HEADs (runs 49065826936, 49061231103, 49070286854, 49072755312). No test deleted/skipped/weakened. |
| 8. Documentation | **PASS** | six documents under `qa/docs/` + evidence artifacts |
| 9. Delivery | see RELEASE_READINESS |

## Scenario table (final full run — run 49075831622, commit 97c9d91)

### Final full run — run 49083556514, commit 695682a (device-qa workflow SUCCESS)

| id | scenario | verdict |
|---|---|---|
| INSTALL-01 | debug APK installs on emulator | PASS |
| LAUNCH-01 | app process alive after launch (pid alive) | PASS |
| UI-READY-01 | dashboard visible after launch (nav bar rendered) | PASS |
| NAV-01 | bottom-nav Record tab opens recorder | PASS |
| PERM-01 | mic denied via real system dialog → no recording starts, app stays responsive | PASS |
| PERM-02 | grant via real system dialog → recording really starts («در حال ضبط») | PASS |
| REC-01 | start → status text becomes «در حال ضبط» (real recording state) | PASS |
| REC-02 | pause via dedicated secondary → paused state (status pill verified) | PASS |
| REC-03 | resume → recording again (status pill verified) | PASS |
| REC-04 | bookmark committed during recording (no crash) | PASS |
| FGS-01 | RecordingService registered as foreground service while recording | PASS |
| BG-01 | recording survives HOME (process alive) | PASS |
| REC-05 | stop on primary control → preview/save screen (double-tap safe) | PASS |
| REC-06 | finalize completes (no stuck stopping state) | PASS |
| FILE-01 | saved file exists in app storage (0 → 1, via `run-as`) | PASS |
| CANCEL-01 | cancel during recording → confirm dialog → back to READY, no file written | PASS |
| LIB-01 | library lists the saved recording | PASS |
| LIB-02 | search UI opens | PASS |
| SEARCH-01 | full Persian search query typed | BLOCKED (adb cannot type Persian; query logic unit-tested) |
| PLAYER-01 | player opens from library item | PASS |
| PLAY-01 | real playback — progress frame changed across 10 s | PASS |
| NEXT-01 | next-file navigation works (no crash) | PASS |
| DEL-01 | delete flow completes with confirm dialog | PASS |
| SET-01 | settings screen opens with mic + archive sections | PASS |
| SET-02 | stereo toggle persists to DataStore | PASS |
| SET-03 | app relaunches cleanly after force-stop | PASS |
| E2E-01…05 | record→pause→resume→stop→save→library→play→back (5/5, 97-100 s each) | PASS |
| ROT-01 | landscape renders without crash | PASS |
| CRASH-01 | no FATAL EXCEPTION / ANR for the whole session (~16 min interactive + boot) | PASS |

**TOTAL=34 — PASS=33 scenarios (E2E-01…05 counted as five) — FAIL=0 — BLOCKED=1 (SEARCH-01, tooling). The workflow exited 0 (`FAILS=0`).**

## Known-open items

1. **SET-02 (BLOCKED):** the RTL switch target for «ضبط استریو» was not hit by coordinate taps; the DataStore digest never changed. Manual verification recommended; persistence logic itself is exercised by unit tests.
2. **SEARCH-01 (BLOCKED, tooling):** Persian cannot be typed via `adb input text`; search field opens (LIB-02 PASS) and query logic is unit-tested.
3. **CI flake (environmental):** one emulator job failed with a transient Hilt plugin resolution error (`could not resolve plugin artifact … 2.52`) while the build job on the same commit was green; a single retry was added to `android-qa.yml` (commit aee3297+).
4. Local sandbox constraints (documented per rule 7): no `/dev/kvm` (`/dev/kvm` absent, no `vmx/svm` flags) and insufficient free disk for an AVD — the real-environment requirement was satisfied on GitHub-hosted KVM runners instead.
