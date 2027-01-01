# CHANGELOG

## 1.4.0-alpha.2 — 2027-01-01

Production-domain build separation (final integration mission §6):

### Added
- `BuildConfig.DEFAULT_BASE_URL` per buildType — release defaults to
  `https://ava.alihoseinian.ir` (API base `…/api/v1`); debug keeps the
  emulator loopback `http://10.0.2.2:8080`. Dev IPs can no longer exist
  in a release APK (CI `production` job verifies the DEX).
- `network_security_config`: cleartext refused for every host in
  release; a debug-only overlay allows it solely for 10.0.2.2 /
  127.0.0.1 / localhost (emulator testing).
- CI `production` job: assembleRelease with an ephemeral job-local
  keystore (never committed; transparently marked as test-signing),
  DEX anti-dev-IP verification, `AVA-Studio-Production-<version>-<sha7>.apk`
  + SHA256SUMS artifact.

### Changed
- versionCode 5 → 6, versionName `1.4.0-alpha.1` → `1.4.0-alpha.2`.
- R8 keep rules for BouncyCastle Ed25519 (kotlinx-serialization and OkHttp
  rely on their own shipped consumer rules; hand-written serialization
  rules broke minifyReleaseWithR8 in CI run 53041196836 and were removed).
- Recording / playback / TinyASR / free-unlimited capture: untouched
  (verified by diff scope + green 70/70 unit suite incl. 8/8 live-HTTP
  E2E against the running license server).

## 1.4.0-alpha.1 — 2026-12-31

License-server integration milestone: AVA Studio now talks to the real
AVA License Server while staying fully functional offline for
record/archive/play. Recording remains free and unlimited; transcription
(ASR) is the only account-gated, metered feature.

### Added
- **Account layer**: OTP phone login (`/auth/otp/request|verify`),
  secure token storage (app-private DataStore, never logged),
  401 → single refresh → retry, logout/refresh rotation, device
  registration with a stable UUIDv4 (no hardware identifiers),
  single-active-device flow with the deactivate→register switch path.
- **Transcription billing loop** (`docs/integration/INTEGRATION_ARCHITECTURE.md`):
  entitlements check → `reserve` (exact duration from the local decode,
  minutes_cost from the server) → fully local TinyASR processing (zero
  network calls) → idempotent `complete`/`fail` (full refund on cancel,
  error, or blank output). Crash-safe: a pending-jobs store is persisted
  before any financial ack; WorkManager (`UsageSyncWorker`) replays
  completes/fails/offline batches with the same idempotency keys, so a
  crash or network loss can never double-charge or lose credit.
- **Offline lease**: Ed25519 detached-signature verification (BouncyCastle)
  over the server's canonical payload bytes; quota cap and expiry are
  parsed from the SIGNED payload only; offline usage is queued as events
  and synced in ≤200-event batches (`SYNC_REPLAY`-safe).
- **Account UI** (Persian/RTL): login (phone + OTP with resend countdown),
  account dashboard (profile/license/subscription/wallet/plans&products/
  offline lease/devices/transactions), editable base URL for deployments,
  full Loading/Empty/Error/Retry states.
- **Payments wiring**: create order → Cafe Bazaar verify endpoint; the
  app applies credit only from the server's answer (mock-mode test tokens
  work against the mock server; SDK hook is documented for production).
- **Server-side fix (ava-license `68c61f9`)**: reservation TTL now scales
  with the job's own duration (minutes+15) — a 90-minute transcription no
  longer hits `RESERVATION_EXPIRED` and silently refunds a successful
  conversion. Regression test added (HTTP suite 34/34).
- **Integration docs**: `docs/integration/INTEGRATION_ARCHITECTURE.md`,
  `API_CONTRACT.md` (extracted from the real backend code and verified by
  live tests), `SECURITY_CHECKLIST.md`, `ANDROID_BUILD_AND_TESTS.md`.

### Changed
- INTERNET-capable network stack added (single central `ApiClient` —
  OkHttp + kotlinx-serialization); recording/archive/playback paths are
  untouched and still work with no network.
- versionCode 5.

### Verified
- `:app:testDebugUnitTest` **70/70 green**, including a real-HTTP E2E
  suite (`AvaServerHttpE2ETest`) that drives the app's actual client code
  against the live license server across the mission's 9 scenarios.
- Backend on MariaDB 11.4 + PHP 8.4: DB 84/84, HTTP 34/34, E2E 14/14,
  official Android simulation 13/13.
- APK artifacts from the real CI build (NDK + cargo-ndk) in
  `artifacts/android/`.

## 1.3.0-alpha.1 — 2026-12-29

UX-corrective milestone (P0-A playback / P0-C preview dialog / P1 visual unification).

### Fixed
- **Playback (P0-A)**: the playlist was loaded only from the recordings flow, which
  almost always emits before the MediaController finishes connecting — on a stable
  archive Play could do nothing. The controller now re-syncs the playlist right after
  connection; connection has a 10 s timeout and rethrows cancellation.
- **Playback errors surface**: Media3 playback errors (deleted/corrupt/unsupported
  file) are mapped to clear Persian messages (`PlaybackErrorMapper`) and shown as a
  recoverable banner with retry — never a silent stop or crash.
- **Preview/Save dialog (P0-C)**: the old layout put two buttons in the confirm slot
  and two in the dismiss slot, which Material3 renders on one row — the buttons
  collided on real devices. Actions are now a full-width stacked hierarchy
  (save → transcribe → redo/delete pair), scrollable at large font scales.

### Changed
- **Visual unification (P1)**: new `FeatureEntryCard` (uniform icon tile, title,
  subtitle) and `StorageCard` (title, real usage bar, unified indicators) replace the
  irregular stat tiles; Files grid cards gained the same play/transcribe CTAs as list
  cards; sort selection uses a real Check icon instead of a text glyph.

### Tests
- New Compose UI regression test `SavePreviewDialogUiTest` (4 tests): all actions
  visible and non-overlapping at font scale 1.0 and 1.5, every action fires its real
  callback, blank title falls back to the suggested name.
- New `UiEvidenceInstrumentedTest`: real on-device screenshots of Home/Files/Record/
  More captured from the running APK and published as CI artifacts
  (`ui_*.png` + `ui_evidence_report.json`).

## 1.0.0 — 2026-12-12

First complete Native Android release of AVA Studio.

### Added
- **Audio engine**: AudioRecord PCM capture (44.1/48 kHz, mono/stereo), RMS level,
  real FFT (2048-point radix-2 + Hann, 42 log bands), live waveform peaks,
  streaming encode to MP3 (LAME via JNI), WAV, M4A/AAC.
- **Recording**: start/pause/resume/stop/cancel, in-session bookmarks,
  foreground service (microphone type) with controllable notification,
  WakeLock for screen-off recording, NoiseSuppressor support,
  save-preview dialog with real file playback.
- **MP3**: LAME 3.100 (LGPL) built with NDK r26 for arm64-v8a / armeabi-v7a / x86_64,
  CBR 128/192/320 kbps, default 192 kbps.
- **Archive (فایل‌های من)**: Room persistence (files on disk, metadata in DB),
  search, 8 filters, 5 sort orders, list/grid, multi-select, bulk delete,
  rename, description, favorite, SAF import (with real waveform generation),
  SAF single/bulk export, FileProvider sharing.
- **Player**: Media3 MediaSession service, playlist of the archive, waveform seek bar,
  speeds 0.5x–2x, repeat, volume/mute, ±5 s skip, prev/next, bookmark seek/add/delete.
- **Editor**: real PCM decode, zoomable waveform (up to 40×), range selection,
  trim start/end, delete selection, split, undo/redo, bookmark management,
  export of a new version (MP3/WAV/M4A) while preserving the original.
- **Settings**: theme (system/light/dark), UI scale, format/bitrate/sample rate,
  mic source, noise reduction, stereo; storage stats, temp cleanup, archive export;
  privacy section with mic permission status and 2-step full wipe.
- **Help & About**: 13-topic Persian guide, about page with version, features,
  developer info and third-party licenses.
- **Design system**: AVA palette (deep navy #071326, blue #168CFF, cyan #16D9E7,
  gold #FFBF47, recording red #FF4E69), Vazirmatn typography, full RTL,
  bottom navigation (5 items) + NavigationRail on wide screens.
- **Docs**: README, ARCHITECTURE, AUDIO_ENGINE, MP3_ENCODING, INSTALLATION,
  TESTING, RELEASE, IMPLEMENTATION_STATUS, THIRD_PARTY, CHANGELOG.
