#!/usr/bin/env bash
# Measures what upscaling actually costs on the device, so the scale ceiling is
# a number from a run and not arithmetic that forgot the model's own buffers.
#
# The probe lives behind an intent extra and never in the UI: it upscales a
# synthetic image of each requested edge with the real ONNX model and logs peak
# native, Java and process memory. Sizes climb, so if the process is killed the
# last line in the log is the largest size that completed.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="com.anurag008w.memoria.debug"
ACTIVITY="deckers.thibault.aves.MainActivity"
OUT="screenshots"
EDGES="${EDGES:-256,384,512,768,1024,1280,1536}"
mkdir -p "$OUT"

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }

adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 20

# The model is downloaded by the app in normal use; here it is placed where the
# manager looks, which is files/models/<id>.onnx.
adb shell "run-as $PKG mkdir -p files/models"
adb push /tmp/realesrgan.ort /data/local/tmp/realesrgan.ort > /dev/null
adb shell "run-as $PKG cp /data/local/tmp/realesrgan.ort files/models/realesrgan_x4_anime.onnx"
adb shell "run-as $PKG ls -l files/models" || true

adb logcat -c
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" \
  --ez upscaleProbe true \
  --es modelPath "/data/user/0/$PKG/files/models/realesrgan_x4_anime.onnx" \
  --es edges "$EDGES" > /dev/null
echo "probe started with edges=$EDGES"

# The app is a debug build of a Flutter engine: it needs a moment before its
# activity is up. Waiting on the process with pidof checked too early and called
# a healthy start a death, so the loop only watches the log now.
sleep 30
for i in $(seq 1 72); do
  if adb logcat -d -s UpscaleProbe:I 2>/dev/null | grep -q "probe done"; then
    echo "probe finished after about $((30 + i * 10))s"
    break
  fi
  sleep 10
done

adb logcat -d -s UpscaleProbe:I > "$OUT/upscale-probe.txt" 2>/dev/null || true
echo "--- probe results ---"
cat "$OUT/upscale-probe.txt"
echo "--- end ---"
grep -q "result=ok" "$OUT/upscale-probe.txt" || echo "::error::no upscale completed at all"
