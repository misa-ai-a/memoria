#!/usr/bin/env bash
# One screen, end to end: a photo, Balanced, Compress a copy, the result card.
#
# The full walk drifted: a bottom bar tap left the collection on the Favorites
# filter, so every later frame showed an empty grid. This script never touches
# the bottom bar, and it picks its targets by their labels instead of by pixel
# fractions, so a panel that scrolls cannot move the tap off the row.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="com.anurag008w.memoria.debug"
ACTIVITY="deckers.thibault.aves.MainActivity"
OUT="screenshots"
mkdir -p "$OUT"

step() { echo "step $* at $(date -u +%T)"; }

shot() {
  local name="$1"
  timeout 60 adb exec-out screencap -p > "$OUT/$name.png"
  local size
  size=$(stat -c %s "$OUT/$name.png")
  echo "$name bytes: $size"
  if [ "$size" -lt 20000 ]; then echo "::error::$name is blank or black"; fi
}

dump_ui() {
  # uiautomator can hang for minutes on a busy emulator, which is what stalled
  # the previous run: every dump is on a clock now.
  local dest="$1"
  timeout 30 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  timeout 20 adb shell cat /sdcard/ui.xml > "$dest" 2>/dev/null || true
}

tap_by_needle() {
  local needle="$1" nth="${2:-1}"
  dump_ui /tmp/ui.xml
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

step install
# adb install can hang on a cold emulator: the last run sat on it until the step
# deadline killed the job and took the frames with it.
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done' || true
timeout 420 adb install -r "$APK" || { echo "retrying install"; sleep 5; timeout 420 adb install -r "$APK"; } || { echo "::error::install failed"; exit 1; }

adb shell mkdir -p /sdcard/Pictures
# Photos only. The video sorts first and its Edit action opens the video editor,
# which cost two round trips of backing out.
for f in /tmp/samples/*; do
  case "$f" in *.mp4|*.mov|*.webm) continue ;; esac
  adb push "$f" /sdcard/Pictures/ > /dev/null
done
for f in /tmp/samples/*; do
  case "$f" in *.mp4|*.mov|*.webm) continue ;; esac
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done

adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true

# The first time the viewer goes full screen, Android puts a "Viewing full
# screen - GOT IT" card over it and swallows every tap meant for the viewer. The
# main walk answered it once for its whole run; this script never did, so all
# three of its tiles "missed" the editor. Answered here, and answered again
# after the viewer opens in case the setting does not hold.
adb shell settings put secure immersive_mode_confirmations confirmed > /dev/null 2>&1 || true

adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 20

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"

# First-run terms screen.
adb shell input tap $((W * 899 / 1000)) $((H * 829 / 1000))
sleep 1
adb shell input tap $((W * 498 / 1000)) $((H * 882 / 1000))
sleep 25
step home
shot 01-home

# A photo, never the video: the editor's Edit action opens the video editor for a
# video, and the walk had been doing exactly that. Try up to three tiles.
open_photo_editor() {
  local i
  for i in 1 2 3; do
    case $i in
      1) adb shell input tap $((W * 125 / 1000)) $((H * 280 / 1000)) ;;
      2) adb shell input tap $((W * 379 / 1000)) $((H * 280 / 1000)) ;;
      3) adb shell input tap $((W * 630 / 1000)) $((H * 280 / 1000)) ;;
    esac
    sleep 7
    # Dismiss the full-screen hint if it is up, before anything else taps.
    dump_ui /tmp/ui-hint.xml
    if grep -qi "viewing full screen\|got it" /tmp/ui-hint.xml 2>/dev/null; then
      echo "the full-screen hint was up, dismissing it"
      tap_by_needle "got it" 1 || adb shell input tap $((W * 790 / 1000)) $((H * 222 / 1000))
      sleep 2
    fi
    # The viewer opens full screen with its bars hidden, so there is no overflow
    # button to tap until the bars are back: a tap in the middle brings them
    # back, and the fixed ratio the walk used before only toggled them. Each
    # attempt: wake the bars, open the menu, then look for Edit.
    for attempt in 1 2 3; do
      adb shell input tap $((W * 500 / 1000)) $((H * 500 / 1000))
      sleep 2
      tap_by_needle "more options" 1 || adb shell input tap $((W * 922 / 1000)) $((H * 908 / 1000))
      sleep 3
      if tap_by_needle "edit" 1; then
        echo "opened the viewer menu and tapped Edit on attempt $attempt"
        sleep 8
        break
      fi
      echo "no Edit row on attempt $attempt"
      sleep 2
    done
    dump_ui /tmp/ui-ed.xml
    if [ ! -s /tmp/ui-ed.xml ]; then
      # A dump taken mid-animation comes back empty; that is not a failed tap.
      echo "empty dump after tile $i, retrying"
      sleep 4
      dump_ui /tmp/ui-ed.xml
    fi
    echo "dump bytes: $(stat -c %s /tmp/ui-ed.xml 2>/dev/null || echo 0)"
    if grep -q "Trim" /tmp/ui-ed.xml; then
      echo "tile $i is the video, backing out"
      adb shell input keyevent KEYCODE_BACK
      sleep 2
      adb shell input keyevent KEYCODE_BACK
      sleep 3
      continue
    fi
    # The tool row opens scrolled to its start (Auto, Light, Filters, Crop,
    # Rotate, Blur), so Compress and Upscale are off to the right and cannot be
    # used to tell whether the editor opened. Crop and Filters are on screen.
    if grep -qiE "crop|filters|blur" /tmp/ui-ed.xml; then
      echo "tile $i opened the photo editor"
      return 0
    fi
    echo "tile $i did not reach the editor, visible text:"
    grep -o 'text="[^"]*"' /tmp/ui-ed.xml 2>/dev/null | sort -u | head -12 || true
    shot "40-tile$i-not-editor"
    echo "backing out"
    adb shell input keyevent KEYCODE_BACK
    sleep 2
    adb shell input keyevent KEYCODE_BACK
    sleep 3
  done
  return 1
}

open_photo_editor || { echo "::error::never reached the photo editor"; exit 1; }
step editor entry
shot 40-editor-entry

# The tool row auto-scrolls, so bring its right end into view before tapping.
adb shell input swipe $((W * 900 / 1000)) $((H * 856 / 1000)) $((W * 60 / 1000)) $((H * 856 / 1000)) 400
sleep 1
adb shell input swipe $((W * 900 / 1000)) $((H * 856 / 1000)) $((W * 60 / 1000)) $((H * 856 / 1000)) 400
sleep 2
tap_by_needle "compress" 1 || adb shell input tap $((W * 730 / 1000)) $((H * 856 / 1000))
sleep 4
step compress panel
shot 41-compress-panel

# Balanced, by its label.
tap_by_needle "balanced" 1 || { echo "::error::Balanced row not found"; exit 1; }
sleep 3
step balanced
shot 41a-compress-balanced

# The action row is the first row of the panel now, so it is already in view:
# scrolling first would carry it off the top.
tap_by_needle "compress a copy" 1 || { echo "::error::Compress a copy row not found"; exit 1; }
sleep 25
step result
shot 42-compress-result
dump_ui /tmp/ui-res.xml
echo "--- result screen text ---"
grep -o 'text="[^"]*"' /tmp/ui-res.xml 2>/dev/null | sort -u | head -30 || true

# The before/after row: the owner tapped it and nothing happened, because the
# saved copy was opened by its filesystem path and the app only holds its content
# URI. It has to open a real comparison now, and the frame has to show it.
step compare
tap_by_needle "compare with the original" 1 || echo "::error::the Compare row was not found on the result card"
sleep 5
shot 42a-compare
dump_ui /tmp/ui-cmp.xml
if grep -qi "before and after" /tmp/ui-cmp.xml; then
  echo "compare: the before/after view opened"
else
  echo "::error::tapping Compare did not open the before/after view"
  grep -o 'text="[^"]*"' /tmp/ui-cmp.xml 2>/dev/null | sort -u | head -20 || true
fi
echo "--- compare trace ---"
adb logcat -d -v brief | grep -iE "MEMORIA-EDITOR compare|preview:" | tail -10 || true
adb shell input keyevent KEYCODE_BACK
sleep 2
# Upscale, the same way: the tool, the factor, the action row by label, the result.
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3
open_photo_editor || { echo "::error::never reached the photo editor for upscale"; exit 1; }
adb shell input swipe $((W * 900 / 1000)) $((H * 856 / 1000)) $((W * 60 / 1000)) $((H * 856 / 1000)) 400
sleep 1
adb shell input swipe $((W * 900 / 1000)) $((H * 856 / 1000)) $((W * 60 / 1000)) $((H * 856 / 1000)) 400
sleep 1
tap_by_needle "upscale" 1 || { echo "::error::Upscale tab not found"; exit 1; }
sleep 4
shot 44-upscale-panel
tap_by_needle "2x" 1 || tap_by_needle "2×" 1 || true
sleep 3
shot 44a-upscale-factor
# The action row is at the top of the upscale panel now, so it is in the dump.
tap_by_needle "upscale 2" 1 || { echo "::error::upscale action row not found"; exit 1; }
sleep 120
shot 45-upscale-result
dump_ui /tmp/ui-up.xml
echo "--- upscale screen text ---"
grep -o 'text="[^"]*"' /tmp/ui-up.xml 2>/dev/null | sort -u | head -20 || true

# A model is needed -> the models page -> download -> back -> upscale for real.
tap_by_needle "open models" 1 || true
sleep 6
shot 46-model-page
tap_by_needle "download" 1 || true
for i in $(seq 1 16); do
  sleep 30
  if adb shell uiautomator dump /sdcard/ui-m.xml > /dev/null 2>&1; then
    adb shell cat /sdcard/ui-m.xml > /tmp/ui-m.xml 2>/dev/null || true
    if grep -qiE "use this model|active|installed|delete" /tmp/ui-m.xml; then
      echo "model looks installed after $i checks"
      break
    fi
  fi
done
shot 47-model-downloaded
adb shell input keyevent KEYCODE_BACK
sleep 4
tap_by_needle "upscale 2" 1 || true
for i in $(seq 1 12); do
  sleep 30
  adb shell uiautomator dump /sdcard/ui-u.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui-u.xml > /tmp/ui-u.xml 2>/dev/null || true
  if grep -qiE "now|failed|saved to" /tmp/ui-u.xml; then break; fi
done
shot 48-upscale-done
echo "--- upscale result text ---"
grep -o 'text="[^"]*"' /tmp/ui-u.xml 2>/dev/null | sort -u | head -20 || true

echo "--- compress log lines ---"
adb logcat -d -v brief | grep -iE "compress|OutOfMemory|Exception" | tail -25 || true
