#!/usr/bin/env bash
# Release-mode captures of our own app, for a fair look comparison against ReFra.
# The shipped look-only APK is built from this same code: release mode means no
# debug banner, and the samples pushed here are real photographs, so the grid
# looks like a gallery instead of a test pattern.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-release.apk"
PKG="deckers.thibault.aves"
OUT="screenshots-ours"
mkdir -p "$OUT"

shot() {
  adb exec-out screencap -p > "$OUT/$1.png"
  local size
  size=$(stat -c %s "$OUT/$1.png")
  echo "$1 bytes: $size"
  if [ "$size" -lt 20000 ]; then echo "::error::$1 is blank or black"; fi
}

same_as() {
  if cmp -s "$OUT/$1.png" "$OUT/$2.png"; then
    echo "::error::$1 and $2 are identical - the tap between them did nothing"
  fi
}

dump() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/dump-$1.xml" 2>/dev/null || true
  echo "--- dump $1"
  grep -o 'text="[^"]*"' "$OUT/dump-$1.xml" 2>/dev/null | sort -u | head -30 || true
}

tap_by_needle() {
  local needle="$1" nth="${2:-1}"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  echo "bounds for $needle (#$nth): $bounds"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }

adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done

adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true

adb shell am start -n "$PKG/deckers.thibault.aves.MainActivity" > /dev/null
sleep 20

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"
TAP() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }

# First-run terms screen: accept, continue.
TAP 899 829; sleep 1
TAP 498 882; sleep 25

shot 01-home
dump home

# Drawer, so the chrome is on record.
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
shot 02-drawer
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am start -n "$PKG/deckers.thibault.aves.MainActivity" > /dev/null
sleep 4

# A photo, then its editor. The first tile is the video sample; the second is a photo.
TAP 379 262; sleep 6
shot 03-photo-viewer
TAP 923 868; sleep 3
tap_by_needle "edit" 1 || true
sleep 8
shot 04-editor
same_as 03-photo-viewer 04-editor
dump editor

# Settings, top level.
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 3
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
tap_by_needle "Settings" 1 || true
sleep 5
shot 05-settings
dump settings
