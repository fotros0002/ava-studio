# CHANGELOG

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
