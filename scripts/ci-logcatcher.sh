#!/usr/bin/env bash
# Smoke test for the log catcher, before the owner ever installs it.
#
# Nothing about its UI has been executed by its builder, so this run answers four
# questions and no more: does it open, what does it say about its own reach, did
# READ_LOGS get granted on API 28, and does it capture a real crash from another
# package.
set -uo pipefail

OUT=screenshots
mkdir -p "$OUT"
PKG=app.logcatcher
LOG=/sdcard/Download/logcatcher

shot() {
  local name="$1"
  adb exec-out screencap -p > "$OUT/$name.png"
  echo "$name bytes: $(stat -c %s "$OUT/$name.png")"
}

fail() { echo "::error::$1"; }

adb wait-for-device
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0 > /dev/null 2>&1 || true
done

adb install -r ci/logcatcher/logcatcher.apk || { fail "the log catcher did not install"; exit 1; }
echo "installed: $(adb shell pm list packages | grep $PKG | tr -d '\r')"

# Storage first: without it the app cannot write what it catches.
echo "grant WRITE_EXTERNAL_STORAGE: $(adb shell pm grant $PKG android.permission.WRITE_EXTERNAL_STORAGE 2>&1 | tr -d '\r' || true)"
echo "grant READ_EXTERNAL_STORAGE: $(adb shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE 2>&1 | tr -d '\r' || true)"
# READ_LOGS is a signature permission: the answer itself is the result, not a step
# that has to succeed.
READ_LOGS_OUT=$(adb shell pm grant $PKG android.permission.READ_LOGS 2>&1 | tr -d '\r')
echo "grant READ_LOGS: ${READ_LOGS_OUT:-accepted with no message}"
echo "READ_LOGS granted state: $(adb shell dumpsys package $PKG 2>/dev/null | grep -i 'READ_LOGS' | head -3 | tr -d '\r')"

ACT=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" 2>/dev/null | tr -d '\r' | tail -1)
echo "launcher component: $ACT"
[ -n "$ACT" ] || fail "the log catcher has no launcher activity"
adb shell am start -n "$ACT" 2>&1 | tr -d '\r'
sleep 8
shot logcatcher-01-main
echo "running: $(adb shell pidof $PKG | tr -d '\r')"
[ -n "$(adb shell pidof $PKG | tr -d '\r')" ] || fail "the log catcher is not running after launch"

# What its own status block says, read from the screen itself.
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null || true
echo "--- screen text ---"
tr '>' '\n' < /tmp/ui.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/^text="//;s/"$//' | grep -v '^$' | head -40 || echo "none"

# A real crash from another package: am crash is the platform's own way to make
# one, and the setter APK is already in the repo for the wallpaper gate.
# `am crash` does nothing for a package that is not debuggable, which is why the
# first run had an empty crash buffer. A SIGSEGV on a running process is a real
# native crash the platform records, and it comes from a package that is not the
# catcher - which is the case the catcher exists for.
adb install -r ci/wallsetter/wallsetter.apk > /dev/null 2>&1 || true
adb shell am start -n app.wallsetter/.MainActivity > /dev/null 2>&1 || true
sleep 4
SETTER_PID=$(adb shell pidof app.wallsetter | tr -d '\r')
echo "setter pid: ${SETTER_PID:-none}"
if [ -n "${SETTER_PID:-}" ]; then
  adb shell kill -11 "$SETTER_PID" > /dev/null 2>&1 || true
  sleep 3
  adb shell kill -6 "$SETTER_PID" > /dev/null 2>&1 || true
fi
sleep 8
echo "--- crash buffer ---"
adb logcat -b crash -d 2>/dev/null | tail -20 || echo "no crash buffer"

adb shell am start -n "$ACT" > /dev/null 2>&1 || true
sleep 5
shot logcatcher-02-after-crash
adb shell uiautomator dump /sdcard/ui2.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui2.xml > /tmp/ui2.xml 2>/dev/null || true
echo "--- screen text after crash ---"
tr '>' '\n' < /tmp/ui2.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/^text="//;s/"$//' | grep -v '^$' | head -40 || echo "none"

adb shell ls -l "$LOG" > "$OUT/logcatcher-files.txt" 2>/dev/null || true
adb pull "$LOG" "$OUT/logcatcher-files" > /dev/null 2>&1 || true
echo "--- captured files ---"
cat "$OUT/logcatcher-files.txt" 2>/dev/null || echo "no directory at $LOG"
find "$OUT/logcatcher-files" -type f 2>/dev/null | head -10 || true
adb logcat -d > "$OUT/logcatcher-logcat.txt" 2>&1 || true
echo "--- app errors ---"
grep -iE "app.logcatcher" "$OUT/logcatcher-logcat.txt" | grep -iE "fatal|exception|error" | tail -15 || echo "none"
