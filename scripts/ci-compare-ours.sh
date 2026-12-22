#!/usr/bin/env bash
# Full walk of our own app, in release mode with real photographs, so every
# screen and every reachable state has a real capture: the grid, albums, the
# viewer, every editor tool panel, the video editor, and the whole settings
# tree. Release mode means no debug banner; the samples are photographs, not
# generated test patterns.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-release.apk"
# The application id is Memoria's own since the rename; the launch component is
# still the activity's Java package, so the two are kept separate here.
PKG="com.anurag008w.memoria"
ACTIVITY="deckers.thibault.aves.MainActivity"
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
  grep -o 'text="[^"]*"' "$OUT/dump-$1.xml" 2>/dev/null | sort -u | head -20 || true
}

tap_by_needle() {
  local needle="$1" nth="${2:-1}"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i -- "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  echo "bounds for $needle (#$nth): ${bounds:-not found}"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }

# The app follows the system theme by default, so night mode on the emulator is
# how a whole walk runs in dark without hunting for the toggle on a page.
if [ "${NIGHT:-no}" = "yes" ]; then
  adb shell cmd uimode night yes > /dev/null 2>&1 || adb shell settings put secure ui_night_mode 2 > /dev/null 2>&1
  echo "night mode: $(adb shell cmd uimode night 2>/dev/null)"
else
  adb shell cmd uimode night no > /dev/null 2>&1 || true
fi

adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done

adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"
TAP() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }

# Every section starts from a cold app start so a missed tap cannot cascade.
restart() {
  adb shell am force-stop "$PKG" > /dev/null 2>&1 || true
  adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
  sleep 8
}

# First run only: the terms screen.
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 20
TAP 899 829; sleep 1
TAP 498 882; sleep 20

echo "=== SECTION A: library ==="
restart
shot 01-grid
dump grid

tap_by_needle "navigation menu" 1 || TAP 73 68 || true
sleep 3
shot 02-drawer
adb shell input keyevent KEYCODE_BACK; sleep 2

# The overflow menu carries the view/layout switches.
TAP 918 69; sleep 3
shot 03-overflow-menu
dump overflow-menu
adb shell input keyevent KEYCODE_BACK; sleep 2

# Bottom chrome: albums, videos, favourites.
TAP 373 862; sleep 5
shot 04-videos
TAP 620 862; sleep 5
shot 05-favourites
TAP 125 862; sleep 5
shot 06-collection

# Albums, then one album.
tap_by_needle "navigation menu" 1 || TAP 73 68 || true
sleep 3
tap_by_needle "albums" 1 || true
sleep 6
shot 07-albums
TAP 250 250; sleep 6
shot 08-album

# Search.
restart
TAP 795 100; sleep 4
shot 09-search
adb shell input text "photo"; sleep 4
shot 10-search-typed
adb shell input keyevent 111; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 3

# Selection mode and its action bar.
restart
adb shell input swipe $((W * 125 / 1000)) $((H * 300 / 1000)) $((W * 125 / 1000)) $((H * 300 / 1000)) 900
sleep 4
shot 11-selection
adb shell input keyevent KEYCODE_BACK; sleep 3

# Trash.
restart
tap_by_needle "navigation menu" 1 || TAP 73 68 || true
sleep 3
tap_by_needle "recycle bin" 1 || tap_by_needle "trash" 1 || true
sleep 6
shot 12-trash

echo "=== SECTION B: viewer and photo editor ==="
restart
TAP 379 262; sleep 7
shot 13-photo-viewer
dump photo-viewer
TAP 923 868; sleep 4
tap_by_needle "edit" 1 || true
sleep 8
shot 14-editor
same_as 13-photo-viewer 14-editor
dump editor

# Motion cannot be judged from a still, so the whole editor walk is recorded.
adb shell rm -f /sdcard/editor-demo.mp4 > /dev/null 2>&1 || true
adb shell screenrecord --time-limit 40 --bit-rate 6000000 --size 540x960 /sdcard/editor-demo.mp4 > /dev/null 2>&1 &
sleep 2

# The tool row is icon over label now: Auto first, then Light, Filters, Crop,
# Rotate, Blur, with Draw and Text off the right edge until the row scrolls.
# Selecting a tool makes the row scroll itself, so a fixed x stops meaning the
# same chip after the first tap. Every tap below re-anchors the row first: to its
# start for the first six chips, to its end for the last four. Pass 6 captured
# Draw twice and never captured Blur, Compress or Upscale because of that drift.
TABY=880
row_start() { adb shell input swipe $((W * 200 / 1000)) $((H * TABY / 1000)) $((W * 1000 / 1000)) $((H * TABY / 1000)) 200; sleep 1; }
row_end()   { adb shell input swipe $((W * 1000 / 1000)) $((H * TABY / 1000)) $((W * 100 / 1000)) $((H * TABY / 1000)) 200; sleep 1; sleep 1; }

row_start; shot 14b-editor-row-start
row_start; TAP 199 $TABY; sleep 3; shot 15-editor-light
# Opening the Light row is what proves the scrubber card.
TAP 500 606; sleep 3; shot 16-editor-light-open
# A tap on the tick strip moves the value, which is what the applied chip reads.
TAP 640 720; sleep 3; shot 16b-editor-scrubber-changed
row_start; TAP 356 $TABY; sleep 3; shot 17-editor-filters
row_start; TAP 521 $TABY; sleep 3; shot 18-editor-crop
row_start; TAP 671 $TABY; sleep 3; shot 19-editor-rotate
row_start; TAP 829 $TABY; sleep 3; shot 20-editor-blur

row_end; shot 21-editor-tabs-scrolled
row_end; TAP 437 $TABY; sleep 3; shot 22-editor-draw
adb shell input swipe $((W * 300 / 1000)) $((H * 330 / 1000)) $((W * 700 / 1000)) $((H * 560 / 1000)) 600; sleep 3
shot 23-editor-draw-stroke
row_end; TAP 618 $TABY; sleep 3; shot 24-editor-text

row_end; row_end; shot 25-editor-tabs-end
row_end; TAP 806 $TABY; sleep 3; shot 26-editor-compress
# Press the action, not just the panel: a compress that fails silently is the
# defect this frame exists to catch.
TAP 500 1360; sleep 12; shot 26b-compress-result
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$OUT/dump-compress-result.xml" 2>/dev/null || true
row_end; TAP 980 $TABY; sleep 3; shot 27-editor-upscale
# Upscale needs a downloaded model; the dialog that says so is the expected
# result on a clean device, and a frame proves it appears.
TAP 500 1470; sleep 8; shot 27b-upscale-result

adb shell pkill -INT screenrecord > /dev/null 2>&1 || true
sleep 3
adb pull /sdcard/editor-demo.mp4 "$OUT/editor-demo.mp4" 2>&1 | tail -1 || true
ls -l "$OUT/editor-demo.mp4" 2>/dev/null || echo "::warning::no editor recording".

echo "=== SECTION C: video ==="
restart
TAP 373 862; sleep 5
shot 28-video-grid
TAP 125 280; sleep 8
shot 29-video-viewer
TAP 923 868; sleep 4
tap_by_needle "edit" 1 || true
sleep 8
shot 30-video-editor

echo "=== SECTION D: settings tree ==="
# Drawer, then Settings. Each group is opened from a fresh settings screen so an
# expanded section cannot shift the rows under the next tap.
settings_fresh() {
  adb shell am force-stop "$PKG" > /dev/null 2>&1 || true
  adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
  sleep 7
  TAP 73 68; sleep 3
  TAP 413 140; sleep 6
}

settings_fresh
shot 31-settings-top
dump settings-top
# The list is longer than the screen: the sections below the fold (backup,
# display, language and the rest) need their own frame before any tap at a fixed
# height can be trusted.
adb shell input swipe $((W * 500 / 1000)) $((H * 1400 / 1000)) $((W * 500 / 1000)) $((H * 500 / 1000)) 300; sleep 2
adb shell input swipe $((W * 500 / 1000)) $((H * 1400 / 1000)) $((W * 500 / 1000)) $((H * 500 / 1000)) 300; sleep 2
shot 31b-settings-bottom
dump settings-bottom

# Appearance and Performance are the first two cards in Settings now, so their
# position is fixed. Each page is captured from a fresh Settings screen, and the
# Performance page comes first: it is the one that has never been seen, so a
# wrong tap later in the walk cannot cost us that frame.
settings_fresh
shot 34-settings-top-with-memoria
TAP 500 150; sleep 4
shot 35-memoria-section
dump memoria-section
# header spans y 231..496; the two rows sit below it, Performance second
TAP 500 377; sleep 6
shot 37-performance-page
dump performance-page

settings_fresh
TAP 500 150; sleep 4
TAP 500 279; sleep 6
shot 36-appearance-page
dump appearance-page
# The theme block sits at the foot of the page, below the style cards.
adb shell input swipe 500 1300 500 500 300; sleep 2
adb shell input swipe 500 1300 500 500 300; sleep 2
shot 38-appearance-theme-block
dump appearance-theme-block
adb shell input swipe 500 500 500 1300 300; sleep 2
adb shell input swipe 500 500 500 1300 300; sleep 2

# The three styles, switched live from the Appearance page. The picker is the
# first block on that page, so the three cards sit at a fixed height.
for st in "1:180" "2:500" "3:820"; do
  idx="${st%%:*}"; x="${st##*:}"
  TAP "$x" 205; sleep 5
  shot "40-style${idx}-appearance"
  adb shell input keyevent KEYCODE_BACK; sleep 3
  shot "41-style${idx}-settings"
  TAP 500 279; sleep 4
done
adb shell input keyevent KEYCODE_BACK; sleep 2

for entry in "navigation:164" "thumbnails:246" "viewer:327" "video:409" "privacy:490" \
             "accessibility:572" "display:653" "language:735" "cloud-backup:816"; do
  name="${entry%%:*}"; y="${entry##*:}"
  settings_fresh
  TAP 300 "$y"; sleep 4
  shot "32-settings-$name-expanded"
  # The first row under an expanded header sits just below it.
  TAP 500 $((y + 55)); sleep 6
  shot "33-settings-$name-page"
  dump "settings-$name"
done

# Flutter renders a widget that throws as a plain grey block in a release
# build, which hides the reason. The log keeps the exception and its stack so
# a grey frame can be diagnosed instead of guessed at.
adb logcat -d -s flutter:E AndroidRuntime:E > screenshots-ours/logcat.txt 2>&1 || true
tail -40 screenshots-ours/logcat.txt || true
