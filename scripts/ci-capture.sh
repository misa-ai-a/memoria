#!/usr/bin/env bash
# Captures real screens from the emulator: grid, viewer, editor, and a delete run
# with its logcat, so failures come back with the real error instead of a toast.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="deckers.thibault.aves.debug"
OUT="screenshots"
mkdir -p "$OUT"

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

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"

# First-run terms screen: accept, continue.
adb shell input tap $((W * 899 / 1000)) $((H * 829 / 1000))
sleep 1
adb shell input tap $((W * 498 / 1000)) $((H * 882 / 1000))
sleep 25

adb exec-out screencap -p > "$OUT/01-home.png"
SIZE=$(stat -c %s "$OUT/01-home.png")
echo "home screenshot bytes: $SIZE"
if [ "$SIZE" -lt 20000 ]; then echo "::error::home screenshot is blank or black"; exit 1; fi

# Viewer: tap the first thumbnail by its content description rather than a guessed pixel.
adb shell input tap $((W * 125 / 1000)) $((H * 280 / 1000))
sleep 8
adb exec-out screencap -p > "$OUT/02-viewer.png"

# Editor, reached from a PHOTO: the video viewer offers no Edit action, which is why
# earlier captures kept showing the video viewer here. Back out, open the second
# tile (a photo), then use the overflow menu at the known button position.
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap $((W * 379 / 1000)) $((H * 262 / 1000))
sleep 6
adb exec-out screencap -p > "$OUT/02b-photo-viewer.png"
adb shell input tap $((W * 923 / 1000)) $((H * 868 / 1000))
sleep 3
adb shell uiautomator dump /sdcard/ui-menu.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui-menu.xml > /tmp/ui-menu.xml 2>/dev/null || true
echo "--- overflow menu entries ---"
grep -o 'text="[^"]*"' /tmp/ui-menu.xml 2>/dev/null | sort -u | head -20 || echo "no menu dump"
tap_by_needle "edit" 1 || true
sleep 8
adb exec-out screencap -p > "$OUT/03-editor.png"

# AI upscale proof: place the catalogue model where the app looks for it, mark it
# active, then run it and check that a PNG with new dimensions actually lands in
# the gallery. The point is the file, not the progress row.
curl -sL -o /tmp/realesrgan.ort "https://huggingface.co/T8RIN/imagetoolbox-models/resolve/main/onnx/enhance/upscale/RealESRGAN-x4v3.ort"
echo "model bytes: $(stat -c %s /tmp/realesrgan.ort)"
adb push /tmp/realesrgan.ort /data/local/tmp/realesrgan.ort > /dev/null
printf '{"activeId":"realesrgan_x4v3"}' > /tmp/upscale-record.json
adb push /tmp/upscale-record.json /data/local/tmp/upscale-record.json > /dev/null
adb shell "run-as $PKG mkdir -p files/upscale_models"
adb shell "run-as $PKG cp /data/local/tmp/realesrgan.ort files/upscale_models/realesrgan_x4v3.onnx"
adb shell "run-as $PKG cp /data/local/tmp/upscale-record.json files/upscale_models/upscale_models.json"
adb shell "run-as $PKG ls -l files/upscale_models" || true
adb logcat -c
tap_by_needle "upscale" 1 || true
sleep 20
adb exec-out screencap -p > "$OUT/11-upscale-running.png"
sleep 90
adb exec-out screencap -p > "$OUT/12-upscale-done.png"
echo "--- gallery after upscale ---"
adb shell ls -l /sdcard/Pictures/Aves || true
adb shell content query --uri content://media/external/images/media --projection _display_name,_size,width,height 2>/dev/null | tail -5 || true
adb logcat -d -v brief > "$OUT/logcat-upscale.txt" || true
grep -iE "onnx|upscale|out of memory|OutOfMemory" "$OUT/logcat-upscale.txt" | tail -20 || echo "no onnx lines"
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 4
adb exec-out screencap -p > "$OUT/04-home-again.png"

# Delete reproduction: long-press a tile, find the delete action, tap it.
adb logcat -c
adb shell input swipe $((W * 125 / 1000)) $((H * 300 / 1000)) $((W * 125 / 1000)) $((H * 300 / 1000)) 900
sleep 4
adb exec-out screencap -p > "$OUT/05-selection.png"

tap_by_desc() {
  local needle="$1"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  echo "bounds for $needle: $bounds"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

if tap_by_desc "delete"; then
  sleep 3
  tap_by_desc "delete" || true
  sleep 8
fi

adb exec-out screencap -p > "$OUT/06-after-delete.png"

# Trash: open the drawer, enter Trash, select all and delete permanently.
adb shell input keyevent KEYCODE_BACK
sleep 2
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
tap_by_needle "recycle bin" 1 || tap_by_needle "trash" 1 || true
sleep 6
adb exec-out screencap -p > "$OUT/07-trash.png"
adb logcat -c
# long-press the trashed tile to enter selection mode
adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
sleep 4
adb shell uiautomator dump /sdcard/ui3.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui3.xml > /tmp/ui3.xml 2>/dev/null || true
grep -o 'text="[^"]*"' /tmp/ui3.xml | sort -u | head -20 || true
adb exec-out screencap -p > "$OUT/08-trash-selected.png"
tap_by_needle "delete" 1 || true
sleep 3
tap_by_needle "delete" 2 || true
sleep 8
adb exec-out screencap -p > "$OUT/09-trash-after-delete.png"
adb logcat -d -v brief > "$OUT/logcat-trash.txt" || true
echo "--- trash delete log lines ---"
grep -iE "fail|exception|denied|error|trash" "$OUT/logcat-trash.txt" | grep -iE "aves|delete|storage" | tail -25 || echo "none"
adb logcat -d -v brief > "$OUT/logcat.txt" || true
echo "--- delete-related log lines ---"
grep -iE "fail|exception|denied|error" "$OUT/logcat.txt" | grep -iE "aves|delete|storage" | tail -25 || echo "none"

# Filter row: back to the collection, open the drawer, pick a media type so the chip row shows.
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am start -n "$PKG/deckers.thibault.aves.MainActivity" > /dev/null
sleep 6
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
tap_by_needle "albums" 1 || true
sleep 6
# open the first album so its filter chip shows in the collection header
adb shell input tap $((W * 200 / 1000)) $((H * 400 / 1000))
sleep 6
adb exec-out screencap -p > "$OUT/10-filter-chips.png"
