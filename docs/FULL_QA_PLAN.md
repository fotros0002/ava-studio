# AVA Studio — Full QA plan

Baseline under test: `main` at the commit from which this branch was created (2026-12-12).
Application version: 1.0.0.

## Scope

1. Reproducible Android build: debug APK, minified release APK, and release AAB.
2. Static validation: Gradle wrapper validation, Kotlin/Java compilation, Android lint, and unit-test task.
3. Native validation: ensure the debug APK contains `libava_mp3.so` for arm64-v8a, armeabi-v7a, and x86_64.
4. Emulator smoke test: boot API 35 x86_64 emulator, install APK, launch package, verify process remains alive, and retain Logcat evidence.
5. Follow-up functional testing: microphone permission flows, recording lifecycle, foreground recording, MP3 metadata/playback, Room persistence, editor output, and media-session controls.

## Automation added

Workflow: `.github/workflows/android-qa.yml`

Triggers: pushes to `main` and `qa/**`, pull requests targeting `main`, and manual dispatch.

Artifacts: APK/AAB outputs, lint reports, unit-test reports, Android instrumentation reports when present, and emulator Logcat. Artifacts are retained for 14 days.

## Important limits

- This workflow has been committed but has **not yet been observed running**. Until GitHub Actions reports a completed run, build and emulator results are NOT RUN / NOT VERIFIED.
- The current repository's `docs/TESTING.md` says a unit-test framework is deferred to a later version. A successful Gradle test task with zero discovered tests is not evidence of functional unit coverage.
- The smoke test confirms install, launch, and process survival only. It does not prove that microphone capture, background recording, Bluetooth routing, or audio editing work correctly.
- Emulator microphone input is not a substitute for physical-device microphone, OEM power-management, Bluetooth, or long-duration tests.
- Release outputs are unsigned unless a separately approved signing configuration is provided. No signing secret is added by this QA change.
- No production release, tag, or merge to `main` is performed by this branch.

## Required next test implementation

Add instrumented Compose/UI tests and deterministic audio-engine tests. Prefer injectable audio input/output abstractions so lifecycle, pause/resume/cancel, error recovery, and file finalization can be tested without relying on a physical microphone. Add fixtures to verify MP3 duration, sample rate, channels, and decodability after encode/edit operations.

## Result classification

- PASS: command or scenario executed and evidence retained.
- FAIL: executed and a defect reproduced.
- BLOCKED: execution prevented by environment, dependency, permission, or infrastructure.
- NOT RUN: not attempted.
- NOT VERIFIED: claimed in existing documentation but no independently inspectable execution evidence is available.
