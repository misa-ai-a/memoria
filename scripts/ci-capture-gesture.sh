#!/usr/bin/env bash
# Captures the photo editor on a gesture-navigation device (API 30), because the
# API 28 emulator only offers the three-button bar and the tab row has to clear
# the gesture pill as well.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="deckers.thibault.aves.debug"
OUT="screenshots"
mkdir -p "$OUT"

shot() {
  local name="$1"
  adb exec-out screencap -p > "$OUT/$name.png"
  echo "$name bytes: $(stat -c %s "$OUT/$name.png")"
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }
adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*.jpg; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*.jpg; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done
adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.READ_MEDIA_IMAGES || true
adb shell pm grant --user 0 "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell appops set "$PKG" READ_EXTERNAL_STORAGE allow || true
adb shell appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
# API 30 uses scoped storage, so the files have to be indexed again after the
# push or the gallery comes up empty.
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1 || true
sleep 5
adb shell am force-stop "$PKG" || true

# Gesture navigation on: the pill, not the three buttons.
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural || true
sleep 4

adb shell am start -n "$PKG/deckers.thibault.aves.MainActivity" > /dev/null
sleep 20

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"
TAP() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }

# Terms screen: the agree toggle, then Continue. Measured on this emulator,
# where the toggle sits lower than it does on the API 28 image.
TAP 915 846; sleep 1
TAP 500 925; sleep 6

# The storage permission dialog only appears on this API level, and an
# unanswered dialog is why the gallery came up empty.
tap_needle() {
  local needle="$1"
  adb shell uiautomator dump /sdcard/perm.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/perm.xml > /tmp/perm.xml 2>/dev/null || true
  local b
  b=$(tr '>' '\n' < /tmp/perm.xml | grep -iE "text=\"($needle)\"" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  [ -z "$b" ] && return 1
  local n x1 y1 x2 y2
  n=$(echo "$b" | grep -o '[0-9]*')
  x1=$(echo "$n" | sed -n 1p); y1=$(echo "$n" | sed -n 2p)
  x2=$(echo "$n" | sed -n 3p); y2=$(echo "$n" | sed -n 4p)
  echo "tapping $needle"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}
for i in 1 2 3; do
  tap_needle "Allow" || tap_needle "While using the app" || break
  sleep 2
done
sleep 12
shot 03c-gesture-home

# First tile is the video; the second is a photo. Open it, then Edit from the
# overflow menu, the same route the API 28 capture uses.
TAP 379 262; sleep 6
# On this layout the overflow sits at the bottom right of the action pill.
TAP 913 897; sleep 3
adb shell uiautomator dump /sdcard/ui-menu.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui-menu.xml > /tmp/ui-menu.xml 2>/dev/null || true
BOUNDS=$(tr '>' '\n' < /tmp/ui-menu.xml | grep -i 'text="edit"' | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
echo "edit bounds: $BOUNDS"
if [ -n "$BOUNDS" ]; then
  NUMS=$(echo "$BOUNDS" | grep -o '[0-9]*')
  X1=$(echo "$NUMS" | sed -n 1p); Y1=$(echo "$NUMS" | sed -n 2p)
  X2=$(echo "$NUMS" | sed -n 3p); Y2=$(echo "$NUMS" | sed -n 4p)
  adb shell input tap $(( (X1 + X2) / 2 )) $(( (Y1 + Y2) / 2 ))
else
  TAP 500 700
fi
sleep 8
shot 03c-gesture-editor

# Open a tool so the tab row and the sheet are both in frame.
TAP 113 894; sleep 3
shot 03c-gesture-light
