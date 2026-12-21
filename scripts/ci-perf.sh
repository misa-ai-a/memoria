#!/usr/bin/env bash
# Measures the app on a running emulator: cold start, memory, and frame jank,
# on a release build so the numbers are not the debug build's slow ones.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-release.apk"
PKG="deckers.thibault.aves"
OUT="perf"
mkdir -p "$OUT"

mem() {
  adb shell dumpsys meminfo "$PKG" | awk '/TOTAL PSS/{print $3}' | head -1
}

jank() {
  adb shell dumpsys gfxinfo "$PKG" | awk -F: '/Janky frames/{print $2}' | head -1
  adb shell dumpsys gfxinfo "$PKG" | awk -F: '/90th percentile/{print $2}' | head -1
}

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }
adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*.jpg; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*.jpg; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done
adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
TAP() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

# 1. First launch, terms, so the next launch is a true cold start into the grid.
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/deckers.thibault.aves.MainActivity" > "$OUT/first-launch.txt" 2>&1
sleep 18
TAP 899 829; sleep 1
TAP 498 882; sleep 20
shot perf-grid

# 2. Cold start to a usable grid, measured twice and reported as the pair.
for run in 1 2; do
  adb shell am force-stop "$PKG"
  sleep 2
  adb shell am start -W -n "$PKG/deckers.thibault.aves.MainActivity" > "$OUT/cold-start-$run.txt" 2>&1
  sleep 6
done
grep -E "TotalTime|WaitTime" "$OUT"/cold-start-*.txt || true
shot perf-cold-start

# 3. Memory on the grid, with the model sitting in the APK but unused.
echo "grid pss kb: $(mem)"
adb shell run-as "$PKG" ls files/models 2>/dev/null | head -3 || echo "models dir: not created yet (model not copied at start)"

# 4. Scroll jank on the grid.
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null 2>&1 || true
for i in 1 2 3 4 5; do
  adb shell input swipe $((W * 500 / 1000)) $((H * 800 / 1000)) $((W * 500 / 1000)) $((H * 300 / 1000)) 300
  sleep 1
done
echo "scroll jank (frames, 90th pct ms):"; jank

# 5. Open a photo and the editor; measure the open itself.
TAP 379 262; sleep 4
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null 2>&1 || true
TAP 923 868; sleep 3
TAP 500 700; sleep 5
echo "editor open jank:"; jank
echo "editor pss kb: $(mem)"
shot perf-editor

# 6. Open each tool panel and record the jank for that segment.
for spec in "113:light" "303:filters" "494:crop" "694:rotate" "883:blur"; do
  X=${spec%%:*}; NAME=${spec##*:}
  adb shell dumpsys gfxinfo "$PKG" reset > /dev/null 2>&1 || true
  TAP $X 894; sleep 3
  echo "panel $NAME jank:"; jank
  shot "perf-panel-$NAME"
  TAP $X 894; sleep 1
done

# 7. The Upscale panel: first open is where the bundled model is copied out.
adb shell input swipe $((W * 850 / 1000)) $((H * 894 / 1000)) $((W * 100 / 1000)) $((H * 894 / 1000)) 400; sleep 1
adb shell input swipe $((W * 850 / 1000)) $((H * 894 / 1000)) $((W * 100 / 1000)) $((H * 894 / 1000)) 400; sleep 1
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null 2>&1 || true
TAP 880 894; sleep 3
echo "upscale panel jank:"; jank
echo "upscale panel pss kb: $(mem)"
adb shell run-as "$PKG" ls -l files/models 2>/dev/null || true
shot perf-panel-upscale
TAP 500 790; sleep 30
echo "after upscale pss kb: $(mem)"
shot perf-upscale-result
adb shell dumpsys meminfo "$PKG" > "$OUT/meminfo-after-upscale.txt" || true
adb logcat -d -v brief | grep -iE "onnx|upscale" | tail -10 || true
