#!/usr/bin/env bash
# ReFra's own app on the emulator, captured screen against screen so the
# comparison is not made from marketing composites. Everything it does is
# printed to the log and the accessibility dumps are kept in the artifact, so
# an unknown screen can be read from the run instead of guessed at.
set -uo pipefail

APK="/tmp/refra.apk"
PKG="com.dot.gallery"
OUT="screenshots-refra"
mkdir -p "$OUT"

shot() {
  adb exec-out screencap -p > "$OUT/$1.png"
  local size
  size=$(stat -c %s "$OUT/$1.png")
  echo "$1 bytes: $size"
  if [ "$size" -lt 20000 ]; then echo "::error::$1 is blank or black"; fi
}

dump() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/dump-$1.xml" 2>/dev/null || true
  echo "--- dump $1"
  grep -oE '(text|content-desc)="[^"]+"' "$OUT/dump-$1.xml" 2>/dev/null | sort -u | head -80 || true
}

# Tap the centre of the first node whose text or content description matches,
# read from the live dump rather than from a guessed pixel.
tap_text() {
  local needle="$1" nth="${2:-1}"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i -- "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  echo "tap_text $needle (#$nth): ${bounds:-not found}"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}


# Tap the lowest matching node: wizard buttons sit at the bottom of the screen,
# and the same word ("Continue") can appear more than once in the tree.
tap_bottom_text() {
  local needle="$1"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i -- "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | awk -F'[][,]' '{ if ($3+0 > best) { best=$3+0; line=$0 } } END { print line }')
  echo "tap_bottom_text $needle: ${bounds:-not found}"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" | head -4

adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done

for p in android.permission.READ_EXTERNAL_STORAGE android.permission.WRITE_EXTERNAL_STORAGE \
         android.permission.POST_NOTIFICATIONS android.permission.ACCESS_MEDIA_LOCATION \
         android.permission.READ_MEDIA_IMAGES android.permission.READ_MEDIA_VIDEO; do
  adb shell pm grant "$PKG" "$p" 2>&1 | sed "s/^/grant $p: /" || true
done

adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 30

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"
TAP() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }

shot refra-01-launch
dump launch

# First-run chrome. ReFra opens on its own welcome screen ("Hello, ReFra" with
# a "Let's go" button), and the previous run proved that skipping it just taps
# through to the launcher, so it is dismissed first and deliberately.
# ReFra's first run is a five-step wizard ("Step 2 of 5 - Looks & feel" and so
# on). Walk it to the end rather than guessing a single label.
for i in 1 2 3 4 5 6 7 8; do
  if tap_bottom_text "Let's go"; then sleep 7; continue; fi
  if tap_bottom_text "Continue"; then sleep 7; continue; fi
  if tap_text "While using the app" 1; then sleep 5; continue; fi
  if tap_text "Allow" 1; then sleep 5; continue; fi
  if tap_bottom_text "Start browsing"; then sleep 10; continue; fi
  if tap_bottom_text "Skip"; then sleep 5; continue; fi
  echo "no wizard control on step $i"
  break
done
sleep 8

# The wizard's last tap can land on whatever the finished app opens first, and
# the previous run ended up inside a settings sub-page. Force a clean start so
# the grid is what gets captured, and say so in the log if it is not.
adb shell am force-stop "$PKG" > /dev/null 2>&1 || true
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 14
dump after-wizard
if ! grep -qiE 'Today|Yesterday|Photos' "$OUT/dump-after-wizard.xml" 2>/dev/null; then
  echo "::warning::ReFra did not land on the grid after the wizard; relaunching once"
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 12
  dump after-wizard-2
fi

# If a tap fell through to the launcher, bring the app back before capturing.
if dump home-check | grep -q 'Apps list'; then
  echo "app fell to the launcher, relaunching"
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 12
  for label in "Let's go" "While using the app" "Allow"; do
    if tap_text "$label" 1; then sleep 5; fi
  done
  sleep 6
fi
shot refra-02-home
dump home

# Settings, top level.
tap_text "More options" 1 || true
sleep 2
if ! tap_text "Settings" 1; then
  tap_text "menu" 1 || true
  sleep 2
  tap_text "Settings" 1 || true
fi
sleep 6
shot refra-03-settings
dump settings

# Their grid has no back stack: pressing BACK here leaves the app entirely,
# which is what dropped every earlier run onto the launcher. A photo is opened
# from the grid instead, and the app is relaunched (not backed out of) when a
# later section needs to start from home.
# The first tile in their grid is a video, which opens the video viewer and
# leads into their Editors settings instead of a photo editor. The dump gives
# the photo tiles' exact bounds, so the first PHOTO is tapped by its centre.
TAP 625 640; sleep 9
shot refra-04-viewer
dump viewer
if grep -qiE 'Group similar|Settings|Appearance' "$OUT/dump-viewer.xml" 2>/dev/null; then
  echo "::warning::the photo tap opened a settings page, backing out and retrying once"
  adb shell input keyevent KEYCODE_BACK; sleep 3
  TAP 625 791; sleep 9
  shot refra-04b-viewer-retry
  dump viewer-retry
fi

# Whatever their viewer calls the edit action, it is in this dump.
if ! tap_text "Edit" 1; then
  if ! tap_text "edit" 1; then
    if ! tap_text "Adjust" 1; then
      echo "no edit control found in the viewer dump above"
    fi
  fi
fi
sleep 10
shot refra-05-editor
dump editor

# Inside the editor: the tool row and any sub-tabs are in this dump.
for label in "Light" "Adjust" "Basics" "Colour" "Color" "Tune"; do
  if tap_text "$label" 1; then echo "opened tool: $label"; sleep 6; break; fi
done
shot refra-06-tool
dump tool

# A value change, so their applied chips are visible.
TAP 500 640; sleep 2
adb shell input swipe $((W * 30 / 100)) $((H * 64 / 100)) $((W * 70 / 100)) $((H * 64 / 100)) 400
sleep 3
shot refra-07-tool-changed
tap_text "Done" 1 || tap_text "Apply" 1 || true
sleep 4
shot refra-08-editor-after
dump editor-after

# Settings: relaunch to home rather than navigating back through the editor.
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 10
shot refra-09-home-relaunch
dump home-relaunch
if ! tap_text "Settings" 1; then
  tap_text "More options" 1 || true
  sleep 2
  if ! tap_text "Settings" 1; then
    tap_text "menu" 1 || true
    sleep 2
    tap_text "Settings" 1 || true
  fi
fi
sleep 6
shot refra-10-settings
dump settings
