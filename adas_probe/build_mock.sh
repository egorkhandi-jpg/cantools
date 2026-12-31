#!/usr/bin/env bash
# Сборка мока ADAS-сервиса (subaru.adasmock) — те же com.ankai.* классы, что и в пробнике.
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

rm -rf mock/build/gen mock/build/obj mock/build/dex mock/build/unsigned.apk mock/build/aligned.apk
mkdir -p mock/build/gen mock/build/obj mock/build/dex

if [ ! -f debug.keystore_mock ]; then
  "$KEYTOOL" -genkeypair -v -keystore debug.keystore_mock -storepass android -keypass android \
    -alias probe -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ADAS Probe, OU=Hobby, O=Subaru, C=RU" >/dev/null 2>&1
fi

echo "[1/4] aapt2 link"
"$AAPT2" link -o mock/build/unsigned.apk -I "$AJAR" \
  --manifest mock/src/main/AndroidManifest.xml \
  --java mock/build/gen --min-sdk-version 23 --target-sdk-version 31

echo "[2/4] javac"
find mock/src/main/java app/src/main/java mock/build/gen -name "*.java" > mock/build/sources.txt
"$JAVAC" --release 11 -encoding UTF-8 -cp "$AJAR" -d mock/build/obj @mock/build/sources.txt

echo "[3/4] d8"
find mock/build/obj -name "*.class" > mock/build/classes.txt
cmd //c "$(cygpath -w "$D8")" --lib "$(cygpath -w "$AJAR")" --min-api 23 --output "$(cygpath -w "$PWD/mock/build/dex")" @"$(cygpath -w "$PWD/mock/build/classes.txt")"


python - << 'EOF'
import zipfile
with zipfile.ZipFile("mock/build/unsigned.apk", "a") as z:
    z.write("mock/build/dex/classes.dex", "classes.dex", compress_type=zipfile.ZIP_STORED)
EOF

echo "[4/4] zipalign + apksigner"
"$ZIPALIGN" -f 4 mock/build/unsigned.apk mock/build/aligned.apk
cmd //c "$(cygpath -w "$APKSIGNER")" sign --ks "$(cygpath -w "$PWD/debug.keystore_mock")" \
  --ks-pass pass:android --key-pass pass:android --out adas_mock.apk mock/build/aligned.apk
ls -la adas_mock.apk
