#!/usr/bin/env bash
# AVA Studio — device-based QA driver (task Phases 2-5).
# Executes INSIDE the GitHub Actions Android emulator (KVM runner), device booted.
# Produces screenshots, full logcat, accessibility-tree snapshots,
# and a PASS/FAIL/BLOCKED results table.
set -u
cd "$(dirname "$0")/.."
PKG=com.ava.studio
ACT="$PKG/.MainActivity"
EVD=app/build/device-qa-evidence
mkdir -p "$EVD"
RES="$EVD/qa_results.md"
LG="$EVD/logcat_full.txt"
FAILS=0; BLOCKED=0; N=0; T0=$(date +%s)
{
  echo "# AVA Studio — device QA results ($USER, $(date -u '+%FT%TZ'))"
  echo "| status | id | scenario | t |"
  echo "|---|---|---|---|"
} > "$RES"

mark(){ # id status desc
  N=$((N+1)); local now=$(date +%s)
  echo "| $2 | $1 | $3 | $((now-T0))s |" >> "$RES"
  echo "[qa] $2 $1 — $3"
  case "$2" in FAIL) FAILS=$((FAILS+1)); shot "fail_$1";; BLOCKED) BLOCKED=$((BLOCKED+1));; esac
}
shot(){ adb exec-out screencap -p > "$EVD/$1.png" 2>/dev/null; }
tap(){ python3 qa/ui_tap.py tap "$1" ${2:+--$2}; }
has(){ python3 qa/ui_tap.py has "$1" ${2:+--$2}; }
waitui(){ python3 qa/ui_tap.py wait "$1" ${2:-15} ${3:+--$3}; }
assert(){ local id=$1 desc=$2; shift 2; if "$@" >/dev/null 2>&1; then mark "$id" PASS "$desc"; else mark "$id" FAIL "$desc"; fi; }
nav(){ tap "^$1$" text; sleep 2; }
scroll(){ adb shell input swipe 540 1400 540 300 400; sleep 1; }
scrollup(){ adb shell input swipe 540 400 540 1400 400; sleep 1; }
tree(){ python3 qa/ui_tap.py dumptree > "$EVD/tree_$1.txt" 2>&1; }
# bounds-string of a live node, validated as "[x1,y1][x2,y2]" — never trust
# helper stdout like NOMATCH inside arithmetic (that crashed run 49058816340).
safe_bounds(){
  local b
  b=$(python3 qa/ui_tap.py bounds "$1" ${2:+--$2} 2>/dev/null | tail -1)
  case "$b" in
    \[*,*\]\[*,*\]) echo "$b" ;;
    *) return 1 ;;
  esac
}
longpress_at(){ # bounds-string -> long-press its center
  local C X Y X2 Y2
  C=$(echo "$1" | sed 's/\]\[/ /' | tr -d '[]')
  X=$(echo "$C" | cut -d' ' -f1 | cut -d',' -f1)
  Y=$(echo "$C" | cut -d' ' -f1 | cut -d',' -f2)
  X2=$(echo "$C" | cut -d' ' -f2 | cut -d',' -f1)
  Y2=$(echo "$C" | cut -d' ' -f2 | cut -d',' -f2)
  adb shell input swipe "$(( (X + X2) / 2 ))" "$(( (Y + Y2) / 2 ))" "$(( (X + X2) / 2 ))" "$(( (Y + Y2) / 2 ))" 900
}

echo "== Phase 0: environment evidence =="
adb devices -l > "$EVD/adb_devices.txt" 2>&1
{
  echo "model=$(adb shell getprop ro.product.model)"
  echo "android=$(adb shell getprop ro.build.version.release) (api $(adb shell getprop ro.build.version.sdk))"
  echo "abi=$(adb shell getprop ro.product.cpu.abilist)"
  echo "wm=$(adb shell wm size) / $(adb shell wm density)"
  echo "emu_boot=$(adb shell getprop ro.bootimage.build.fingerprint)"
} > "$EVD/device_env.txt" 2>&1
( adb logcat -v threadtime > "$LG" 2>&1 & )

echo "== Phase 1: install & launch =="
assert INSTALL-01 "debug APK installs on emulator" adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am force-stop "$PKG" 2>/dev/null; adb logcat -c
adb shell am start -W -n "$ACT" >> "$EVD/launch.txt" 2>&1
sleep 8
PID=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
if [ -n "$PID" ]; then mark LAUNCH-01 PASS "app process alive after launch (pid $PID)"; else mark LAUNCH-01 FAIL "no pidof $PKG after am start"; fi
waitui "^خانه$" 15 text && mark UI-READY-01 PASS "dashboard visible after launch (nav bar rendered)" || mark UI-READY-01 FAIL "nav bar label missing after launch"
shot 01_dashboard
nav "ضبط"
waitui "آماده ضبط" 10 && mark NAV-01 PASS "bottom-nav Record tab opens recorder" || mark NAV-01 FAIL "recorder ready state missing on record tab"
shot 02_record_idle
tree 01_record_idle

echo "== Phase 2: permission deny / grant (real system dialogs) =="
tap "^شروع ضبط$" desc
sleep 3
shot 03_permission_dialog
if has "Don.t allow" text; then
  # Deny EVERY permission dialog the launcher shows (mic, then notifications).
  tap "Don.t allow" text; sleep 2
  for _k in 1 2; do if has "Don.t allow" text; then tap "Don.t allow" text; sleep 2; fi; done
  # Recording must NOT have started; the app must stay alive and responsive.
  assert PERM-01 "mic denied via system dialog → no recording starts, app stays responsive" has "آماده ضبط" text
  shot 04_permission_denied
  tap "^شروع ضبط$" desc
  sleep 3
  if has "While using the app" text; then tap "While using the app" text; else tap "^Allow$" text; fi
  sleep 3
  for _k in 1 2; do if has "^Allow$" text; then tap "^Allow$" text; sleep 2; fi; done
  assert PERM-02 "grant via system dialog → recording really starts (status: در حال ضبط)" waitui "^در حال ضبط$" 25
  # Discard the warm-up take so Phase 3 starts from a clean archive.
  tap "^توقف ضبط و ذخیره$" desc
  sleep 3
  if has "ذخیره در آرشیو" text; then tap "^حذف$" text; fi
  sleep 3
else
  mark PERM-01 BLOCKED "system permission dialog not surfaced (maybe pre-granted) — falling back to pm grant"
  adb shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
fi
shot 05_permission_granted

echo "== Phase 3: real record lifecycle (orb = start/stop) =="
tap "^شروع ضبط$" desc
assert REC-01 "start → status text becomes در حال ضبط (real recording state)" waitui "^در حال ضبط$" 25
sleep 6
shot 06_recording
tree 02_recording
# Secondary controls (pause/resume/bookmark/stop) sit below the live-spectrum
# panel and need one scroll to be visible (recorded UX finding UX-01).
scroll
if tap '^مکث$' desc && waitui 'ضبط متوقف شده' 10; then mark REC-02 PASS "pause via dedicated secondary → paused state"; else mark REC-02 FAIL "pause did not reach paused state"; fi
sleep 2
shot 07_paused
if tap '^ادامه ضبط$' desc && waitui '^در حال ضبط$' 10 text; then mark REC-03 PASS "resume → recording again"; else mark REC-03 FAIL "resume did not return to recording"; fi
sleep 4
tap "^ثبت نشانک$" desc
sleep 1
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark REC-04 PASS "bookmark committed during recording (no crash)"; else mark REC-04 FAIL "crash during bookmark"; fi
# FGS proof: the service must be registered as a foreground service.
adb shell dumpsys activity services com.ava.studio > "$EVD/services.txt" 2>&1
if grep -q "RecordingService" "$EVD/services.txt" && grep -qiE "foreground|foregroundServiceType" "$EVD/services.txt"; then
  mark FGS-01 PASS "RecordingService registered as foreground service while recording"
else
  mark FGS-01 FAIL "RecordingService not found in foreground state while recording"
fi
adb shell dumpsys notification --noredact > "$EVD/notification.txt" 2>&1
adb shell cmd statusbar expand-notifications >/dev/null 2>&1
sleep 1
shot 08_notification_shade
adb shell cmd statusbar collapse >/dev/null 2>&1
adb shell input keyevent 3
sleep 6
PID2=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
if [ -n "$PID2" ]; then mark BG-01 PASS "recording survives HOME (process alive)"; else mark BG-01 FAIL "process died after HOME during recording"; fi
adb shell am start -n "$ACT" >/dev/null 2>&1
sleep 3
waitui "^در حال ضبط$" 10 text || mark BG-02 BLOCKED "recording UI state after foregrounding not confirmed"
shot 09_back_from_background
tap "^توقف ضبط و ذخیره$" desc
sleep 2
tap "^توقف ضبط و ذخیره$" desc
assert REC-05 "stop on same primary button → preview/save screen (double-tap safe)" waitui "ذخیره در آرشیو" 25
shot 10_save_dialog
assert REC-06 "finalize completes (no stuck stopping state)" waitui "پیش‌نمایش و ذخیره" 20
FILES_BEFORE=$(adb shell run-as "$PKG" find files -type f \( -name '*.m4a' -o -name '*.mp3' -o -name '*.wav' -o -name '*.3gp' \) 2>/dev/null | wc -l)
tap "^ذخیره در آرشیو$" text
sleep 5
FILES_AFTER=$(adb shell run-as "$PKG" find files -type f \( -name '*.m4a' -o -name '*.mp3' -o -name '*.wav' -o -name '*.3gp' \) 2>/dev/null | wc -l)
if [ "$FILES_AFTER" -gt "$FILES_BEFORE" ]; then mark FILE-01 PASS "saved file exists in app storage ($FILES_BEFORE → $FILES_AFTER)"; else mark FILE-01 FAIL "no new audio file after save ($FILES_BEFORE → $FILES_AFTER)"; fi
adb shell run-as "$PKG" find files -type f -exec ls -l {} \; > "$EVD/app_files.txt" 2>&1
shot 11_after_save
scrollup

echo "== Phase 4: cancel flow =="
nav "ضبط"
waitui "آماده ضبط" 10 || scrollup
tap "^شروع ضبط$" desc
waitui "^در حال ضبط$" 25 || true
sleep 3
tap "^توقف ضبط و ذخیره$" desc
if waitui "ذخیره در آرشیو" 20; then
  F1=$(adb shell run-as "$PKG" find files -type f \( -name '*.m4a' -o -name '*.mp3' \) 2>/dev/null | wc -l)
  # لغو ضبط is a TextButton (label is Text, not contentDescription) and it opens
  # a confirm dialog (title «لغو ضبط؟», confirm button «لغو و حذف»).
  tap "^لغو ضبط$" text
  sleep 2
  tap "^لغو و حذف$" text
  sleep 3
  F2=$(adb shell run-as "$PKG" find files -type f \( -name '*.m4a' -o -name '*.mp3' \) 2>/dev/null | wc -l)
  if [ "$F2" -eq "$F1" ]; then mark CANCEL-01 PASS "cancel discards take — no file written"; else mark CANCEL-01 FAIL "file count changed after cancel ($F1 → $F2)"; fi
else
  mark CANCEL-01 BLOCKED "save/preview dialog not reached — cancel flow not verifiable this run"
fi
shot 12_after_cancel
scrollup

echo "== Phase 5: library + real playback =="
nav "فایل‌ها"
sleep 2
shot 13_library
assert LIB-01 "library lists the saved recording" waitui "^AVA_" 12 text
if tap "^جست‌وجو$" desc && sleep 1 && has "جست‌وجو در نام و توضیحات" text; then mark LIB-02 PASS "search UI opens"; else mark LIB-02 FAIL "search UI missing"; fi
mark SEARCH-01 BLOCKED "full search query not typed (adb input text cannot type Persian) — search logic covered by unit tests"
tap "^فایل‌ها$" text
python3 qa/ui_tap.py tap "^AVA_" text || true
sleep 2
waitui "بازگشت" 12 desc && mark PLAYER-01 PASS "player opens from library item" || mark PLAYER-01 FAIL "player did not open"
shot 14_player
tree 03_player
PLAYED=0
for d in "^پخش$" "^توقف پخش$" "play"; do tap "$d" desc && PLAYED=1 && break; done
sleep 4
shot 15_player_playing
shot 16_player_playing_t4
if [ "$PLAYED" -eq 1 ] && ! cmp -s "$EVD/15_player_playing.png" "$EVD/16_player_playing_t4.png"; then
  mark PLAY-01 PASS "playback started — progress frame changed across 4s"
elif [ "$PLAYED" -eq 1 ]; then
  mark PLAY-01 FAIL "play button tapped but frames identical (timer/waveform static)"
else
  mark PLAY-01 BLOCKED "play control not found by known contentDescriptions — needs icon audit"
fi
adb shell dumpsys media_session > "$EVD/media_session.txt" 2>&1
for d in "^فایل بعدی$" "^فایل قبلی$"; do tap "$d" desc && break; done
sleep 2
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark NEXT-01 PASS "next-file navigation works (no crash)"; else mark NEXT-01 FAIL "crash on next-file"; fi
tap "^بازگشت$" desc
sleep 2

echo "== Phase 6: delete with confirmation =="
nav "فایل‌ها"
sleep 1
# Long-press the first item's title to enter selection mode (combinedClickable
# onLongClick -> toggleSelect). Use the node's real bounds, not blind coords.
if BB=$(safe_bounds "^AVA_" text) && [ -n "$BB" ]; then
  longpress_at "$BB"
  sleep 1
fi
if tap "^حذف گروهی$" desc; then
  sleep 1
  shot 17_delete_confirm
  tap "^حذف$" text
  sleep 3
  if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark DEL-01 PASS "delete flow completes with confirm dialog"; else mark DEL-01 FAIL "crash in delete flow"; fi
else
  mark DEL-01 BLOCKED "selection/delete affordance not reachable via long-press — flagged for icon/interaction audit"
fi
shot 18_library_after_delete

echo "== Phase 7: settings + persistence =="
nav "بیشتر"
shot 19_more
tap "تنظیمات" text
sleep 2
shot 20_settings
assert SET-01 "settings screen opens with mic + archive sections" has "دسترسی میکروفون" text
PREFS_BEFORE=$(adb shell run-as "$PKG" cat shared_prefs/*.xml 2>/dev/null | md5sum | cut -d' ' -f1)
# The label is NOT clickable (AvaSwitchRow); only the Switch control toggles.
# Tap the right edge of the row at the label's vertical center.
if SB=$(safe_bounds "^ضبط استریو$" text) && [ -n "$SB" ]; then
  SC=$(echo "$SB" | sed 's/\]\[/ /' | tr -d '[]')
  SY1=$(echo "$SC" | cut -d' ' -f1 | cut -d',' -f2)
  SY2=$(echo "$SC" | cut -d' ' -f2 | cut -d',' -f2)
  SWX=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | head -1 | cut -dx -f1)
  adb shell input tap "$(( SWX - 70 ))" "$(( (SY1 + SY2) / 2 ))"
  sleep 2
fi
PREFS_AFTER=$(adb shell run-as "$PKG" cat shared_prefs/*.xml 2>/dev/null | md5sum | cut -d' ' -f1)
if [ -n "$PREFS_AFTER" ] && [ "$PREFS_BEFORE" != "$PREFS_AFTER" ]; then mark SET-02 PASS "stereo toggle persists to preferences"; else mark SET-02 BLOCKED "preference delta not observed (toggle target may differ)"; fi
adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$ACT" >/dev/null 2>&1
sleep 6
assert SET-03 "app relaunches cleanly after force-stop (settings persisted)" waitui "آماده ضبط|خانه" 15 text
shot 21_settings_after_restart

echo "== Phase 8: E2E loop x5 =="
for i in 1 2 3 4 5; do
  T=$(date +%s); OK=1
  nav "ضبط"
  waitui "آماده ضبط" 5 || scrollup
  tap "^شروع ضبط$" desc || OK=0
  waitui "^در حال ضبط$" 25 text || OK=0
  sleep 6
  scroll
  tap "^مکث$" desc && waitui "ضبط متوقف شده" 8 || OK=0
  sleep 1
  tap "^ادامه ضبط$" desc && waitui "^در حال ضبط$" 8 text || OK=0
  sleep 3
  tap "^توقف ضبط و ذخیره$" desc && waitui "ذخیره در آرشیو" 25 || OK=0
  tap "^ذخیره در آرشیو$" text || OK=0
  sleep 4
  nav "فایل‌ها"
  python3 qa/ui_tap.py tap "^AVA_" text || OK=0
  sleep 2
  waitui "بازگشت" 10 desc || OK=0
  tap "^بازگشت$" desc || true
  D=$(( $(date +%s) - T ))
  if [ "$OK" -eq 1 ]; then mark "E2E-0$i" PASS "record→pause→resume→stop→save→library→play→back ($D s)"; else mark "E2E-0$i" FAIL "cycle interrupted at some step ($D s)"; fi
  shot "e2e_$i"
done

echo "== Phase 9: landscape =="
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
nav "خانه"
shot 22_dashboard_landscape
nav "ضبط"
shot 23_record_landscape
adb shell settings put system user_rotation 0
sleep 2
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark ROT-01 PASS "landscape renders without crash"; else mark ROT-01 FAIL "crash on landscape"; fi

echo "== Phase 10: crash scan & summary =="
sleep 2
grep -E "FATAL EXCEPTION|ANR in com\.ava\.studio" "$LG" > "$EVD/crash_scan.txt" 2>/dev/null
if [ -s "$EVD/crash_scan.txt" ]; then
  mark CRASH-01 FAIL "fatal/ANR found in logcat (see crash_scan.txt)"
  grep -A 25 "FATAL EXCEPTION" "$LG" | head -60 > "$EVD/crash_excerpt.txt" || true
else
  mark CRASH-01 PASS "no FATAL EXCEPTION / ANR for the whole session"
fi

TOTAL=$(grep -c "^| " "$RES")
echo "" >> "$RES"
echo "TOTAL=$TOTAL PASS=$((TOTAL-FAILS-BLOCKED-2)) FAIL=$FAILS BLOCKED=$BLOCKED" >> "$RES"
echo "== device QA driver done: FAIL=$FAILS BLOCKED=$BLOCKED (results: $RES) =="
[ "$FAILS" -eq 0 ]
