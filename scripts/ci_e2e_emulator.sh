#!/usr/bin/env bash
# CI E2E emulator script (Issue #7 I).
#
# NOTE: reactivecircus/android-emulator-runner executes the `script:` block
# LINE BY LINE (each line as its own `sh -c`), so multi-line if/then/fi and
# multi-command control flow must live in a committed file like this one,
# invoked as a single command.
#
# Steps:
#  1. push the downloaded Voice.zip audio (if any) to the device
#  2. run the instrumented tests (real TinyASR pipeline on the emulator)
#  3. pull both E2E reports with layered fallbacks (root cat / run-as /
#     external mirror), never silently empty
set -u
code=0

adb root || true
adb wait-for-device

# Real Voice.zip audio (when downloaded by the earlier workflow step)
if [ -d /tmp/ava_e2e ] && [ -n "$(ls -A /tmp/ava_e2e 2>/dev/null)" ]; then
  adb shell mkdir -p /data/local/tmp/ava_e2e
  adb push /tmp/ava_e2e/. /data/local/tmp/ava_e2e/
  adb shell chmod -R 644 /data/local/tmp/ava_e2e
fi

# World-writable report dir on /data: connectedDebugAndroidTest UNINSTALLS
# the app when it finishes (internal + external app files are wiped), so the
# tests also write their reports here; this directory survives the uninstall.
adb shell mkdir -p /data/local/tmp/ava_e2e_out
adb shell chmod 777 /data/local/tmp/ava_e2e_out

./gradlew --no-daemon connectedDebugAndroidTest > instrumentation.log 2>&1 || code=$?

tail -n 40 instrumentation.log

mkdir -p e2e-out
adb root || true
sleep 3

# Layered pull of the on-device E2E reports. On emulator images where
# adbd runs as root, run-as fails with "unknown package"; as root the
# files can be cat'ed directly. Fallbacks: run-as (non-root), adb pull
# of the app-external mirrors, then an explicit visible marker.
for name in transcription_report real_voice_report; do
  # 1. MediaStore /sdcard/Download copy written by the test — survives the
  #    post-test APK uninstall (tests may keep running after uninstall risk).
  adb pull /sdcard/Download/ava_e2e_$name.json "e2e-out/$name.json" 2>/dev/null || true
  if [ ! -s "e2e-out/$name.json" ]; then
    # 2. /data/local/tmp (survives uninstall; SELinux usually blocks app writes)
    adb exec-out cat /data/local/tmp/ava_e2e_out/$name.json > "e2e-out/$name.json" 2>/dev/null || true
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    # 3. app-internal file (root cat — run-as fails on root adbd images)
    INT=/data/data/com.ava.studio/files/e2e_out/$name.json
    EXT=/sdcard/Android/data/com.ava.studio/files/e2e_out/$name.json
    adb exec-out cat "$INT" > "e2e-out/$name.json" 2>/dev/null || true
    if [ ! -s "e2e-out/$name.json" ]; then
      # 4. run-as (debuggable app, non-root adbd)
      adb shell run-as com.ava.studio cat "files/e2e_out/$name.json" > "e2e-out/$name.json" 2>/dev/null || true
    fi
    if [ ! -s "e2e-out/$name.json" ]; then
      # 5. app-external mirror via adb pull
      adb pull "$EXT" "e2e-out/$name.json" 2>/dev/null || true
    fi
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    # 4. logcat ring buffer (survives uninstall; tests always log the JSON)
    if [ ! -f e2e-out/logcat_dump.txt ]; then
      adb logcat -d -s AVA-E2E:I AVA-E2E-REAL:I > e2e-out/logcat_dump.txt 2>/dev/null || true
    fi
    if [ "$name" = transcription_report ]; then
      LINE=$(grep -o "E2E_REPORT_JSON .*" e2e-out/logcat_dump.txt | tail -1 | sed 's/^E2E_REPORT_JSON //')
    else
      LINE=$(grep -o "REAL_VOICE_REPORT_JSON .*" e2e-out/logcat_dump.txt | tail -1 | sed 's/^REAL_VOICE_REPORT_JSON //')
    fi
    if [ -n "$LINE" ]; then
      printf '%s\n' "$LINE" > "e2e-out/$name.json"
    fi
  fi
  if [ ! -s "e2e-out/$name.json" ]; then
    echo "(no $name produced on device)" > "e2e-out/$name.json"
  fi
done

exit $code
