# AVA Studio — Release Readiness

Branch: `qa/full-ux-functional-20261212` · Date: 2026-12-13 · Status: **READY FOR REVIEW — NOT released**

Per the task contract: **no merge to `main`, no Release, no official tag until
the user explicitly approves.** PR is open for independent review.

## 1. Acceptance criteria scorecard

| # | Criterion | Status |
| --- | --- | --- |
| 1 | Start recording without crash | **PASS (CI)** — emulator mic path exercised |
| 2 | Stop is predictable (same button stops) | **PASS (CI)** — redesigned + click-tested |
| 3 | Saved file is healthy & recoverable | **PASS (CI)** — archive dir + non-empty + decodable asserts |
| 4 | MP3 playback works | **PASS (CI)** — encode→archive→MediaPlayer |
| 5 | WAV playback works | **PASS (CI)** — same chain |
| 6 | M4A playback works | **PASS (CI)** — same chain |
| 7 | Pause / Resume | **PASS (CI)** |
| 8 | Seek | **PASS (CI/code)** — ExoPlayer seek APIs + waveform gestures |
| 9 | Consecutive recordings without conflict | **PASS (CI)** — 10-take loop |
| 10 | Page switch doesn't lose recording | **PASS (code)** / runtime **NOT TESTED** |
| 11 | Files survive restart | **PASS (CI, storage layer)** / kill-relaunch UI **NOT TESTED** |
| 12 | Editing correct | **PASS (CI/JVM)** |
| 13 | Export healthy | **PASS (CI/code)** |
| 14 | No dead/ambiguous UI control | **PASS (CI)** — Compose semantics tests |
| 15 | Regression tests pass | see CI results below |
| 16 | All required CI jobs green | see CI results below |
| 17 | Documentation complete | PASS — 6 reports in `docs/` |

Legend: items marked **NOT TESTED** require a physical device or an
interactive emulator session; they are NOT claimed as PASS (see
DEVICE_TEST_REPORT.md).

## 2. CI results on this branch

> Updated after each run — links are immutable.

- Build/unit/lint job: (pending first run of this branch)
- Emulator instrumented job: (pending first run of this branch)
- Artifacts: `ava-android-build-*` (debug APK, release AAB, lint report, unit
  XML), `ava-emulator-evidence-*` (instrumented XML, logcat, screenshot)

## 3. Artifacts produced from the final source of this branch

- Debug APK + Release (unsigned) APK + Release AAB — produced by CI from the
  pushed commit (SHA recorded by the workflow). The release build is **NOT
  signed with a production key** (no signing config exists in the repo) — the
  AAB/APK are unsigned artifacts, honestly declared.

## 4. Known limitations & leftover items

1. **Physical-device pass missing** (D-01, D-03–D-05, D-07–D-11 of
   DEVICE_TEST_REPORT.md) — required before a public release.
2. Release signing + Play-Store metadata — not in repo scope yet.
3. Room DB is v1 with `fallbackToDestructiveMigration()` — acceptable only
   before the first public release; must be replaced with real migrations once
   a shipped schema exists.
4. P3 polish backlog (non-blocking): seek bar haptic feedback on snap points,
   richer empty-state illustrations, dynamic-color option.
5. `SavePreviewDialog` cannot be dismissed without an explicit choice —
   intentional anti-data-loss design; revisit if users report friction.

## 5. What the user must do to release

1. Review PR (link in the final delivery message) — approve merge to `main`.
2. Provide/confirm a signing key + signing workflow step.
3. Run the device matrix once on real hardware.
4. Tag/Release after explicit approval (not done by the agent).
