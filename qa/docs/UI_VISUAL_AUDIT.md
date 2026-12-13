# UI_VISUAL_AUDIT — AVA Studio

Evidence base: 23 screenshots per full run (`ava-deviceqa-evidence` artifacts: dashboard, record idle, permission dialog/denied/granted, recording, paused, notification shade, save dialog, after save, after cancel, library, player, playing ±10 s, delete confirm, more, settings, relaunch, landscape ×2, e2e ×5) plus accessibility-tree snapshots. Screenshots come from the real emulator (Pixel 2 profile, 1080×1920 @ 420 dpi, API 35) driven by real touch input.

## Screen-by-screen review

| Screen | Visual state observed | Verdict |
|---|---|---|
| Dashboard (خانه) | AVA header + subtitle, status pill «آماده ضبط» green dot, blue orb with static rings, timer 00:00:00, «نمای زنده صدا» panel with LIVE badge, RTL bottom nav | OK |
| Record tab idle | compact header, orb + mic glyph, meta chips (format, mic name) | OK |
| Permission dialog | real system dialog (mic + notifications), deny path renders «Don't allow», grant path «While using the app» → «Allow» | OK |
| Recording | status pill «در حال ضبط» + red blinking dot, orb red + rotating rings, timer advancing, spectrum bars animating, mic icon in status bar (FGS), primary control red | OK |
| Paused | pill «ضبط متوقف شده», orb gold, primary gold, secondary icon switches to ▶ (resume) | OK |
| Notification shade | RecordingService notification with pause/stop actions while recording | OK |
| Save dialog | «پیش‌نمایش و ذخیره» + static waveform + duration/size/format rows + title field + play/stop preview + ذخیره در آرشیو / ضبط مجدد / حذف | OK |
| Library | «فایل‌های من» header, count line, filter chips, item card: AVA_… title, `0:35 • 628 KB` subtitle, second line with date/format/source | OK |
| Player | full-screen player: header with بازگشت, title, big circular play/pause, skip ±, ±5 s, speed, repeat, mute, volume slider, bookmarks list | OK |
| Delete flow | long-press → selection bar «N فایل انتخاب‌شده» → «حذف گروهی» → confirm «N فایل به‌همراه نشانک‌هایشان حذف می‌شوند. ادامه می‌دهید؟» → «حذف» | OK |
| More | settings/help/about/help rows with icons and subtitles | OK |
| Settings | panels: ضبط (format/bitrate/noise/stereo), ذخیره‌سازی و آرشیو (stats, cleanup, export), حریم خصوصی (mic grant state) | OK |
| Landscape | dashboard + record tab re-render without crash (ROT-01 PASS in every run) | OK |

## Issues found and their resolution

1. **BUG-002** — the orb (primary control) was invisible to accessibility; fixed by adding `Role.Button` + dynamic contentDescription. No visual change (intended).
2. **UX-01** — secondary controls below the fold on the record tab; documented, not a visual defect (consistent single-primary design).
3. No layout overflow, clipped text, double-rendered panes, or placeholder artifacts were observed in any screenshot across runs 49061231094 → final run.
4. Performance note: on the software-rendered emulator the animated record panel renders ~12 fps (EGL avg ≈ 80 ms/frame). On real hardware GPUs this is expected to be well within budget; flagged as a low-priority profiling item, not a visual defect.

## Honest notes

- Persian text rendering verified on every screenshot (no tofu boxes).
- Screenshots are committed in the CI artifacts; the QA evidence bundle (`ava-deviceqa-evidence-${sha}`) is the authoritative visual record.
