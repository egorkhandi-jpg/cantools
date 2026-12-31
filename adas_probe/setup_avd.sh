#!/usr/bin/env bash
# Развёртывание system image + создание AVD вручную (без sdkmanager/avdmanager).
set -euo pipefail
SDK="/c/Users/Egor/AppData/Local/Android/Sdk"
ZIP="/tmp/x86_64-31_r05.zip"
DEST="$SDK/system-images/android-31/default/x86_64"
AVDDIR="/c/Users/Egor/.android/avd"

echo "[1/3] unzip system image"
mkdir -p "$DEST"
unzip -q -o "$ZIP" -d "$DEST"
ls "$DEST" | head -5

echo "[2/3] create AVD (AdasTest)"
mkdir -p "$AVDDIR/AdasTest.avd"
cat > "$AVDDIR/AdasTest.avd/config.ini" <<'EOF'
avd.ini.encoding=UTF-8
PlayStore.enabled=false
abi.type=x86_64
hw.cpu.arch=x86_64
image.sysdir.1=system-images/android-31/default/x86_64/
tag.display=Default
tag.id=default
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.lcd.density=160
hw.lcd.height=800
hw.lcd.width=1280
hw.ramSize=2048
disk.dataPartition.size=2048
EOF
cat > "$AVDDIR/AdasTest.ini" <<'EOF'
avd.ini.encoding=UTF-8
path=C:\Users\Egor\.android\avd\AdasTest.avd
path.rel=avd\AdasTest.avd
target=android-31
EOF

echo "[3/3] ok — запуск: emulator -avd AdasTest -no-snapshot-save"
