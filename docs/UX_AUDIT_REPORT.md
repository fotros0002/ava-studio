# AVA Studio — Full UI/UX Audit Report

Branch: `qa/full-ux-functional-20261212` (based on `qa/full-qa-20261212` @ `193ef00`)
Date: 2026-12-13 · Auditor role: real-user walkthrough + code-level audit

## 1. Method

1. **Code-level audit** of every screen and every engine/service class (57 Kotlin
   files) against the full user journey: Dashboard → Recorder → Library →
   Player → Editor → Settings.
2. **Static UI/UX review** of the Compose implementation (layout hierarchy,
   touch targets, content descriptions, RTL, state feedback).
3. **Environment statement (honest):** no physical device and no local Android
   SDK/emulator exist in this sandbox (no `ANDROID_HOME`, 2.4 GB free disk).
   All *runtime* evidence comes from the CI emulator jobs (API 35) and the
   instrumented test suites; every item that could not be executed here is
   explicitly marked **NOT TESTED** in this and the other reports.

## 2. Screen-by-screen findings

### 2.1 Dashboard (خانه)

- Status, storage tiles, recent recordings (3 last), empty state — all present
  and readable; recent rows open Player/Editor.
- **Found UX-01 (P1):** the recorder panel embedded here had the ambiguous
  control set described in §2.2 — same fix applied.

### 2.2 Recorder (ضبط) — highest priority

- Recording orb, live spectrum (real FFT), live waveform, HH:MM:SS timer,
  session meta chips (format/bitrate/mic/size/bookmarks) — all wired to the
  real engine.
- **UX-01 (P1, crisis):** the orb AND the 76 dp primary button cycled
  `start → pause → resume`; **stopping existed only on a small 54 dp side
  button**. From the user's point of view, tapping the "record button" again
  *never stopped the recording* — this is exactly the reported crisis
  ("clicking the record button again does not stop"). Root cause is the control
  semantics, not the engine (`stop()` itself worked).
- **UX-02 (P2):** engine `start()` ran on the main thread (AudioRecord +
  MediaCodec init) with no visual feedback — jank/ANR risk and a "dead" feel on
  slow devices. There was an unused `Preparing` state.
- **UX-03 (P2):** no reentrancy guard on `stop()` — a rapid double-tap ran two
  finalize passes concurrently (state flipped to `Idle` only at the end).
- After stop, the save-preview dialog (waveform, duration, size, format, title
  field, real playback preview) is shown; the dialog intentionally cannot be
  dismissed without choosing Save/Discard/Re-record (no silent data loss).

**Applied redesign (accepted per task rule "if the primary button is only
start, redesign so stopping is unambiguous"):**

| Control | Old | New |
| --- | --- | --- |
| Orb tap | start→pause→resume | **start ↔ stop&save** (locked while preparing/stopping) |
| 76 dp primary | start→pause→resume | **start ↔ stop&save** (same semantics as orb) |
| Pause/Resume | inside primary cycle | dedicated 54 dp secondary (enabled only while active) |
| Bookmark | left side | unchanged (secondary, enabled while active) |
| Busy feedback | none | spinner + Persian status text for PREPARING / STOPPING |
| Hint text | "صدا در حال ضبط است" | explicit "برای پایان ضبط و ذخیره، دکمه توقف را لمس کنید" etc. |

### 2.3 Library (فایل‌های من)

- All files shown (list/grid), search by title/description, 8 filters, 5 sort
  orders, multi-select with bulk delete + confirmation, rename, description,
  favorite, SAF import/export, share, per-file export picker (fixed in the
  previous QA round), honest empty states, busy progress bar.
- New files appear instantly (Room `Flow` observation).
- No issue found this round beyond what the previous QA round already fixed.

### 2.4 Player

- **PLAY-02 (P1, crisis):** playlist synchronization raced the
  `MediaController` connection. Room's list almost always arrived *before* the
  async controller handshake finished; the old collector skipped that emission
  silently and **never retried** → the player screen had zero media items and
  pressing play did nothing (the reported "playback silent / does nothing").
  Root cause + fix in `PlaylistSync.kt` + `PlayerViewModel.kt`.
- Waveform seek bar, transport, prev/next, speed sheet, repeat, mute, volume,
  bookmarks with seek — present; error dialog on `PlaybackException` exists.
- Position ticker refreshes UI every 300 ms (acceptable; no ANR).

### 2.5 Editor

- Real PCM decode with progress, zoomed waveform canvas, tap-to-set playhead,
  range slider, trim start/end, delete selection, split, undo/redo, export as
  new version (original file untouched), bookmark add/delete at playhead.
- Selection is always full-length initially; illegal ranges are clamped;
  cut/trim of everything refuses to export an empty file.
- No new defect found this round.

### 2.6 Settings

- Theme (system/light/dark), font scale (0.85–1.3), format/bitrate/sample-rate/
  mic source, noise reduction, stereo — persisted in DataStore, restored after
  restart (DataStore flows; verified by code path; runtime persistence is
  exercised by CI install/launch smoke — manual restart checks on a device:
  **NOT TESTED** here).

### 2.7 Navigation / system behaviors

- Bottom nav (5 tabs, RTL labels) with `saveState/restoreState`; recording
  keeps running across tab switches because the engine is a process-wide
  singleton and the FGS holds the capture — verified by design review;
  runtime device check **NOT TESTED** here (CI emulator covers app launch +
  engine flows).
- Back from Player/Editor/Settings/Help/About pops to the caller.

## 3. Accessibility & RTL

- Touch targets: primary 76 dp, secondary 54 dp, standard IconButtons — ≥48 dp
  where required; bookmark/pause/stop have Persian `contentDescription`s.
- Timer/numeric labels are pinned LTR inside the RTL layout.
- States are conveyed by icon + text + color (not color alone).
- Persian font (Vazirmatn) + font scale setting honored via `LocalDensity`.

## 4. Verdict

The two crisis paths (stop, playback) were **design/sequence defects**, not
missing features. Both are fixed in this branch with regression tests (see
BUG_REGISTER.md). Remaining polish candidates (P3) are listed in
RELEASE_READINESS.md.
