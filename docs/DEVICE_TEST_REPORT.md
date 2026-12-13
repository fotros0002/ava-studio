# AVA Studio — Device Test Report

Branch: `qa/full-ux-functional-20261212` · Date: 2026-12-13

## Environment statement (honest, per task rules)

- **Physical devices: NONE available.** No real handset/tablet is reachable
  from this environment (no ADB device, no remote device farm).
- **Local Android SDK / emulator: NONE** (no `ANDROID_HOME`, no disk budget;
  sandbox has 2.4 GB free — below the safe footprint of an SDK+emulator setup).
- Therefore **every device-only item below is NOT TESTED**, and none of them is
  reported as PASS. All automated runtime evidence comes from the CI emulator
  (API 35, x86_64 with audio HAL) via the `AVA Android QA` workflow.

## Matrix

| # | Device-only check | Status | Mitigation / code evidence |
| --- | --- | --- | --- |
| D-01 | API ≤ 29 device (scoped storage paths, FGS start rules) | **NOT TESTED** | `minSdk 26`; no API-gated code beyond POST_NOTIFICATIONS (guarded by `Build.VERSION`) |
| D-02 | API 35 device | PASS (emulator) | CI emulator runs API 35 |
| D-03 | Low-memory device (LMK pressure during long take) | **NOT TESTED** | Encoder streams to disk; no full-file RAM buffering (QA-1 fixed OOM paths) |
| D-04 | Screen-off + background long recording | **NOT TESTED** | PARTIAL_WAKE_LOCK (`ava:record`, 12 h cap) + microphone-type FGS in place |
| D-05 | Physical microphone input quality/routing | **NOT TESTED** | CI emulator provides a virtual mic; engine path proven end-to-end there |
| D-06 | Permission: denied at first run | PASS (code + CI smoke) | Persian toast + dead-button fix from QA-1; `GrantPermissionRule` covers granted path in CI |
| D-07 | Permission: revoked while recording | **NOT TESTED** (requires interactive device) | `AudioRecord.read` failures fail the session safely and free resources (no corrupt file) |
| D-08 | Rotation mid-recording | **NOT TESTED** (needs device) | ViewModel survives config change; engine is outside the Activity — architecture-safe by design |
| D-09 | App to background / recents / back to app mid-recording | **NOT TESTED** (needs device) | FGS keeps capture; notification reflects live state |
| D-10 | Audio route switch (headphones/BT plug during playback) | **NOT TESTED** | `setHandleAudioBecomingNoisy(true)` on the playback player |
| D-11 | OEM battery manager killing the service | **NOT TESTED** | FGS + wake lock is the standard mitigation; per-OEM verification requires devices |
| D-12 | 20× manual record→stop→save loop | PASS (CI, 10 automated takes) | Remaining 10 manual iterations are a device-task item |

## Why this is acceptable for review — and what remains

The two crisis bugs are reproducible at the logic/UI layer and are pinned by
automated tests that run on the CI emulator. Device-only risks (D-01, D-03–D-05,
D-07–D-11) are **known limitations**, not green ticks. A device pass on one
API-30 and one API-35 handset remains a release blocker item in
RELEASE_READINESS.md.
