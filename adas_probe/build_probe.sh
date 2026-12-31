#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
SDK="/c/Users/Egor/AppData/Local/Android/Sdk"
BT="$SDK/build-tools/35.0.0"
AJAR="$SDK/platforms/android-35/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"

JAVAC="$JAVA_HOME/bin/javac.exe"
KEYTOOL="$JAVA_HOME/bin/keytool.exe"
AAPT2="$BT/aapt2.exe"
D8="$BT/d8.bat"
ZIPALIGN="$BT/zipalign.exe"
APKSIGNER="$BT/apksigner.bat"

rm -rf build/gen build/obj build/dex build/unsigned.apk build/aligned.apk
mkdir -p build/gen build/obj build/dex

if [ ! -f debug.keystore_probe ]; then
  "$KEYTOOL" -genkeypair -v -keystore debug.keystore_probe -storepass android -keypass android \
    -alias probe -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ADAS Probe, OU=Hobby, O=Subaru, C=RU" >/dev/null 2>&1
fi

echo "[1/4] aapt2 link"
"$AAPT2" link -o build/unsigned.apk -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build/gen --min-sdk-version 23 --target-sdk-version 31

echo "[2/4] javac"
find app/src/main/java build/gen -name "*.java" > build/sources.txt
"$JAVAC" --release 11 -encoding UTF-8 -cp "$AJAR" -d build/obj @build/sources.txt

echo "[3/4] d8"
find build/obj -name "*.class" > build/classes.txt
cmd //c "$(cygpath -w "$D8")" --lib "$(cygpath -w "$AJAR")" --min-api 23 --output "$(cygpath -w "$PWD/build/dex")" @"$(cygpath -w "$PWD/build/classes.txt")"


python - << 'EOF'
import zipfile
with zipfile.ZipFile("build/unsigned.apk", "a") as z:
    z.write("build/dex/classes.dex", "classes.dex", compress_type=zipfile.ZIP_STORED)
EOF

echo "[4/4] zipalign + apksigner"
"$ZIPALIGN" -f 4 build/unsigned.apk build/aligned.apk
cmd //c "$(cygpath -w "$APKSIGNER")" sign --ks "$(cygpath -w "$PWD/debug.keystore_probe")" \
  --ks-pass pass:android --key-pass pass:android --out adas_probe.apk build/aligned.apk
ls -la adas_probe.apk
