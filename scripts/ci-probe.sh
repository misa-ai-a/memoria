#!/usr/bin/env bash
# Runs the lock-wallpaper probe APK on the emulator and photographs what it
# reports. It is a diagnostic, so the frames and the raw logcat are the point,
# not a pass/fail.
set -uo pipefail

OUT=screenshots
mkdir -p "$OUT"
APK=ci/probe/wallpaper-probe.apk
PKG=app.wallprobe

if [ ! -s "$APK" ]; then
  echo "::error::the probe APK is not in the repo at $APK"
  exit 1
fi
echo "apk bytes: $(stat -c %s "$APK")"

adb wait-for-device
adb shell settings put global window_animation_scale 0 > /dev/null 2>&1 || true
adb shell settings put global transition_animation_scale 0 > /dev/null 2>&1 || true
adb shell settings put global animator_duration_scale 0 > /dev/null 2>&1 || true

if ! adb install -r "$APK"; then
  echo "::error::the probe APK did not install"
  adb logcat -d > "$OUT/probe-logcat.txt" 2>&1 || true
  exit 1
fi
echo "installed: $(adb shell pm list packages | grep $PKG | tr -d '\r')"
# The probe asks for storage access when RUN TEST runs, and the dialog would sit
# over the report: grant it up front so the report is what gets photographed.
adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE > /dev/null 2>&1 || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE > /dev/null 2>&1 || true
echo "storage granted: $(adb shell dumpsys package $PKG | grep -c 'READ_EXTERNAL_STORAGE: granted')"

adb logcat -c > /dev/null 2>&1 || true
adb shell am start -n "$PKG/.MainActivity" > /dev/null 2>&1 || adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 8
adb exec-out screencap -p > "$OUT/probe-01-launch.png"
echo "launch frame bytes: $(stat -c %s "$OUT/probe-01-launch.png")"

# Find the RUN TEST button by its own bounds instead of guessing a point.
adb shell rm -f /sdcard/ui.xml > /dev/null 2>&1 || true
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null || true
# The dump merges the paragraph and both buttons into one row, so the row's own
# bounds centre lands in the paragraph. The buttons are their own nodes: take the
# first `android.widget.Button`, which is RUN TEST.
BUTTONS=$(tr '>' '\n' < /tmp/ui.xml 2>/dev/null | grep 'class="android.widget.Button"' || true)
echo "button nodes:"
echo "$BUTTONS" | grep -o 'text="[^"]*" bounds="[^"]*"' || true
BOUNDS=$(echo "$BUTTONS" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
echo "RUN TEST bounds: $BOUNDS"
if [ -n "$BOUNDS" ]; then
  set -- $(echo "$BOUNDS" | sed -n 's/bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]"/\1 \2 \3 \4/p')
  TAPX=$(( ($1 + $3) / 2 ))
  TAPY=$(( ($2 + $4) / 2 ))
  echo "tapping RUN TEST at $TAPX,$TAPY"
  adb shell input tap "$TAPX" "$TAPY"
else
  echo "::warning::no Button node in the tree; tapping the left button by proportion of the row"
  ROW=$(tr '>' '\n' < /tmp/ui.xml 2>/dev/null | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  set -- $(echo "$ROW" | sed -n 's/bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]"/\1 \2 \3 \4/p')
  adb shell input tap $(( ($1 + $3) / 4 )) $(( ($2 + $4) / 2 ))
fi

sleep 25
adb exec-out screencap -p > "$OUT/probe-02-report.png"
echo "report frame bytes: $(stat -c %s "$OUT/probe-02-report.png")"
# Say whether the report has text in it, instead of leaving it to the frame alone.
# A permission or system dialog can still land on top; ALLOW is the only button
# that keeps the report reachable, and it is tapped by its own text.
adb shell uiautomator dump /sdcard/ui1.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui1.xml > /tmp/ui1.xml 2>/dev/null || true
if grep -q 'text="ALLOW"' /tmp/ui1.xml 2>/dev/null; then
  AB=$(tr '>' '\n' < /tmp/ui1.xml | grep 'text="ALLOW"' | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  set -- $(echo "$AB" | sed -n 's/bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]"/\1 \2 \3 \4/p')
  if [ -n "${1:-}" ]; then
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
    sleep 12
    adb exec-out screencap -p > "$OUT/probe-02-report.png"
    echo "report frame after ALLOW: $(stat -c %s "$OUT/probe-02-report.png")"
  fi
fi

adb shell uiautomator dump /sdcard/ui2.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui2.xml > /tmp/ui2.xml 2>/dev/null || true
echo "--- report text nodes ---"
tr '>' '\n' < /tmp/ui2.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/^text="//;s/"$//' | grep -v '^$' | head -40 || echo "none"

# The report can run past one screen: photograph it in pages.
for i in 1 2 3 4; do
  adb shell input swipe 540 1900 540 500 400
  sleep 2
  adb exec-out screencap -p > "$OUT/probe-report-page$i.png"
  echo "page $i bytes: $(stat -c %s "$OUT/probe-report-page$i.png")"
done

adb shell ls /sdcard/Download 2>/dev/null | tr -d '\r' > "$OUT/probe-downloads.txt" || true
adb shell cat /sdcard/Download/wallpaper-probe*.txt 2>/dev/null > "$OUT/probe-report.txt" || true
adb shell cat /sdcard/Android/data/$PKG/files/*.txt 2>/dev/null > "$OUT/probe-report-appfiles.txt" || true
adb logcat -d > "$OUT/probe-logcat.txt" 2>&1 || true
echo "--- probe log lines ---"
grep -iE "FATAL|AndroidRuntime|wallprobe|wallpaper" "$OUT/probe-logcat.txt" | tail -80 || true
echo "--- report file ---"
head -160 "$OUT/probe-report.txt" 2>/dev/null || echo "no report file in Downloads"
head -160 "$OUT/probe-report-appfiles.txt" 2>/dev/null || true
