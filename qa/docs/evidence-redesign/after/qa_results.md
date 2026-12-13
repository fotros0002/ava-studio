# AVA Studio — REDESIGN QA results (2026-12-13T17:19:32Z)
| status | id | scenario | t |
|---|---|---|---|
| PASS | INSTALL-01 | debug APK installs on emulator | 4s |
| PASS | LAUNCH-01 | app process alive after launch (pid 2030) | 17s |
| PASS | UI-READY-01 | status badge «آماده ضبط» visible on the main screen | 20s |
| PASS | UI-READY-02 | hint «برای شروع ضبط لمس کنید» under the timer | 22s |
| PASS | NAV-01 | bottom nav = ضبط | فایل‌ها | تنظیمات | راهنما (reference layout) | 32s |
| PASS | SIDE-01 | format side card present (MP3/bitrate) | 34s |
| PASS | HEAD-01 | header: hamburger + theme toggle + language pill | 39s |
| PASS | REC-01 | ONE tap on the big blue center starts recording (badge + live state) | 63s |
| PASS | REC-TIME-01 | timer ticks live (00:00:12 → 00:00:19) | 78s |
| PASS | REC-02 | center yellow button PAUSES (badge «ضبط متوقف شده») | 83s |
| PASS | REC-03 | center button resumes (back to «در حال ضبط») | 88s |
| PASS | REC-04 | bookmark captured during recording (no crash) | 91s |
| PASS | REC-05 | dedicated توقف button stops → preview/save dialog | 96s |
| PASS | SAVE-01 | take saved to archive (files 0 → 1, run-as find) | 102s |
| PASS | RECENT-01 | Recent Recordings card on the main screen (after scroll) | 140s |
| PASS | RECENT-02 | «مشاهده همه ←» link present | 142s |
| PASS | RECENT-03 | at most 3 recent items rendered (1) | 144s |
| PASS | INLINE-01 | inline play works in place (row switched to مکث پخش) | 151s |
| PASS | SEEALL-01 | مشاهده همه → full Files list | 161s |
| PASS | DETAIL-01 | detail page opened from the recent row | 184s |
| PASS | AUTOPLAY-01 | detail page plays IMMEDIATELY (pause control visible + media session state=UI, zero play taps) | 186s |
| PASS | EDITBTN-01 | Edit (scissors) on detail page opens the editor — one tap | 194s |
| PASS | EDIT-02 | editor trim-start executed, process alive (pid 2030) | 198s |
| PASS | NAV-SET-01 | Settings tab opens | 243s |
| PASS | NAV-HELP-01 | Help tab opens | 250s |
| PASS | HELP-ABOUT-01 | About reachable from Help | 254s |
| PASS | THEME-01 | header theme toggle switched to dark | 265s |
| PASS | LANG-01 | language pill opens (فارسی active) | 274s |
| PASS | MENU-01 | hamburger opens the secondary hub | 282s |
| PASS | ORB-01 | tapping the big MIC orb starts recording (primary control) | 294s |
| PASS | CANCEL-01 | cancel confirmed → recording discarded, ready state restored | 342s |
| PASS | CRASH-01 | zero FATAL EXCEPTION / ANR for the whole session | 346s |
