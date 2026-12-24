#!/usr/bin/env bash
# Proves the wallpaper catcher catches a real change before it goes to the owner.
#
# The catcher polls getWallpaperId(SYSTEM) and (LOCK) and, on a change, writes the
# time, the old and new ids, the foreground package and both images. A second,
# throwaway app (the setter) is what changes the lock wallpaper, so the catcher is
# catching a change made by a different package - which is the whole point.
set -uo pipefail

OUT=screenshots
mkdir -p "$OUT"
CATCHER=app.wallcatcher
SETTER=app.wallsetter
LOG=/sdcard/Download/wallcatcher-log.txt
DIR=/sdcard/Download/wallcatcher

shot() {
  local name="$1"
  adb exec-out screencap -p > "$OUT/$name.png"
  echo "$name bytes: $(stat -c %s "$OUT/$name.png")"
}

fail() {
  echo "::error::$1"
}

adb wait-for-device
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0 > /dev/null 2>&1 || true
done

adb install -r ci/wallcatcher/wallcatcher.apk || { fail "the catcher did not install"; exit 1; }
adb install -r ci/wallsetter/wallsetter.apk || { fail "the setter did not install"; exit 1; }
echo "catcher: $(adb shell pm list packages | grep $CATCHER | tr -d '\r')"
echo "setter:  $(adb shell pm list packages | grep $SETTER | tr -d '\r')"

# What the catcher needs to write its log and to name the foreground package.
adb shell pm grant "$CATCHER" android.permission.WRITE_EXTERNAL_STORAGE > /dev/null 2>&1 || true
adb shell pm grant "$CATCHER" android.permission.READ_EXTERNAL_STORAGE > /dev/null 2>&1 || true
adb shell appops set "$CATCHER" GET_USAGE_STATS allow > /dev/null 2>&1 || true
adb shell appops set "$CATCHER" android:get_usage_stats allow > /dev/null 2>&1 || true
echo "usage access: $(adb shell appops get $CATCHER GET_USAGE_STATS 2>&1 | tr -d '\r')"

adb shell rm -f "$LOG" > /dev/null 2>&1 || true
adb shell rm -rf "$DIR" > /dev/null 2>&1 || true

# Start the catcher with its autostart extra. The activity is resolved by intent
# rather than named, so a launcher class name does not have to be guessed.
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$CATCHER" --ez autostart true > /dev/null 2>&1 || \
  adb shell monkey -p "$CATCHER" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 6
shot catcher-01-started
echo "catcher running: $(adb shell pidof $CATCHER | tr -d '\r')"

# Two lock changes by another package, a few seconds apart.
for i in 1 2; do
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$SETTER" > /dev/null 2>&1 || \
    adb shell monkey -p "$SETTER" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 8
  echo "after setter run $i: $(adb shell dumpsys wallpaper 2>/dev/null | grep -iE 'mWallpaperId|lock' | head -4 | tr -d '\r')"
done

# Back to the catcher so its screen shows the last lines it wrote.
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "$CATCHER" > /dev/null 2>&1 || true
sleep 4
shot catcher-02-screen

adb shell cat "$LOG" > "$OUT/wallcatcher-log.txt" 2>/dev/null || true
adb shell ls -l "$DIR" > "$OUT/wallcatcher-files.txt" 2>/dev/null || true
adb pull "$DIR" "$OUT/wallcatcher-images" > /dev/null 2>&1 || true
adb logcat -d > "$OUT/catcher-logcat.txt" 2>&1 || true

echo "--- wallcatcher log ---"
cat "$OUT/wallcatcher-log.txt" 2>/dev/null || echo "no log file at $LOG"
echo "--- saved images ---"
cat "$OUT/wallcatcher-files.txt" 2>/dev/null || echo "no directory at $DIR"
echo "--- pass conditions ---"
LOCK_LINES=$(grep -c "LOCK changed" "$OUT/wallcatcher-log.txt" 2>/dev/null || echo 0)
echo "LOCK changed lines: $LOCK_LINES"
[ "$LOCK_LINES" -ge 2 ] || fail "the catcher saw $LOCK_LINES lock changes, expected 2"
grep -q "$SETTER" "$OUT/wallcatcher-log.txt" 2>/dev/null || fail "no log line names $SETTER as the foreground package"
for kind in home lock; do
  count=$(find "$OUT/wallcatcher-images" -name "*-$kind.png" 2>/dev/null | wc -l)
  echo "$kind images saved: $count"
  [ "$count" -ge 2 ] || fail "only $count $kind images were saved, expected 2"
done
