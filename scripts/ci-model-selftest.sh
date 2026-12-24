#!/usr/bin/env bash
# Runs every catalogue model through the app's own upscale path on a synthetic
# image and checks the output is real: exactly the requested size, not blank, not
# a copy of the source. A model that is listed but cannot produce an image is a
# row that has to be pulled, so this fails the job when one does.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="com.anurag008w.memoria.debug"
ACTIVITY="deckers.thibault.aves.MainActivity"
OUT="screenshots"
MODELS_DIR="${MODELS_DIR:-/tmp/models}"
EDGE="${EDGE:-160}"
SCALE="${SCALE:-2}"
mkdir -p "$OUT"

adb install -r "$APK" || { echo "::error::install failed"; exit 1; }
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 15

adb shell "run-as $PKG mkdir -p files/models"
PATHS=""
for f in "$MODELS_DIR"/*.onnx; do
  [ -s "$f" ] || continue
  base=$(basename "$f")
  adb push "$f" "/data/local/tmp/$base" > /dev/null || continue
  adb shell "run-as $PKG cp /data/local/tmp/$base files/models/$base" || continue
  if [ -n "$PATHS" ]; then PATHS="$PATHS,/data/user/0/$PKG/files/models/$base"; else PATHS="/data/user/0/$PKG/files/models/$base"; fi
done
echo "--- models placed on the device ---"
adb shell "run-as $PKG ls -l files/models" || true
echo "model paths: $PATHS"
[ -n "$PATHS" ] || { echo "::error::no models were placed on the device"; exit 1; }

adb logcat -c
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" \
  --ez modelSelfTest true \
  --es modelPaths "$PATHS" \
  --ei sourceEdge "$EDGE" \
  --ei scale "$SCALE" > /dev/null
echo "self test started: edge=$EDGE scale=$SCALE"

# Each model loads its own session, so this waits on the done marker rather than
# on a fixed sleep: the heavy ones take minutes.
done_marker=0
for i in $(seq 1 90); do
  sleep 10
  if adb logcat -d -s ModelSelfTest 2>/dev/null | grep -q "self test done"; then done_marker=1; break; fi
done

adb logcat -d -s ModelSelfTest > "$OUT/model-selftest.txt" 2>/dev/null || true
echo "--- model self test ---"
cat "$OUT/model-selftest.txt"
# ::error:: annotates; it does not fail the step. Without an explicit exit the
# job reported success while two models had failed, which is the opposite of
# what this script is for.
failed=0
if [ "$done_marker" != "1" ]; then echo "::error::the self test did not finish"; failed=1; fi

placed=$(echo "$PATHS" | tr ',' '\n' | wc -l)
ran=$(grep -c "model=" "$OUT/model-selftest.txt" || true)
ok=$(grep "model=" "$OUT/model-selftest.txt" | grep -c "result=ok" || true)
# Only the models the app actually offers can fail this gate. The job also
# places candidates that are not shipped, and a candidate that cannot run is a
# note, not a broken product: two of them need extra model inputs the app does
# not feed (alpha, denoise_strength), which is why they are candidates.
SHIPPED="realesrgan_x4_anime.onnx realesr-animevideov3_fp32.onnx RealESRGAN_x4plus_anime_6B_fp32.onnx RealESRGAN_x4plus_fp32.onnx"
bad=0
for line in $(grep "model=" "$OUT/model-selftest.txt" | grep -v "result=ok" | sed -n 's/.*model=\([^ ]*\).*/\1/p'); do
  case " $SHIPPED " in
    *" $line "*) echo "::error::offered model $line did not produce a correct image and must be pulled"; bad=$((bad + 1)) ;;
    *) echo "note: candidate $line did not run; it is not offered in the app" ;;
  esac
done
echo "models placed: $placed, ran: $ran, ok: $ok, not ok: $bad"
if [ "$ran" -lt "$placed" ]; then
  echo "::error::only $ran of $placed models reported a result"
  failed=1
fi
if [ "$bad" != "0" ]; then
  echo "::error::$bad offered model(s) did not produce a correct image and must be pulled"
  failed=1
fi
exit "$failed"
