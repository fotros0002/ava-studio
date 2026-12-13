# AVA Studio — FINAL device QA results (2026-12-13T13:48:16Z)
| status | id | scenario | t |
|---|---|---|---|
| PASS | INSTALL-01 | debug APK installs on emulator | 10s |
| PASS | LAUNCH-01 | app process alive after launch (pid 2461) | 25s |
| PASS | UI-READY-01 | dashboard visible after launch (nav bar rendered) | 28s |
| PASS | NAV-01 | bottom-nav Record tab opens recorder | 36s |
| PASS | PERM-01 | mic denied via system dialog → no recording starts, app stays responsive | 65s |
| PASS | PERM-02 | grant via system dialog → recording really starts (status: در حال ضبط) | 89s |
| PASS | A11Y-01 | all clickable nodes expose text/contentDescription (7 clickable nodes scanned) | 138s |
| PASS | REC-01 | start → status text becomes در حال ضبط (real recording state) | 147s |
| PASS | TIMER-01 | on-screen timer advances while recording (7s → 14s) | 163s |
| PASS | REC-02 | pause via dedicated secondary → paused state (verified via status pill) | 174s |
| PASS | REC-03 | resume → recording again (verified via status pill) | 187s |
| PASS | REC-04 | bookmark committed during recording (no crash) | 198s |
| PASS | FGS-01 | RecordingService registered as foreground service while recording | 198s |
| BLOCKED | FGS-ACT-01 | notification action tap not verifiable via the shade dump this run (actions exist: see notification.txt) | 211s |
| PASS | REC-05 | stop on primary control → preview/save screen (double-tap safe) | 271s |
| PASS | SAVE-MSG-01 | save-success message shown (toast strip pixel-diff + screenshots: toast_during/after.png) | 281s |
| PASS | FILE-01 | saved file exists in app archive (0 → 1, via run-as) | 281s |
| PASS | CANCEL-01 | cancel during recording → confirm dialog → back to READY, no file written | 346s |
| PASS | SEQ-01 | five consecutive record→stop→save cycles archived (1 → 6 files) | 932s |
| PASS | DECODE-01 | every archived MP3 decodes cleanly via ffmpeg (ffprobe: 6/6 OK; see ffprobe_validation.txt) | 933s |
| PASS | LOCK-01 | 90 s screen-off mid-recording: capture kept running (timer 8s → 107s; pill=0 live-advance=1) | 1139s |
| PASS | BG-02 | recording survives 40 s in background (process alive) | 1180s |
| PASS | LONG-01 | long take completed: reported duration 00:10:20 (>= 585 s) | 1605s |
| PASS | LONG-02 | 10-minute file real duration/decode verified by ffprobe (>= 580 s, clean decode) | 1606s |
| PASS | FMT-WAV-01 | wav take: real file verified (ffprobe codec=^pcm_s16le$, clean decode, duration >= 5s) | 1728s |
| PASS | FMT-M4A-01 | m4a take: real file verified (ffprobe codec=^aac$, clean decode, duration >= 5s) | 1849s |
| PASS | FMT-MP3-01 | mp3 take: real file verified (ffprobe codec=^mp3$, clean decode, duration >= 5s) | 1970s |
| PASS | SET-02 | stereo toggle persists to DataStore (ava_settings.preferences_pb digest changed) | 1988s |
| PASS | SET-04 | stereo take: ffprobe reports 2 channels (real two-channel capture) | 2091s |
| PASS | SET-03 | app relaunches cleanly after force-stop (settings persisted) | 2118s |
| PASS | LIB-01 | library lists the archived recordings | 2128s |
| PASS | LIB-02 | search UI opens | 2133s |
| BLOCKED | SEARCH-01 | Persian query not typed (adb input text cannot type Persian) — ASCII search covered by SEARCH-02/03, logic unit-tested | 2133s |
| PASS | PLAYER-01 | player opens from library item | 2143s |
| PASS | PLAY-01 | playback started — progress frame changed across 10 s | 2159s |
| PASS | PLAY-02 | playback pause → resume verified via the control's own state label (مکث ↔ پخش swap) | 2171s |
| PASS | HEADSET-01 | AUDIO_BECOMING_NOISY delivered → playback paused (handleAudioBecomingNoisy path verified) | 2173s |
| PASS | NEXT-01 | next-file navigation works (no crash) | 2178s |
| PASS | CALL-02 | incoming call during playback → playback paused/ducked (media_session no longer PLAYING; ExoPlayer handleAudioFocus=true) | 2242s |
| PASS | CALL-01 | incoming call during recording → audio focus loss → take paused (logcat focus-loss evidence; pill: paused=1) | 2292s |
| PASS | NOAUTO-01 | after the call ended the take stays paused (no silent auto-resume; user resumes deliberately) | 2292s |
| PASS | CALL-RES-01 | user resume after call → recording again (verified via status pill) | 2303s |
| PASS | CALL-02B | post-call take saved to archive cleanly | 2376s |
| PASS | RES-01 | audio focus released after stop (focus stack holds no com.ava.studio entry; BUG-004 abandon path) | 2376s |
| PASS | RES-02 | MediaSession not in PLAYING state after player closed (MediaController released) | 2376s |
| PASS | PERSIST-01 | archive survives force-stop + relaunch (12 files before == 12 after) | 2388s |
| PASS | LIB-PERSIST | library lists all persisted files after relaunch | 2396s |
| PASS | INCOMPLETE-01 | mid-recording kill: orphan temp handled, app relaunches cleanly, archive intact (12 files; temp cache: 0 → 1; cleaned by TempCleanupWorker) | 2425s |
| PASS | SEARCH-02 | ASCII query 'AVA_' filters the list (5 → 4 rows) | 2445s |
| PASS | SEARCH-03 | non-matching query yields an empty list (0 rows) | 2449s |
| PASS | RTL-01 | Persian RTL navigation renders (خانه/ضبط/فایل‌ها/ویرایش/بیشتر all present; visual audit in report) | 2469s |
| PASS | SET-01 | settings screen opens with mic + archive sections | 2483s |
| PASS | ROT-01 | landscape renders without crash | 2497s |
| PASS | MEM-01 | PSS growth across the whole session: 25850 kB (< 30 MB; launch=111639 end=137489) | 2497s |
| PASS | CRASH-01 | no FATAL EXCEPTION / ANR for the whole session | 2499s |

TOTAL=56 PASS=52 FAIL=0 BLOCKED=2
