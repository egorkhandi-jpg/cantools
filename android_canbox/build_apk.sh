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

rm -rf build/gen build/obj build/dex build/res.zip build/unsigned.apk build/aligned.apk
mkdir -p build/gen build/obj build/dex build/apk

if [ ! -f build/debug.keystore ]; then
  "$KEYTOOL" -genkeypair -v -keystore build/debug.keystore -storepass android -keypass android \
    -alias canbox -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Subaru Canbox, OU=Hobby, O=Subaru, C=RU" >/dev/null 2>&1
fi

echo "[1/6] aapt2 compile & link"
"$AAPT2" compile --dir app/src/main/res -o build/res.zip
"$AAPT2" link -o build/unsigned.apk -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build/gen --min-sdk-version 23 --target-sdk-version 31 \
  -A app/src/main/assets \
  build/res.zip

echo "[2/6] javac"
find app/src/main/java build/gen -name "*.java" > build/sources.txt
"$JAVAC" --release 11 -encoding UTF-8 -cp "$AJAR" -d build/obj @build/sources.txt

echo "[3/6] d8"
find build/obj -name "*.class" > build/classes.txt
cmd //c "$(cygpath -w "$D8")" --lib "$(cygpath -w "$AJAR")" --min-api 23 --output "$(cygpath -w "$PWD/build/dex")" @"$(cygpath -w "$PWD/build/classes.txt")"

echo "[4/6] add classes.dex"
python - << 'EOF'
import zipfile, os
with zipfile.ZipFile("build/unsigned.apk", "a") as z:
    z.write("build/dex/classes.dex", "classes.dex", compress_type=zipfile.ZIP_STORED)
EOF

echo "[5/6] zipalign"
"$ZIPALIGN" -f 4 build/unsigned.apk build/aligned.apk

echo "[6/6] apksigner"
cmd //c "$(cygpath -w "$APKSIGNER")" sign --ks "$(cygpath -w "$PWD/build/debug.keystore")" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$(cygpath -w "$PWD/build/subaru_canbox.apk")" "$(cygpath -w "$PWD/build/aligned.apk")"
cmd //c "$(cygpath -w "$APKSIGNER")" verify -v "$(cygpath -w "$PWD/build/subaru_canbox.apk")"

ls -la build/subaru_canbox.apk
echo "OK: $(cygpath -w "$PWD/build/subaru_canbox.apk")"
