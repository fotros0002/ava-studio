#!/usr/bin/env bash
# AVA Studio — editor-crash reproduction (diagnostic for redesign bug #6).
# Runs on the RELEASED build (base branch): record one take, archive it, then
# open ویرایش exactly like a user tapping it. Captures pid state + stacktrace.
set -u
cd "$(dirname "$0")/.."
PKG=com.ava.studio
ACT="$PKG/.MainActivity"
EVD=app/build/crash-repro
mkdir -p "$EVD"
LG="$EVD/logcat_full.txt"

tap(){ python3 qa/ui_tap.py tap "$1" ${2:+--$2}; }
has(){ python3 qa/ui_tap.py has "$1" ${2:+--$2}; }
waitui(){ python3 qa/ui_tap.py wait "$1" ${2:-15} ${3:+--$3}; }
shot(){ adb exec-out screencap -p > "$EVD/$1.png" 2>/dev/null; }

( adb logcat -v threadtime > "$LG" 2>&1 & )
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n "$ACT" >> "$EVD/launch.txt" 2>&1
sleep 8
shot before_01_old_main
echo "launched pid=$(adb shell pidof $PKG | tr -d '\r' | xargs)" >> "$EVD/result.txt"

# --- create one archived recording (crash needs a non-empty archive) ---
tap "^ضبط$" text 2>/dev/null || adb shell input tap 930 2210 || true
sleep 2
tap "^شروع ضبط$" desc || true
sleep 3
shot before_02_permission
adb shell pm grant $PKG android.permission.RECORD_AUDIO 2>/dev/null || true
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
if ! waitui "^در حال ضبط$" 10 text >/dev/null 2>&1; then
  tap "^شروع ضبط$" desc || true
  waitui "^در حال ضبط$" 15 text >/dev/null 2>&1 || true
fi
sleep 12
shot before_03_recording
# Old UI: the transport row sits below the spectrum/waveform panels — scroll it
# into view first, then tap the real stop button (the orb tap is unreliable on
# this build; see stop_to_dialog in the prior QA driver).
for k in 1 2 3 4; do
  if tap "^توقف ضبط و ذخیره$" desc; then
    if waitui "ذخیره در آرشیو" 8 >/dev/null 2>&1; then break; fi
  fi
  adb shell input swipe 540 1400 540 500 400
  sleep 1
done
waitui "ذخیره در آرشیو" 8 >/dev/null 2>&1 || true
tap "^ذخیره در آرشیو$" text || true
sleep 4
shot before_04_saved
echo "archive_files=$(adb shell "run-as $PKG find files/recordings -type f" 2>/dev/null | grep -c .)" >> "$EVD/result.txt"

# === THE REPRODUCTION: open ویرایش from the bottom menu ===
adb logcat -c
tap "^ویرایش$" text || true
sleep 8
shot before_05_editor_attempt
PID=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
echo "pid_after_editor_tap=$PID" | tee -a "$EVD/result.txt"
if [ -z "$PID" ]; then
  echo "CRASH REPRODUCED: process died after opening ویرایش" | tee -a "$EVD/result.txt"
else
  sleep 15
  PID2=$(adb shell pidof "$PKG" | tr -d '\r' | xargs)
  echo "pid_after_30s=$PID2" | tee -a "$EVD/result.txt"
  if [ -z "$PID2" ]; then
    echo "CRASH REPRODUCED (late): process died while in ویرایش" | tee -a "$EVD/result.txt"
  else
    if has "عملیات ویرایش" text || has "یک فایل برای ویرایش انتخاب کنید" text; then
      echo "NO CRASH — editor rendered and stayed alive" | tee -a "$EVD/result.txt"
    else
      echo "NO CRASH — editor alive but expected content not verified" | tee -a "$EVD/result.txt"
    fi
    shot before_06_editor_alive
  fi
fi

grep -E "FATAL EXCEPTION|ANR in com.ava.studio|E AndroidRuntime" "$LG" \
  | tail -40 > "$EVD/crash_grep.txt" || true
awk '/FATAL EXCEPTION/{f=1} f{print} f&&/^ *at /{c++} f&&c>40{exit}' "$LG" \
  > "$EVD/fatal_stacktrace.txt" || true
tail -300 "$LG" > "$EVD/logcat_tail.txt" || true
echo "--- result ---"
cat "$EVD/result.txt"
exit 0
