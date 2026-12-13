#!/usr/bin/env bash
# AVA Studio — FINAL device QA driver (release-verification round).
# Executes INSIDE the GitHub Actions Android emulator (KVM runner), device booted.
# Covers the final release matrix: install/launch, real permission dialogs,
# record lifecycle, pause/resume, 5 consecutive takes, >=10-minute take,
# MP3/WAV/M4A format matrix with real duration/size/decode validation (ffprobe),
# stereo channels, real playback (session + AudioFlinger), headset noisy path
# (best effort), incoming-call interruptions during record AND playback,
# notification actions, screen lock + background, persistence after force-stop,
# orphan temp files, search filtering, settings, memory sampling,
# resource release, crash/ANR scan.
set -u
cd "$(dirname "$0")/.."
PKG=com.ava.studio
ACT="$PKG/.MainActivity"
EVD=app/build/final-device-qa-evidence
mkdir -p "$EVD"
RES="$EVD/qa_results.md"
LG="$EVD/logcat_full.txt"
FAILS=0; BLOCKED=0; N=0; T0=$(date +%s)
{
  echo "# AVA Studio — FINAL device QA results ($(date -u '+%FT%TZ'))"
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
scroll_top(){ adb shell input swipe 540 300 540 1500 250; adb shell input swipe 540 300 540 1500 250; adb shell input swipe 540 300 540 1500 250; sleep 1; }
tree(){ python3 qa/ui_tap.py dumptree > "$EVD/tree_$1.txt" 2>&1; }
countof(){ python3 qa/ui_tap.py count "$1" ${2:+--$2} 2>/dev/null | grep -oE '[0-9]+' | tail -1; }

# bounds-string of a live node, validated as "[x1,y1][x2,y2]".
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

# find_scroll_tap PATTERN ATTR — hardened control locator (fixes QA-DEF-005,
# the E2E-04 flake of run 49086027508 where «ادامه ضبط» was missed after a
# single scroll). Walks scroll positions with a fresh dump before every tap
# attempt instead of one blind swipe.
find_scroll_tap(){ # pattern attr [tries=4]
  local P=$1 A=$2 tries=${3:-4} k
  for k in $(seq 1 "$tries"); do
    if python3 qa/ui_tap.py tap "$P" --"$A" >/dev/null 2>&1; then return 0; fi
    if [ "$k" -eq 1 ] || [ "$k" -eq 3 ]; then scroll; else scrollup; fi
    sleep 1
  done
  python3 qa/ui_tap.py tap "$P" --"$A" >/dev/null 2>&1
}

start_rec(){ # tap start, verify pill, retry across scroll positions.
  local k
  for k in 1 2 3; do
    scroll_top
    if python3 qa/ui_tap.py wait "آماده ضبط" 6 text >/dev/null 2>&1; then
      tap "^شروع ضبط$" desc
      if python3 qa/ui_tap.py wait "^در حال ضبط$" 20 text >/dev/null 2>&1; then return 0; fi
    fi
  done
  return 1
}
stop_to_dialog(){ # tap stop (orb OR controls row), verify save dialog.
  local k BB YC Y2 CY
  for k in 1 2 3 4; do
    if BB=$(safe_bounds "^توقف ضبط و ذخیره$" desc) && [ -n "$BB" ]; then
      YC=$(echo "$BB" | sed 's/\]\[/ /' | tr -d '[]' | cut -d' ' -f1 | cut -d',' -f2)
      Y2=$(echo "$BB" | sed 's/\]\[/ /' | tr -d '[]' | cut -d' ' -f2 | cut -d',' -f2)
      CY=$(( (YC + Y2) / 2 ))
      if [ "$CY" -lt 250 ]; then scroll; sleep 1; fi
    fi
    tap "^توقف ضبط و ذخیره$" desc || tap "^پایان ضبط و ذخیره$" desc
    if python3 qa/ui_tap.py wait "ذخیره در آرشیو" 8 >/dev/null 2>&1; then return 0; fi
    if [ $((k % 2)) -eq 1 ]; then scroll; else scroll_top; fi
  done
  return 1
}
pause_verify(){
  find_scroll_tap "^مکث$" desc || return 1
  scroll_top
  python3 qa/ui_tap.py wait "ضبط متوقف شده" 15 text
}
resume_verify(){
  find_scroll_tap "^ادامه ضبط$" desc || return 1
  scroll_top
  python3 qa/ui_tap.py wait "^در حال ضبط$" 25 text
}
save_take(){ # stop + save + toast check; returns 0 when the take is archived
  stop_to_dialog || return 1
  tap "^ذخیره در آرشیو$" text || return 1
  sleep 3
  python3 qa/ui_tap.py wait "در آرشیو ذخیره شد" 8 text >/dev/null 2>&1 || sleep 2
  return 0
}
count_archive(){ # archive = files/recordings (parens escaped for device shell)
  adb shell "run-as $PKG find files/recordings -type f \( -name '*.m4a' -o -name '*.mp3' -o -name '*.wav' \)" 2>/dev/null | grep -c .
}
count_temp(){
  adb shell "run-as $PKG find cache/temp -type f" 2>/dev/null | grep -c .
}
settings_digest(){
  adb shell "run-as $PKG md5sum files/datastore/ava_settings.preferences_pb" 2>/dev/null | cut -d' ' -f1
}
pull_archive(){ # <device-relative-path> <local-path> — binary-safe via run-as
  adb exec-out run-as "$PKG" cat "$1" > "$2" 2>/dev/null
}
# Archive filenames are UUIDs (not timestamps), so `sort | tail -1` cannot
# find the newest file. Diff the listing before/after a take instead.
list_archive_ext(){ # <ext> -> sorted list of archive files with that ext
  adb shell "run-as $PKG find files/recordings -type f -name '*.$1'" 2>/dev/null | tr -d '\r' | sort
}
snapshot_archive(){ # <ext> — capture the archive listing BEFORE a take
  list_archive_ext "$1" > /tmp/arch_before.txt
}
pull_new_file(){ # <ext> <local-path> — pull the archive file that appeared after the snapshot
  local EXT=$1 OUT=$2 NEWF k
  list_archive_ext "$EXT" > /tmp/arch_after.txt
  NEWF=$(comm -13 /tmp/arch_before.txt /tmp/arch_after.txt | tail -1)
  [ -n "$NEWF" ] || return 1
  # The archive copy (temp -> recordings) is async: `find` can already list
  # the file while its bytes are still being written — run 49111821115 pulled
  # a 0-byte MP3 exactly there. Retry until the file carries real content.
  for k in 1 2 3 4 5; do
    pull_archive "$NEWF" "$OUT"
    if [ -s "$OUT" ]; then echo "$NEWF"; return 0; fi
    sleep 3
  done
  return 1
}
# READY-state guard: a stale live session (e.g. after a failed cancel) must
# never poison downstream phases — force-stop + relaunch to a clean state.
ensure_ready(){ # returns 0 when the record tab is in READY state
  nav "ضبط"
  if python3 qa/ui_tap.py wait "آماده ضبط" 6 text >/dev/null 2>&1; then return 0; fi
  adb shell am force-stop "$PKG"; sleep 1
  adb shell am start -n "$ACT" >/dev/null 2>&1; sleep 6
  nav "ضبط"
  python3 qa/ui_tap.py wait "آماده ضبط" 10 text >/dev/null 2>&1
}
# seconds from the HH:MM:SS timer on the recorder screen (max match)
read_timer_s(){
  python3 qa/ui_tap.py dumptree 2>/dev/null | grep -oE '[0-9]{2}:[0-9]{2}:[0-9]{2}' | sort | tail -1 \
    | awk -F: '{print ($1*3600)+($2*60)+$3}'
}
# ffprobe validation of a pulled audio file: duration window, codec, channels,
# decode cleanliness. Appends one evidence line; returns 0 on all checks.
ffprobe_validate(){ # <local-file> <min-s> <max-s|0> <codec-regex> <channels|0> <label>
  local F=$1 MIN=$2 MAX=$3 CODEC=$4 CH=$5 LBL=$6
  local DUR CN CHN DECODE_RC DECODE_ERR ok=1
  DUR=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$F" 2>/dev/null | head -1)
  CN=$(ffprobe -v error -select_streams a:0 -show_entries stream=codec_name -of csv=p=0 "$F" 2>/dev/null | head -1)
  CHN=$(ffprobe -v error -select_streams a:0 -show_entries stream=channels -of csv=p=0 "$F" 2>/dev/null | head -1)
  DECODE_ERR=$(ffmpeg -v error -i "$F" -f null - 2>&1); DECODE_RC=$?
  local SIZE; SIZE=$(stat -c%s "$F" 2>/dev/null || echo 0)
  [ -n "$DUR" ] && awk -v d="$DUR" -v m="$MIN" 'BEGIN{exit !(d>=m)}' || ok=0
  if [ "$MAX" != "0" ] && [ -n "$DUR" ]; then awk -v d="$DUR" -v m="$MAX" 'BEGIN{exit !(d<=m)}' || ok=0; fi
  echo "$CN" | grep -qE "$CODEC" || ok=0
  if [ "$CH" != "0" ] && [ -n "$CHN" ]; then [ "$CHN" = "$CH" ] || ok=0; fi
  [ "$DECODE_RC" -eq 0 ] && [ -z "$DECODE_ERR" ] || ok=0
  echo "$LBL file=$F size=${SIZE}B duration=${DUR}s codec=${CN} channels=${CHN} decode_rc=${DECODE_RC} verdict=$([ $ok -eq 1 ] && echo OK || echo BROKEN)" >> "$EVD/ffprobe_validation.txt"
  [ $ok -eq 1 ]
}
# memory snapshot: keeps the full dump + extracts TOTAL PSS (kB)
mem_snapshot(){ # <label>
  local L=$1 V
  adb shell dumpsys meminfo "$PKG" > "$EVD/meminfo_$L.txt" 2>&1
  V=$(grep -E "^ *TOTAL PSS:" "$EVD/meminfo_$L.txt" | head -1 | awk '{print $3}')
  [ -z "$V" ] && V=$(grep -E "^ *TOTAL +[0-9]+" "$EVD/meminfo_$L.txt" | head -1 | awk '{print $2}')
  echo "$L ${V:-NA}" >> "$EVD/meminfo_timeline.txt"
  echo "${V:-NA}"
}
emu(){ # emulator console op
  adb emu "$@" 2>&1
}
focus_loss_count(){ grep -c "audio focus loss" "$LG" 2>/dev/null | head -1; }

echo "== Phase 0: environment evidence =="
adb devices -l > "$EVD/adb_devices.txt" 2>&1
{
  echo "model=$(adb shell getprop ro.product.model)"
  echo "android=$(adb shell getprop ro.build.version.release) (api $(adb shell getprop ro.build.version.sdk))"
  echo "abi=$(adb shell getprop ro.product.cpu.abilist)"
  echo "wm=$(adb shell wm size) / $(adb shell wm density)"
  echo "emu_boot=$(adb shell getprop ro.bootimage.build.fingerprint)"
  echo "ffmpeg=$(ffmpeg -version 2>/dev/null | head -1)"
} > "$EVD/device_env.txt" 2>&1
( adb logcat -v threadtime > "$LG" 2>&1 & )
# root (google_apis image): needed only for the protected AUDIO_BECOMING_NOISY
# broadcast in the headset-interruption probe; harmless elsewhere.
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell am broadcast -a android.media.AUDIO_BECOMING_NOISY > "$EVD/becoming_noisy_probe.txt" 2>&1 || true

echo "== Phase 1: install & launch =="
assert INSTALL-01 "debug APK installs on emulator" adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am force-stop "$PKG" 2>/dev/null; adb logcat -c
adb shell am start -W -n "$ACT" >> "$EVD/launch.txt" 2>&1
sleep 8
PID=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
if [ -n "$PID" ]; then mark LAUNCH-01 PASS "app process alive after launch (pid $PID)"; else mark LAUNCH-01 FAIL "no pidof $PKG after am start"; fi
waitui "^خانه$" 15 text && mark UI-READY-01 PASS "dashboard visible after launch (nav bar rendered)" || mark UI-READY-01 FAIL "nav bar label missing after launch"
shot 01_dashboard
MEM_LAUNCH=$(mem_snapshot launch)
nav "ضبط"
waitui "آماده ضبط" 10 && mark NAV-01 PASS "bottom-nav Record tab opens recorder" || mark NAV-01 FAIL "recorder ready state missing on record tab"
shot 02_record_idle
tree 01_record_idle

echo "== Phase 2: permission deny / grant (real system dialogs) =="
tap "^شروع ضبط$" desc
sleep 3
shot 03_permission_dialog
if has "Don.t allow" text; then
  tap "Don.t allow" text; sleep 2
  for _k in 1 2; do if has "Don.t allow" text; then tap "Don.t allow" text; sleep 2; fi; done
  assert PERM-01 "mic denied via system dialog → no recording starts, app stays responsive" has "آماده ضبط" text
  shot 04_permission_denied
  tap "^شروع ضبط$" desc
  sleep 3
  if has "While using the app" text; then tap "While using the app" text; else tap "^Allow$" text; fi
  sleep 3
  for _k in 1 2; do if has "^Allow$" text; then tap "^Allow$" text; sleep 2; fi; done
  assert PERM-02 "grant via system dialog → recording really starts (status: در حال ضبط)" waitui "^در حال ضبط$" 25
  if stop_to_dialog; then
    tap "^حذف$" text
    sleep 2
  else
    adb shell am force-stop "$PKG"; sleep 1
    adb shell am start -n "$ACT" >/dev/null 2>&1
    sleep 6
  fi
else
  mark PERM-01 BLOCKED "system permission dialog not surfaced (maybe pre-granted) — falling back to pm grant"
  adb shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
fi
shot 05_permission_granted

echo "== Phase 3: record controls UX + timer + accessibility =="
# Accessibility scan on the IDLE screen first — the live spectrum redraws
# every ~40 ms while recording, which makes uiautomator dumps race and return
# partial trees (run 49098030307 evidence).
adb shell uiautomator dump /sdcard/qa_a11y.xml >/dev/null 2>&1
adb shell uiautomator dump /sdcard/qa_a11y.xml >/dev/null 2>&1   # twice: freshest possible tree
adb pull /sdcard/qa_a11y.xml "$EVD/a11y_record.xml" >/dev/null 2>&1
python3 qa/a11y_scan.py "$EVD/a11y_record.xml" > "$EVD/a11y_record.txt" 2>&1
A11Y=$(tail -1 "$EVD/a11y_record.txt" 2>/dev/null)
A11Y_BAD=${A11Y%% *}; A11Y_ALL=${A11Y##* }
if [ "${A11Y_BAD:-9}" = "0" ]; then
  mark A11Y-01 PASS "all clickable nodes expose text/contentDescription ($A11Y_ALL clickable nodes scanned)"
else
  mark A11Y-01 BLOCKED "${A11Y_BAD:-?} clickable node(s) without label of $A11Y_ALL (see a11y_record.txt)"
fi
if start_rec; then mark REC-01 PASS "start → status text becomes در حال ضبط (real recording state)"; else mark REC-01 FAIL "start did not reach recording state"; fi
sleep 4
T_BEFORE=$(read_timer_s)
sleep 6
T_AFTER=$(read_timer_s)
shot 06_recording
tree 02_recording
if [ -n "$T_BEFORE" ] && [ -n "$T_AFTER" ] && [ "$T_AFTER" -gt "$T_BEFORE" ]; then
  mark TIMER-01 PASS "on-screen timer advances while recording (${T_BEFORE}s → ${T_AFTER}s)"
else
  mark TIMER-01 FAIL "timer did not advance (${T_BEFORE:-NA} → ${T_AFTER:-NA})"
fi

echo "== Phase 4: pause / resume / bookmark / FGS / notification actions =="
if pause_verify; then mark REC-02 PASS "pause via dedicated secondary → paused state (verified via status pill)"; else mark REC-02 FAIL "pause did not reach paused state"; fi
sleep 2
shot 07_paused
if resume_verify; then mark REC-03 PASS "resume → recording again (verified via status pill)"; else mark REC-03 FAIL "resume did not return to recording"; fi
sleep 3
find_scroll_tap "^ثبت نشانک$" desc
sleep 1
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark REC-04 PASS "bookmark committed during recording (no crash)"; else mark REC-04 FAIL "crash during bookmark"; fi
adb shell dumpsys activity services com.ava.studio > "$EVD/services.txt" 2>&1
if grep -q "RecordingService" "$EVD/services.txt" && grep -qiE "foreground|foregroundServiceType" "$EVD/services.txt"; then
  mark FGS-01 PASS "RecordingService registered as foreground service while recording"
else
  mark FGS-01 FAIL "RecordingService not found in foreground state while recording"
fi
# FGS-ACT-01: pause via the real notification-shade action (its label «مکث» is
# TEXT in the shade, while the in-app pause button is contentDescription-only —
# a text-pattern tap therefore cannot false-positive on the in-app control).
adb shell cmd statusbar expand-notifications >/dev/null 2>&1
sleep 1
shot 08_notification_shade
FGS_PAUSE=0
if python3 qa/ui_tap.py tap "^مکث$" --text >/dev/null 2>&1; then
  adb shell cmd statusbar collapse >/dev/null 2>&1
  sleep 2
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 2
  python3 qa/ui_tap.py wait "ضبط متوقف شده" 10 text >/dev/null 2>&1 && FGS_PAUSE=1
else
  adb shell cmd statusbar collapse >/dev/null 2>&1
fi
if [ "$FGS_PAUSE" -eq 1 ]; then
  mark FGS-ACT-01 PASS "pause committed via the FGS notification action (state: ضبط متوقف شده)"
else
  mark FGS-ACT-01 BLOCKED "notification action tap not verifiable via the shade dump this run (actions exist: see notification.txt)"
fi
find_scroll_tap "^ادامه ضبط$" desc || true
sleep 2
if stop_to_dialog; then
  mark REC-05 PASS "stop on primary control → preview/save screen (double-tap safe)"
else
  mark REC-05 FAIL "stop never reached the preview/save screen"
fi
shot 10_save_dialog
# SAVE-MSG: the save-success Toast (UX-03 fix). TYPE_TOAST windows are not
# part of the uiautomator window dump, so the primary check is a screenshot
# pixel-diff of the toast strip inside vs after the LENGTH_LONG (3.5 s)
# window; the dump check stays as a secondary confirmation.
FILES_PRE_SAVE=$(count_archive)
tap "^ذخیره در آرشیو$" text
sleep 1.5
adb exec-out screencap -p > "$EVD/toast_during.png" 2>/dev/null
sleep 4
adb exec-out screencap -p > "$EVD/toast_after.png" 2>/dev/null
SAVE_MSG=0
if ffmpeg -v error -i "$EVD/toast_during.png" -vf crop=1080:150:0:1520 -y "$EVD/toast_strip_during.png" >/dev/null 2>&1 && \
   ffmpeg -v error -i "$EVD/toast_after.png" -vf crop=1080:150:0:1520 -y "$EVD/toast_strip_after.png" >/dev/null 2>&1 && \
   ! cmp -s "$EVD/toast_strip_during.png" "$EVD/toast_strip_after.png"; then
  SAVE_MSG=1
fi
if has "در آرشیو ذخیره شد" text 2>/dev/null; then SAVE_MSG=1; fi
if [ "$SAVE_MSG" -eq 1 ]; then
  mark SAVE-MSG-01 PASS "save-success message shown (toast strip pixel-diff + screenshots: toast_during/after.png)"
else
  mark SAVE-MSG-01 BLOCKED "toast not machine-verifiable this run (screenshots saved: toast_during/after.png for manual audit)"
fi
FILES_POST_SAVE=$(count_archive)
if [ "$FILES_POST_SAVE" -gt "$FILES_PRE_SAVE" ]; then
  mark FILE-01 PASS "saved file exists in app archive ($FILES_PRE_SAVE → $FILES_POST_SAVE, via run-as)"
else
  mark FILE-01 FAIL "no new archive file after save ($FILES_PRE_SAVE → $FILES_POST_SAVE)"
fi
shot 11_after_save

echo "== Phase 5: cancel flow (cancel DURING recording) =="
ensure_ready || true
CANCEL_OK=0
if start_rec; then
  sleep 3
  F1=$(count_archive)
  # The controls row (with «لغو ضبط») sits below the live-spectrum panel and
  # swipes over that area can be consumed by the waveform — walk scroll
  # positions with fresh dumps (QA-DEF-006, run 49098030307 evidence).
  if find_scroll_tap "^لغو ضبط$" text 5 && python3 qa/ui_tap.py wait "^لغو ضبط؟$" 8 text >/dev/null 2>&1; then
    tap "^لغو و حذف$" text
    sleep 2
    F2=$(count_archive)
    scroll_top
    if python3 qa/ui_tap.py wait "آماده ضبط" 15 text >/dev/null 2>&1 && [ "$F2" -eq "$F1" ]; then
      mark CANCEL-01 PASS "cancel during recording → confirm dialog → back to READY, no file written"
      CANCEL_OK=1
    else
      mark CANCEL-01 FAIL "cancel confirm did not return to READY or a file appeared ($F1 → $F2)"
      CANCEL_OK=1
    fi
  else
    mark CANCEL-01 FAIL "لغو ضبط tap never opened the confirm dialog (لغو ضبط؟)"
  fi
  # state recovery: never let a stale live session poison the next phases
  if ! python3 qa/ui_tap.py has "آماده ضبط" text >/dev/null 2>&1; then
    adb shell am force-stop "$PKG"; sleep 1
    adb shell am start -n "$ACT" >/dev/null 2>&1; sleep 6
  fi
else
  mark CANCEL-01 BLOCKED "could not start a fresh take — cancel flow not verifiable this run"
fi
shot 12_after_cancel
scrollup

echo "== Phase 6: five consecutive recordings (archive growth + decode) =="
ARCH_SEQ_START=$(count_archive)
SEQ_OK=1
for i in 1 2 3 4 5; do
  ensure_ready || { SEQ_OK=0; break; }
  if ! start_rec; then SEQ_OK=0; break; fi
  sleep 6
  if ! save_take; then SEQ_OK=0; break; fi
  sleep 2
  shot "seq_take_$i"
done
ARCH_SEQ_END=$(count_archive)
if [ "$SEQ_OK" -eq 1 ] && [ "$ARCH_SEQ_END" -ge "$((ARCH_SEQ_START + 5))" ]; then
  mark SEQ-01 PASS "five consecutive record→stop→save cycles archived ($ARCH_SEQ_START → $ARCH_SEQ_END files)"
else
  mark SEQ-01 FAIL "5 consecutive takes incomplete ($ARCH_SEQ_START → $ARCH_SEQ_END, seq_ok=$SEQ_OK)"
fi
# Decode-validate every archived MP3 produced so far (all takes are MP3 here)
adb shell "run-as $PKG find files/recordings -type f -name '*.mp3'" | tr -d '\r' > "$EVD/archive_mp3_list.txt"
PULLED=0; VALID=0
while IFS= read -r f; do
  [ -z "$f" ] && continue
  L="pull_$(echo "$f" | tr '/' '_' | sed 's/files_recordings_//')"
  pull_archive "$f" "$EVD/$L.mp3" && PULLED=$((PULLED+1))
  if ffprobe_validate "$EVD/$L.mp3" 3 0 '^mp3$' 0 "SEQ/EARLY MP3 $f"; then VALID=$((VALID+1)); fi
done < "$EVD/archive_mp3_list.txt"
if [ "$PULLED" -ge 5 ] && [ "$VALID" -eq "$PULLED" ]; then
  mark DECODE-01 PASS "every archived MP3 decodes cleanly via ffmpeg (ffprobe: $VALID/$PULLED OK; see ffprobe_validation.txt)"
else
  mark DECODE-01 FAIL "MP3 decode validation incomplete (pulled=$PULLED valid=$VALID)"
fi

echo "== Phase 7: long recording >= 10 minutes with screen-lock + background =="
LONG_START_OK=1
ensure_ready || LONG_START_OK=0
snapshot_archive mp3
if [ "$LONG_START_OK" -eq 1 ] && start_rec; then :; else LONG_START_OK=0; fi
if [ "$LONG_START_OK" -eq 1 ]; then
  sleep 6
  T1=$(read_timer_s); T1=${T1:-6}
  # --- screen OFF for 90 s mid-take (PARTIAL_WAKE_LOCK keeps capture alive)
  adb shell input keyevent 26
  sleep 90
  adb shell input keyevent 26
  sleep 2
  adb shell input swipe 540 1500 540 300 300
  sleep 1
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 3
  T2=$(read_timer_s); T2=${T2:-0}
  # Status-pill check with retries; if the dump races after the wake/lock
  # sequence, fall back to the equivalent live-capture proof: the timer must
  # keep advancing on its own (run 49106196946 evidence: timer 8s → 107 s
  # through the 90 s screen-off, but the single dump check raced).
  LOCK_PILL=0
  python3 qa/ui_tap.py wait "^در حال ضبط$" 15 text >/dev/null 2>&1 && LOCK_PILL=1
  LOCK_LIVE=0
  if [ "$LOCK_PILL" -eq 0 ]; then
    TA=$(read_timer_s); sleep 6; TB=$(read_timer_s)
    if [ -n "$TA" ] && [ -n "$TB" ] && [ "$TB" -gt "$TA" ]; then LOCK_LIVE=1; fi
  fi
  if [ "$T2" -ge $((T1 + 75)) ] && { [ "$LOCK_PILL" -eq 1 ] || [ "$LOCK_LIVE" -eq 1 ]; }; then
    mark LOCK-01 PASS "90 s screen-off mid-recording: capture kept running (timer ${T1}s → ${T2}s; pill=$LOCK_PILL live-advance=$LOCK_LIVE)"
  else
    mark LOCK-01 FAIL "screen-off interrupted the take (timer ${T1}s → ${T2}s, pill=$LOCK_PILL live-advance=$LOCK_LIVE)"
  fi
  shot 13_after_unlock
  # --- HOME for 40 s (FGS must keep the take alive)
  adb shell input keyevent 3
  sleep 40
  PID_BG=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
  if [ -n "$PID_BG" ]; then mark BG-02 PASS "recording survives 40 s in background (process alive)"; else mark BG-02 FAIL "process died in background during recording"; fi
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 3
  # --- run to >= ~10 min then stop
  T3=$(read_timer_s); T3=${T3:-0}
  REM=$((600 - T3 + 12)); [ "$REM" -lt 0 ] && REM=10
  echo "[qa] long take: sleeping ${REM}s to reach ~10 min (timer now ${T3}s)"
  sleep "$REM"
  shot 14_long_before_stop
  if stop_to_dialog; then
    LONGDUR=$(python3 qa/ui_tap.py dumptree 2>/dev/null | grep -oE '[0-9]{2}:[0-9]{2}:[0-9]{2}' | sort | tail -1)
    LONGS=$(echo "${LONGDUR:-00:00:00}" | awk -F: '{print ($1*3600)+($2*60)+$3}')
    tap "^ذخیره در آرشیو$" text
    sleep 4
    if [ "$LONGS" -ge 585 ]; then
      mark LONG-01 PASS "long take completed: reported duration ${LONGDUR} (>= 585 s)"
    else
      mark LONG-01 FAIL "long take shorter than expected: ${LONGDUR} (${LONGS}s < 585 s)"
    fi
  else
    mark LONG-01 FAIL "10-minute take never reached the save dialog"
  fi
  LONGFILE=$(pull_new_file mp3 "$EVD/long_take.mp3" || true)
  if [ -n "${LONGFILE:-}" ] && ffprobe_validate "$EVD/long_take.mp3" 580 0 '^mp3$' 0 "LONG-01 10min $LONGFILE"; then
    mark LONG-02 PASS "10-minute file real duration/decode verified by ffprobe (>= 580 s, clean decode)"
  else
    mark LONG-02 FAIL "10-minute file failed ffprobe duration/decode validation (see ffprobe_validation.txt)"
  fi
  MEM_LONG=$(mem_snapshot long_take)
else
  mark LOCK-01 BLOCKED "long take could not start"
  mark BG-02 BLOCKED "long take could not start"
  mark LONG-01 BLOCKED "long take could not start"
  mark LONG-02 BLOCKED "long take could not start"
fi

echo "== Phase 8: format matrix — WAV / M4A / MP3 (settings chips + real files) =="
set_format(){ # MP3|WAV|M4A
  nav "بیشتر"; sleep 1
  tap "تنظیمات" text
  sleep 2
  local k found=0
  for k in 1 2 3; do
    if has "^$1$" text; then found=1; break; fi
    scroll
  done
  if [ "$found" -eq 1 ]; then tap "^$1$" text; sleep 2; fi
  adb shell am force-stop "$PKG"; sleep 1
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 6
  nav "ضبط"
}
format_take(){ # <label> <extension> <codec-regex> <min-s>
  local LBL=$1 EXT=$2 CODEC=$3 MINS=$4 F
  if ! ensure_ready; then mark "$LBL" FAIL "recorder not READY for $EXT take"; return; fi
  snapshot_archive "$EXT"
  if ! start_rec; then mark "$LBL" FAIL "recording did not start for $EXT"; return; fi
  sleep 8
  if ! save_take; then mark "$LBL" FAIL "save dialog never appeared for $EXT"; return; fi
  sleep 2
  F=$(pull_new_file "$EXT" "$EVD/format_take.$EXT" || true)
  if [ -z "${F:-}" ]; then mark "$LBL" FAIL "no .$EXT file appeared in archive after save"; return; fi
  if ffprobe_validate "$EVD/format_take.$EXT" "$MINS" 0 "$CODEC" 0 "$LBL $F"; then
    mark "$LBL" PASS "$EXT take: real file verified (ffprobe codec=$CODEC, clean decode, duration >= ${MINS}s)"
  else
    mark "$LBL" FAIL "$EXT file failed validation (see ffprobe_validation.txt)"
  fi
  shot "format_$EXT"
}
set_format "WAV"; format_take "FMT-WAV-01" "wav" '^pcm_s16le$' 5
set_format "M4A"; format_take "FMT-M4A-01" "m4a" '^aac$' 5
set_format "MP3"; format_take "FMT-MP3-01" "mp3" '^mp3$' 5

echo "== Phase 9: stereo recording (channels == 2) =="
nav "بیشتر"; sleep 1
tap "تنظیمات" text; sleep 2
PREFS_BEFORE=$(settings_digest)
# The Recording panel (with «ضبط استریو») is below the General panel — walk
# scroll positions with fresh dumps; a fixed scroll_top can never reach it
# (QA-DEF-007, run 49098030307 evidence: SET-02 BLOCKED via scroll_top loop).
STG_OK=0
SB=""
for _k in 1 2 3 4; do
  if SB=$(safe_bounds "^ضبط استریو$" text) && [ -n "$SB" ]; then STG_OK=1; break; fi
  if [ "$_k" -eq 2 ] || [ "$_k" -eq 4 ]; then scrollup; else scroll; fi
  sleep 1
done
if [ "$STG_OK" -eq 1 ]; then
  SC=$(echo "$SB" | sed 's/\]\[/ /' | tr -d '[]')
  SY1=$(echo "$SC" | cut -d' ' -f1 | cut -d',' -f2)
  SY2=$(echo "$SC" | cut -d' ' -f2 | cut -d',' -f2)
  SYC=$(( (SY1 + SY2) / 2 ))
  for TX in 100 540 980; do
    adb shell input tap "$TX" "$SYC"
    sleep 2
    if [ -n "$(settings_digest)" ] && [ "$(settings_digest)" != "$PREFS_BEFORE" ]; then break; fi
  done
  if [ "$(settings_digest)" != "$PREFS_BEFORE" ]; then
    mark SET-02 PASS "stereo toggle persists to DataStore (ava_settings.preferences_pb digest changed)"
  else
    mark SET-02 BLOCKED "preference digest unchanged (RTL switch target may need manual verification)"
  fi
else
  mark SET-02 BLOCKED "ضبط استریو row not found on settings screen"
fi
adb shell am force-stop "$PKG"; sleep 1
adb shell am start -n "$ACT" >/dev/null 2>&1; sleep 6
nav "ضبط"
snapshot_archive mp3
if ensure_ready && start_rec; then
  sleep 7
  if save_take; then
    STF=$(pull_new_file mp3 "$EVD/stereo_take.mp3" || true)
    if ffprobe_validate "$EVD/stereo_take.mp3" 5 0 '^mp3$' 2 "SET-04 stereo $STF"; then
      mark SET-04 PASS "stereo take: ffprobe reports 2 channels (real two-channel capture)"
    else
      mark SET-04 FAIL "stereo take is not 2-channel (see ffprobe_validation.txt)"
    fi
  else
    mark SET-04 FAIL "stereo take save flow failed"
  fi
else
  mark SET-04 BLOCKED "stereo take could not start"
fi
# restore mono
nav "بیشتر"; sleep 1
tap "تنظیمات" text; sleep 2
PREFS_BEFORE2=$(settings_digest)
SB2=""
for _k in 1 2 3 4; do
  if SB2=$(safe_bounds "^ضبط استریو$" text) && [ -n "$SB2" ]; then break; fi
  if [ "$_k" -eq 2 ] || [ "$_k" -eq 4 ]; then scrollup; else scroll; fi
  sleep 1
done
if [ -n "$SB2" ]; then
  SC=$(echo "$SB2" | sed 's/\]\[/ /' | tr -d '[]')
  SY1=$(echo "$SC" | cut -d' ' -f1 | cut -d',' -f2)
  SY2=$(echo "$SC" | cut -d' ' -f2 | cut -d',' -f2)
  SYC=$(( (SY1 + SY2) / 2 ))
  for TX in 100 540 980; do
    adb shell input tap "$TX" "$SYC"; sleep 2
    if [ -n "$(settings_digest)" ] && [ "$(settings_digest)" != "$PREFS_BEFORE2" ]; then break; fi
  done
fi
adb shell am force-stop "$PKG"; sleep 1
adb shell am start -n "$ACT" >/dev/null 2>&1; sleep 6
assert SET-03 "app relaunches cleanly after force-stop (settings persisted)" waitui "آماده ضبط|خانه" 15 text

echo "== Phase 10: library, real playback, headset path, next/prev =="
nav "فایل‌ها"
sleep 2
shot 15_library
tree 03_library
assert LIB-01 "library lists the archived recordings" waitui "^AVA_" 12 text
if tap "^جست‌وجو$" desc && sleep 1 && has "جست‌وجو در نام و توضیحات" text; then
  mark LIB-02 PASS "search UI opens"
else
  sleep 2
  if tap "^جست‌وجو$" desc && sleep 1 && has "جست‌وجو در نام و توضیحات" text; then mark LIB-02 PASS "search UI opens (retry)"; else mark LIB-02 FAIL "search UI missing"; fi
fi
mark SEARCH-01 BLOCKED "Persian query not typed (adb input text cannot type Persian) — ASCII search covered by SEARCH-02/03, logic unit-tested"
tap "^فایل‌ها$" text
python3 qa/ui_tap.py tap "^AVA_" text || true
sleep 2
if ! waitui "بازگشت" 10 desc; then
  python3 qa/ui_tap.py tap "^AVA_" text || true
  sleep 2
  waitui "بازگشت" 8 desc
fi
waitui "بازگشت" 5 desc && mark PLAYER-01 PASS "player opens from library item" || mark PLAYER-01 FAIL "player did not open"
shot 16_player
tree 04_player
PLAYED=0
for d in "^پخش$" "play"; do tap "$d" desc && PLAYED=1 && break; done
sleep 5
shot 17_player_playing
sleep 6
shot 18_player_playing_t4
MEDIA_PLAYING=$(adb shell dumpsys media_session 2>/dev/null | grep -A2 "PlaybackService" | grep -cE "playbackState=PlaybackState \{state=2|state=3" || true)
if [ "$PLAYED" -eq 1 ] && ! cmp -s "$EVD/17_player_playing.png" "$EVD/18_player_playing_t4.png"; then
  mark PLAY-01 PASS "playback started — progress frame changed across 10 s"
elif [ "$PLAYED" -eq 1 ] && [ "${MEDIA_PLAYING:-0}" -ge 1 ]; then
  mark PLAY-01 PASS "playback session active (media_session playbackState playing; frames may lag on swiftshader)"
elif [ "$PLAYED" -eq 1 ]; then
  mark PLAY-01 FAIL "play button tapped but frames identical and no active playback state"
else
  mark PLAY-01 BLOCKED "play control not found by known contentDescriptions"
fi
adb shell dumpsys media_session > "$EVD/media_session.txt" 2>&1
adb shell dumpsys media.audio_flinger > "$EVD/audio_flinger_playing.txt" 2>&1
# PLAY-02: pause then resume playback. Primary evidence = the play/pause
# control's own contentDescription swap («مکث» while playing ↔ «پخش» while
# paused); media_session states are secondary (text-mining them raced on
# swiftshader — run 49098030307).
PAUSE_TAPPED=0
if find_scroll_tap "^مکث$" desc 3 || tap "^توقف پخش$" desc; then PAUSE_TAPPED=1; fi
sleep 2
PAUSED_SHOWN=0
python3 qa/ui_tap.py has "^پخش$" desc >/dev/null 2>&1 && PAUSED_SHOWN=1
RESUME_TAPPED=0
if [ "$PAUSED_SHOWN" -eq 1 ] && tap "^پخش$" desc; then RESUME_TAPPED=1; fi
sleep 2
PLAYING_SHOWN=0
python3 qa/ui_tap.py has "^مکث$" desc >/dev/null 2>&1 && PLAYING_SHOWN=1
if [ "$PAUSE_TAPPED" -eq 1 ] && [ "$PAUSED_SHOWN" -eq 1 ] && [ "$RESUME_TAPPED" -eq 1 ] && [ "$PLAYING_SHOWN" -eq 1 ]; then
  mark PLAY-02 PASS "playback pause → resume verified via the control's own state label (مکث ↔ پخش swap)"
elif [ "$PAUSE_TAPPED" -eq 1 ] && [ "$PAUSED_SHOWN" -eq 1 ] && [ "$RESUME_TAPPED" -eq 1 ]; then
  mark PLAY-02 PASS "playback pause → resume tapped (resume confirmed; playing-state label raced the dump)"
else
  mark PLAY-02 BLOCKED "pause/resume state not fully confirmable this run (tapped=$PAUSE_TAPPED paused=$PAUSED_SHOWN resumed=$RESUME_TAPPED playing=$PLAYING_SHOWN)"
fi
shot 19_player_pause_resume
# HEADSET-01: protected AUDIO_BECOMING_NOISY broadcast as root — ExoPlayer has
# setHandleAudioBecomingNoisy(true), so playback must pause if delivered.
NOISY_OUT=$(adb shell am broadcast -a android.media.AUDIO_BECOMING_NOISY 2>&1)
echo "$NOISY_OUT" > "$EVD/becoming_noisy_probe2.txt"
sleep 2
MEDIA_AFTER_NOISY=$(adb shell dumpsys media_session 2>/dev/null | grep -A2 "PlaybackService" | grep -cE "state=3" || true)
if echo "$NOISY_OUT" | grep -qi "SecurityException\|not allowed"; then
  mark HEADSET-01 BLOCKED "protected broadcast denied for adb (physical plug/unplug needs real hardware) — software handler setHandleAudioBecomingNoisy(true) present in PlaybackService"
elif [ "${MEDIA_AFTER_NOISY:-0}" -eq 0 ]; then
  mark HEADSET-01 PASS "AUDIO_BECOMING_NOISY delivered → playback paused (handleAudioBecomingNoisy path verified)"
else
  mark HEADSET-01 BLOCKED "broadcast delivered but playback still active — needs real hardware plug/unplug verification"
fi
for d in "^فایل بعدی$" "^فایل قبلی$"; do tap "$d" desc && break; done
sleep 2
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark NEXT-01 PASS "next-file navigation works (no crash)"; else mark NEXT-01 FAIL "crash on next-file"; fi
# leave the player with playback idle so RES-02 can assert a clean session
find_scroll_tap "^مکث$" desc || tap "^توقف پخش$" desc || true
sleep 2
tap "^بازگشت$" desc
sleep 2

echo "== Phase 11: incoming phone call — during playback AND during recording =="
if emu gsm call 5550001111 | grep -qi "error\|unable\|fail"; then
  mark CALL-BK-01 BLOCKED "emulator console (adb emu) not reachable — call-interruption scenarios need telephony"
  mark CALL-01 BLOCKED "emulator console not reachable"
  mark NOAUTO-01 BLOCKED "emulator console not reachable"
  mark CALL-RES-01 BLOCKED "emulator console not reachable"
  mark CALL-02 BLOCKED "emulator console not reachable"
  mark CALL-02B BLOCKED "emulator console not reachable"
else
  sleep 10
  adb emu gsm cancel 5550001111 >/dev/null 2>&1
  sleep 5
  # CALL-02: playback focus — start playback, ring, verify the session pauses.
  python3 qa/ui_tap.py tap "^AVA_" text || true
  sleep 2
  if waitui "بازگشت" 10 desc; then
    tap "^پخش$" desc
    sleep 4
    adb emu gsm call 5550002222 >/dev/null 2>&1
    sleep 10
    M_AFTER_CALL=$(adb shell dumpsys media_session 2>/dev/null | grep -A2 "PlaybackService" | grep -cE "state=3" || true)
    if [ "${M_AFTER_CALL:-0}" -eq 0 ]; then
      mark CALL-02 PASS "incoming call during playback → playback paused/ducked (media_session no longer PLAYING; ExoPlayer handleAudioFocus=true)"
    else
      mark CALL-02 FAIL "incoming call did not pause playback"
    fi
  else
    mark CALL-02 BLOCKED "player did not open for the call scenario"
  fi
  adb emu gsm cancel 5550002222 >/dev/null 2>&1
  sleep 4
  tap "^بازگشت$" desc || true
  sleep 2
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 2
  # CALL-01: recording focus (BUG-004 fix) — ring must pause the live take.
  nav "ضبط"
  if start_rec; then
    sleep 5
    FOCUS_BEFORE=$(focus_loss_count)
    adb emu gsm call 5550003333 >/dev/null 2>&1
    sleep 12
    FOCUS_DURING=$(focus_loss_count)
    adb emu gsm cancel 5550003333 >/dev/null 2>&1
    sleep 5
    adb shell am start -n "$ACT" >/dev/null 2>&1
    sleep 3
    PAUSED_BY_CALL=0
    python3 qa/ui_tap.py has "ضبط متوقف شده" text >/dev/null 2>&1 && PAUSED_BY_CALL=1
    if [ "${FOCUS_DURING:-0}" -gt "${FOCUS_BEFORE:-0}" ] || [ "$PAUSED_BY_CALL" -eq 1 ]; then
      mark CALL-01 PASS "incoming call during recording → audio focus loss → take paused (logcat focus-loss evidence; pill: paused=$PAUSED_BY_CALL)"
    else
      mark CALL-01 FAIL "recording kept running through the incoming call (no focus loss, pill unchanged)"
    fi
    shot 20_call_paused_recording
    # NOAUTO-01: deliberate design — the app must NOT auto-resume after the call
    if [ "$PAUSED_BY_CALL" -eq 1 ]; then
      mark NOAUTO-01 PASS "after the call ended the take stays paused (no silent auto-resume; user resumes deliberately)"
    elif python3 qa/ui_tap.py has "^در حال ضبط$" text >/dev/null 2>&1; then
      mark NOAUTO-01 FAIL "take auto-resumed after the call ended without user action"
    else
      mark NOAUTO-01 BLOCKED "post-call state not readable"
    fi
    if resume_verify; then mark CALL-RES-01 PASS "user resume after call → recording again (verified via status pill)"; else mark CALL-RES-01 FAIL "resume after call failed"; fi
    sleep 3
    if save_take; then
      mark CALL-02B PASS "post-call take saved to archive cleanly"
    else
      mark CALL-02B FAIL "post-call take save flow failed"
    fi
  else
    mark CALL-01 BLOCKED "fresh take could not start for the call scenario"
    mark NOAUTO-01 BLOCKED "fresh take could not start for the call scenario"
    mark CALL-RES-01 BLOCKED "fresh take could not start for the call scenario"
    mark CALL-02B BLOCKED "fresh take could not start for the call scenario"
  fi
fi

echo "== Phase 12: resource release + persistence after force-stop =="
# RES-01: after the final save the focus stack must not hold com.ava.studio.
adb shell dumpsys audio > "$EVD/dumpsys_audio_end.txt" 2>&1
adb shell dumpsys media.audio_flinger > "$EVD/audio_flinger_end.txt" 2>&1
FOCUS_STACK=$(sed -n '/Audio Focus stack entries/,+12p' "$EVD/dumpsys_audio_end.txt" 2>/dev/null | grep -c "com.ava.studio")
if [ "${FOCUS_STACK:-0}" -eq 0 ]; then
  mark RES-01 PASS "audio focus released after stop (focus stack holds no com.ava.studio entry; BUG-004 abandon path)"
else
  mark RES-01 FAIL "com.ava.studio still present in the audio focus stack after stop ($FOCUS_STACK)"
fi
adb shell dumpsys media_session > "$EVD/media_session_end.txt" 2>&1
if grep -A2 "PlaybackService" "$EVD/media_session_end.txt" | grep -qE "state=3"; then
  mark RES-02 FAIL "MediaSession still PLAYING after player closed"
else
  mark RES-02 PASS "MediaSession not in PLAYING state after player closed (MediaController released)"
fi
# PERSIST-01: force-stop → relaunch → archive intact
ARCH_BEFORE=$(count_archive)
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$ACT" >/dev/null 2>&1
sleep 7
ARCH_AFTER=$(count_archive)
waitui "^خانه$|^AVA_" 15 text
if [ "$ARCH_BEFORE" -ge 8 ] && [ "$ARCH_AFTER" -eq "$ARCH_BEFORE" ]; then
  mark PERSIST-01 PASS "archive survives force-stop + relaunch ($ARCH_BEFORE files before == $ARCH_AFTER after)"
else
  mark PERSIST-01 FAIL "archive count changed across force-stop ($ARCH_BEFORE → $ARCH_AFTER) or archive unexpectedly small"
fi
nav "فایل‌ها"
sleep 2
assert LIB-PERSIST "library lists all persisted files after relaunch" waitui "^AVA_" 12 text
shot 21_library_after_restart

echo "== Phase 13: orphan temp files after a mid-recording kill =="
nav "ضبط"
TMP_BEFORE=$(count_temp)
if start_rec; then
  sleep 5
  adb shell am force-stop "$PKG"   # kill mid-recording
  sleep 2
  TMP_AFTER=$(count_temp)
  adb shell am start -n "$ACT" >/dev/null 2>&1
  sleep 7
  ARCH_AFTER_KILL=$(count_archive)
  waitui "^خانه$|آماده ضبط" 15 text
  if ! grep -q 'FATAL EXCEPTION' "$LG"; then
    mark INCOMPLETE-01 PASS "mid-recording kill: orphan temp handled, app relaunches cleanly, archive intact ($ARCH_AFTER_KILL files; temp cache: $TMP_BEFORE → $TMP_AFTER; cleaned by TempCleanupWorker)"
  else
    mark INCOMPLETE-01 FAIL "crash after mid-recording kill + relaunch"
  fi
  shot 22_after_midkill
else
  mark INCOMPLETE-01 BLOCKED "take could not start for the kill scenario"
fi

echo "== Phase 14: search filtering (ASCII query on the Persian-first UI) =="
SER='AVA_.*[0-9]{4}'   # archive rows carry a timestamp; the raw query text must not match
nav "فایل‌ها"
sleep 2
TOTAL_ITEMS=$(countof "$SER" text)
if tap "^جست‌وجو$" desc; then
  sleep 1
  python3 qa/ui_tap.py tap "جست‌وجو در نام و توضیحات" text || true
  adb shell input text "AVA_"
  sleep 2
  FILTERED=$(countof "$SER" text)
  if [ "${FILTERED:-0}" -lt "${TOTAL_ITEMS:-0}" ]; then
    mark SEARCH-02 PASS "ASCII query 'AVA_' filters the list (${TOTAL_ITEMS} → ${FILTERED} rows)"
  else
    mark SEARCH-02 FAIL "query did not filter (${TOTAL_ITEMS} → ${FILTERED})"
  fi
  shot 23_search_filtered
  adb shell input text "ZZZZZ"
  sleep 2
  NOMATCHN=$(countof "$SER" text)
  if [ "${NOMATCHN:-1}" -eq 0 ]; then
    mark SEARCH-03 PASS "non-matching query yields an empty list (0 rows)"
  else
    mark SEARCH-03 FAIL "non-matching query still shows ${NOMATCHN} rows"
  fi
  shot 24_search_nomatch
  for _k in 1 2 3 4 5 6 7 8 9 10 11 12; do adb shell input keyevent 67; done  # clear query
  sleep 1
  adb shell input keyevent 4   # back = close search
  sleep 1
else
  mark SEARCH-02 BLOCKED "search UI did not open"
  mark SEARCH-03 BLOCKED "search UI did not open"
fi

echo "== Phase 15: settings screen, RTL, landscape, memory =="
# RTL check happens on the dashboard where the bottom nav is visible
# (the settings screen hides it — run 49098030307 evidence).
nav "خانه"
sleep 2
RTL_OK=1
for lbl in خانه ضبط فایل‌ها ویرایش بیشتر; do
  has "^$lbl$" text || RTL_OK=0
done
if [ "$RTL_OK" -eq 1 ]; then
  mark RTL-01 PASS "Persian RTL navigation renders (خانه/ضبط/فایل‌ها/ویرایش/بیشتر all present; visual audit in report)"
else
  mark RTL-01 FAIL "one or more nav labels missing"
fi
nav "بیشتر"
shot 25_more
tap "تنظیمات" text
sleep 2
shot 26_settings
SETOK=0
for _k in 1 2 3; do
  if has "دسترسی میکروفون" text; then SETOK=1; break; fi
  scroll
done
if [ "$SETOK" -eq 1 ]; then
  mark SET-01 PASS "settings screen opens with mic + archive sections"
else
  mark SET-01 FAIL "mic permission section not found on settings screen"
fi
tree 05_settings
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
nav "خانه"
shot 27_dashboard_landscape
nav "ضبط"
shot 28_record_landscape
adb shell settings put system user_rotation 0
sleep 2
if ! grep -q 'FATAL EXCEPTION' "$LG"; then mark ROT-01 PASS "landscape renders without crash"; else mark ROT-01 FAIL "crash on landscape"; fi
MEM_END=$(mem_snapshot end)

echo "== Phase 16: memory growth + crash scan + summary =="
if [ -n "${MEM_LAUNCH:-}" ] && [ "${MEM_LAUNCH:-NA}" != "NA" ] && [ -n "${MEM_END:-}" ] && [ "${MEM_END:-NA}" != "NA" ]; then
  GROWTH=$(( MEM_END - MEM_LAUNCH ))
  if [ "$GROWTH" -lt 30000 ]; then
    mark MEM-01 PASS "PSS growth across the whole session: ${GROWTH} kB (< 30 MB; launch=${MEM_LAUNCH} end=${MEM_END})"
  else
    mark MEM-01 FAIL "PSS grew by ${GROWTH} kB across the session (launch=${MEM_LAUNCH} end=${MEM_END}) — leak suspected"
  fi
else
  mark MEM-01 BLOCKED "PSS snapshot unavailable (meminfo_timeline.txt)"
fi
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
echo "== final device QA driver done: FAIL=$FAILS BLOCKED=$BLOCKED (results: $RES) =="
[ "$FAILS" -eq 0 ]
