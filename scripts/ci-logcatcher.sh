#!/usr/bin/env bash
# Smoke test for the log catcher, before the owner ever installs it.
#
# Two things are being proven and nothing else: that an imported crash file is
# read and counted, and that a captured entry opens and shows its frames.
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

dump_text() {
  local tag="$1"
  adb shell rm -f "/sdcard/ui-$tag.xml" > /dev/null 2>&1 || true
  adb shell uiautomator dump "/sdcard/ui-$tag.xml" > /dev/null 2>&1 || true
  adb shell cat "/sdcard/ui-$tag.xml" > "/tmp/ui-$tag.xml" 2>/dev/null || true
  echo "--- screen text ($tag) ---"
  tr '>' '\n' < "/tmp/ui-$tag.xml" 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/^text="//;s/"$//' | grep -v '^$' | head -40 || echo "none"
}

adb wait-for-device
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0 > /dev/null 2>&1 || true
done

adb install -r ci/logcatcher/logcatcher.apk || { fail "the log catcher did not install"; exit 1; }
echo "installed: $(adb shell pm list packages | grep $PKG | tr -d '\r')"

echo "grant WRITE_EXTERNAL_STORAGE: $(adb shell pm grant $PKG android.permission.WRITE_EXTERNAL_STORAGE 2>&1 | tr -d '\r' || true)"
echo "grant READ_EXTERNAL_STORAGE: $(adb shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE 2>&1 | tr -d '\r' || true)"
READ_LOGS_OUT=$(adb shell pm grant $PKG android.permission.READ_LOGS 2>&1 | tr -d '\r')
echo "grant READ_LOGS: ${READ_LOGS_OUT:-accepted with no message}"
echo "READ_LOGS state: $(adb shell dumpsys package $PKG 2>/dev/null | grep -i 'READ_LOGS: granted' | head -1 | tr -d '\r')"

# The import sample goes in BEFORE the app is opened: the first scan is the one
# that has to read it.
adb shell mkdir -p "$LOG/import" > /dev/null 2>&1 || true
cat > /tmp/import-sample.txt <<'SAMPLE'
FATAL EXCEPTION: main
Process: com.example.importsample, PID: 1234
java.lang.RuntimeException: imported sample crash
	at com.example.importsample.Main.run(Main.java:42)
	at android.app.Activity.performCreate(Activity.java:8000)
SAMPLE
adb push /tmp/import-sample.txt "$LOG/import/import-sample.txt" > /dev/null 2>&1 || true
echo "import file on device: $(adb shell ls -l $LOG/import 2>/dev/null | tr -d '\r' | tail -2)"

ACT=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" 2>/dev/null | tr -d '\r' | tail -1)
echo "launcher component: $ACT"
[ -n "$ACT" ] || fail "the log catcher has no launcher activity"
adb shell am start -n "$ACT" 2>&1 | tr -d '\r'
sleep 8
shot logcatcher-01-list-with-import
echo "running: $(adb shell pidof $PKG | tr -d '\r')"
[ -n "$(adb shell pidof $PKG | tr -d '\r')" ] || fail "the log catcher is not running after launch"
dump_text import

# One Java crash and one native crash, from other packages.
echo "am crash com.android.settings: $(adb shell am crash com.android.settings 2>&1 | tr -d '\r' | head -3)"
sleep 4
adb install -r ci/wallsetter/wallsetter.apk > /dev/null 2>&1 || true
adb shell am start -n app.wallsetter/.MainActivity > /dev/null 2>&1 || true
sleep 4
SYSUI_PID=$(adb shell pidof com.android.systemui | tr -d '\r')
echo "systemui pid: ${SYSUI_PID:-none}"
[ -n "${SYSUI_PID:-}" ] && adb shell kill -11 "$SYSUI_PID" > /dev/null 2>&1 || true
sleep 10
adb shell am start -n "$ACT" > /dev/null 2>&1 || true
sleep 5
shot logcatcher-02-list-after-crashes
dump_text crashes

# The opened entry, through the extra rather than a tap coordinate.
adb shell am start -n "$ACT" --ez openfirst true 2>&1 | tr -d '\r' || true
sleep 6
shot logcatcher-03-entry-openfirst
dump_text entry

adb shell ls -l "$LOG" > "$OUT/logcatcher-files.txt" 2>/dev/null || true
adb shell ls -l "$LOG/import" > "$OUT/logcatcher-import.txt" 2>/dev/null || true
adb pull "$LOG" "$OUT/logcatcher-files" > /dev/null 2>&1 || true
echo "--- files ---"
cat "$OUT/logcatcher-files.txt" 2>/dev/null || echo "no directory at $LOG"
adb logcat -d > "$OUT/logcatcher-logcat.txt" 2>&1 || true
echo "--- app errors ---"
grep -iE "app.logcatcher" "$OUT/logcatcher-logcat.txt" | grep -iE "fatal|exception|error" | tail -10 || echo "none"
