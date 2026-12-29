#!/usr/bin/env bash
# CI E2E emulator script (Issue #7 I).
#
# NOTE: reactivecircus/android-emulator-runner executes the `script:` block
# LINE BY LINE (each line as its own `sh -c`), so multi-line if/then/fi and
# multi-command control flow must live in a committed file like this one,
# invoked as a single command.
#
# Steps:
#  1. push the downloaded Voice.zip audio (if any) to /sdcard/Download —
#     readable by the app once READ_EXTERNAL_STORAGE is granted
#  2. INSTALL the app + test APK manually and run the tests with
#     `am instrument` — `connectedDebugAndroidTest` would UNINSTALL both
#     APKs when it finishes and wipe every report we want to pull
#  3. pull both E2E reports with layered fallbacks (MediaStore / internal
#     cat / run-as / external mirror / logcat), never silently empty
set -u
code=0

adb root || true
adb wait-for-device

# World-writable report dir on /data (kept as an additional mirror location;
# SELinux usually blocks app writes here, other layers cover it).
adb shell mkdir -p /data/local/tmp/ava_e2e_out
adb shell chmod 777 /data/local/tmp/ava_e2e_out

# Real Voice.zip audio (when downloaded by the earlier workflow step):
# /sdcard/Download is world-readable and the app holds READ_EXTERNAL_STORAGE.
if [ -d /tmp/ava_e2e ] && [ -n "$(ls -A /tmp/ava_e2e 2>/dev/null)" ]; then
  adb shell mkdir -p /sdcard/Download/ava_e2e
  adb push /tmp/ava_e2e/. /sdcard/Download/ava_e2e/
  adb shell chmod -R 644 /sdcard/Download/ava_e2e
fi

# Install WITHOUT running/uninstalling, grant storage read for fixtures.
./gradlew --no-daemon installDebug installDebugAndroidTest > install.log 2>&1 || code=$?
if [ $code -ne 0 ]; then
  tail -n 40 install.log
  exit $code
fi
adb shell pm grant com.ava.studio android.permission.READ_EXTERNAL_STORAGE 2>/dev/null || true

# Run the instrumented tests directly — no automatic uninstall afterwards.
adb shell am instrument -w com.ava.studio.test/androidx.test.runner.AndroidJUnitRunner \
  > instrumentation.log 2>&1 || code=$?
tail -n 40 instrumentation.log
if grep -q "^FAILURES" instrumentation.log; then
  code=1
fi

mkdir -p e2e-out

# Layered pull of the on-device E2E reports. Nothing is uninstalled here, so
# the app-internal copies exist; the other layers cover root/run-as quirks.
for name in transcription_report real_voice_report live_stream_report; do
  case "$name" in
    transcription_report) STORE="ava_e2e_transcription_report.json"; GREP="E2E_REPORT_JSON";;
    real_voice_report)    STORE="ava_e2e_real_voice_report.json";    GREP="REAL_VOICE_REPORT_JSON";;
    live_stream_report)   STORE="ava_live_stream_report.json";       GREP="E2E_LIVE_JSON";;
  esac
  # 1. app-internal file (root cat — run-as fails on root adbd images)
  INT=/data/data/com.ava.studio/files/e2e_out/$name.json
  adb exec-out cat "$INT" > "e2e-out/$name.json" 2>/dev/null || true
  if [ ! -s "e2e-out/$name.json" ]; then
    # 2. run-as (debuggable app, non-root adbd)
    adb shell run-as com.ava.studio cat "files/e2e_out/$name.json" > "e2e-out/$name.json" 2>/dev/null || true
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    # 3. MediaStore /sdcard/Download copy written by the test
    adb pull "/sdcard/Download/$STORE" "e2e-out/$name.json" 2>/dev/null || true
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    # 4. app-external mirror via adb pull
    adb pull "/sdcard/Android/data/com.ava.studio/files/e2e_out/$name.json" "e2e-out/$name.json" 2>/dev/null || true
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    # 5. logcat ring buffer (tests always log the full JSON)
    if [ ! -f e2e-out/logcat_dump.txt ]; then
      adb logcat -d -s AVA-E2E:I AVA-E2E-REAL:I AVA-LIVE-E2E:I > e2e-out/logcat_dump.txt 2>/dev/null || true
    fi
    LINE=$(grep -o "$GREP .*" e2e-out/logcat_dump.txt | tail -1 | sed "s/^$GREP //")
    if [ -n "$LINE" ]; then
      printf '%s\n' "$LINE" > "e2e-out/$name.json"
    fi
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    echo "(no $name produced on device)" > "e2e-out/$name.json"
  fi
done

# Pull real on-device UI screenshots + their report (same layered approach).
for name in ui_evidence_report ui_home ui_files ui_record ui_more; do
  case "$name" in
    ui_evidence_report) DEV_PATH="files/e2e_out/ui_evidence_report.json"; OUT="e2e-out/ui_evidence_report.json";;
    *)                  DEV_PATH="files/e2e_out/$name.png";               OUT="e2e-out/$name.png";;
  esac
  adb exec-out cat "/data/data/com.ava.studio/$DEV_PATH" > "$OUT" 2>/dev/null || true
  if [ ! -s "$OUT" ]; then
    adb shell run-as com.ava.studio cat "$DEV_PATH" > "$OUT" 2>/dev/null || true
  fi
  if [ ! -s "$OUT" ]; then
    adb pull "/sdcard/Android/data/com.ava.studio/$DEV_PATH" "$OUT" 2>/dev/null || true
  fi
  if [ ! -s "$OUT" ]; then
    rm -f "$OUT"
  fi
done

exit $code
