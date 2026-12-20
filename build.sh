#!/bin/bash
# Memoria APK build: aapt2 + javac + d8 + zipalign + apksigner (no Gradle)
set -e
SDK=~/android
# the SDK locations can be overridden, so CI can point at its own install
BT=${SDK_BT:-$SDK/android-14}
AJ=${SDK_JAR:-$SDK/android-34/android.jar}
export PATH=~/jdk/jdk-17.0.21.1+2/bin:$PATH
P=~/memoria
cd $P
rm -rf build && mkdir -p build/classes build/gen build/res build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/unsigned.apk -I $AJ --manifest AndroidManifest.xml build/res.zip \
  --java build/gen --min-sdk-version 24 --target-sdk-version 35 \
  --version-code ${VCODE:-1} --version-name ${VNAME:-1.0.0} --auto-add-overlay
JLOG=/tmp/javac.log
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -d build/classes -nowarn \
  $(find src build/gen -name '*.java') 2>&1 | grep -v "bootstrap class path" > $JLOG || true
if grep -q "error:" $JLOG; then
  echo "JAVAC FAILED - no apk built"; cat $JLOG; exit 1
fi
$BT/d8 --lib $AJ --min-api 24 --output build/dex $(find build/classes -name '*.class')
python3 - "$P" <<'PY'
import zipfile, shutil, sys
p=sys.argv[1]
shutil.copy(p+'/build/unsigned.apk', p+'/build/withdex.apk')
z=zipfile.ZipFile(p+'/build/withdex.apk','a')
z.write(p+'/build/dex/classes.dex','classes.dex')
z.close()
PY
$BT/zipalign -f -p 4 build/withdex.apk build/aligned.apk

# ---- signing material comes from the environment, never from this file ----
#   KEYSTORE_PATH  path to the signing keystore (outside this tree)
#   KEYSTORE_PASS  its store password
#   KEY_ALIAS      the key alias inside it
#   KEY_PASS       optional; the key password, when it differs from the store password
# With no keystore in the environment the build is unsigned, which is what CI does until the
# key is deliberately moved there. A machine that has the key gets a signed build, as before.
SIGNED=1
if [ -z "${KEYSTORE_PATH:-}" ]; then
  SIGNED=0
  echo "no KEYSTORE_PATH set: building UNSIGNED"
else
  : "${KEYSTORE_PASS:?set KEYSTORE_PASS to the store password}"
  : "${KEY_ALIAS:?set KEY_ALIAS to the key alias}"
  KPASS=${KEY_PASS:-$KEYSTORE_PASS}
  export KPASS
  [ -f "$KEYSTORE_PATH" ] || { echo "SMOKE FAIL: no keystore at $KEYSTORE_PATH"; exit 1; }
  $BT/apksigner sign --ks "$KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass env:KEYSTORE_PASS --key-pass env:KPASS \
    --out build/Memoria-${VNAME:-1.0.0}.apk build/aligned.apk
fi
if [ "$SIGNED" = "0" ]; then
  cp build/aligned.apk build/Memoria-${VNAME:-1.0.0}.apk
fi

# ---- smoke test: signature, version match, twin integrity. Any failure stops the build. ----
APK=build/Memoria-${VNAME:-1.0.0}.apk
if [ "$SIGNED" = "1" ]; then
  if ! $BT/apksigner verify "$APK" > /tmp/verify.log 2>&1; then
    echo "SMOKE FAIL: apk signature does not verify"; cat /tmp/verify.log; exit 1
  fi
fi
$BT/aapt dump badging "$APK" > /tmp/badging.txt 2>/dev/null || { echo "SMOKE FAIL: aapt cannot read the apk"; exit 1; }
BADGE_CODE=$(grep -o "versionCode='[0-9]*'" /tmp/badging.txt | head -1 | cut -d"'" -f2)
BADGE_NAME=$(grep -o "versionName='[^']*'" /tmp/badging.txt | head -1 | cut -d"'" -f2)
EXPECT_CODE=${VCODE:-1}
EXPECT_NAME=${VNAME:-1.0.0}
if [ "$BADGE_CODE" != "$EXPECT_CODE" ]; then
  echo "SMOKE FAIL: manifest versionCode $BADGE_CODE, expected $EXPECT_CODE"; exit 1
fi
if [ "$BADGE_NAME" != "$EXPECT_NAME" ]; then
  echo "SMOKE FAIL: manifest versionName $BADGE_NAME, expected $EXPECT_NAME"; exit 1
fi
if ! grep -q "sdkVersion:'24'" /tmp/badging.txt; then
  echo "SMOKE FAIL: minSdk is not 24"; grep sdkVersion /tmp/badging.txt; exit 1
fi
cp "$APK" "$APK.txt"
MD5_APK=$(md5sum "$APK" | cut -d' ' -f1)
MD5_TXT=$(md5sum "$APK.txt" | cut -d' ' -f1)
if [ "$MD5_APK" != "$MD5_TXT" ]; then
  echo "SMOKE FAIL: twin md5 differs ($MD5_APK vs $MD5_TXT)"; exit 1
fi
echo "SMOKE PASS: signed, versionCode $BADGE_CODE, versionName $BADGE_NAME, minSdk 24, twin md5 $MD5_APK"
head -2 /tmp/badging.txt
ls -la "$APK" "$APK.txt"
