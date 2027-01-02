#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
JAVAC="$JAVA_HOME/bin/javac.exe"
JAVA="$JAVA_HOME/bin/java.exe"
SRC="app/src/main/java/com/subaru/canbox"

rm -rf build/test_obj
mkdir -p build/test_obj
"$JAVAC" --release 11 -encoding UTF-8 -d build/test_obj \
  "$SRC/TpmsProtocol.java" "$SRC/FuelSmoother.java" "$SRC/CarState.java" "$SRC/Op2StreamParser.java" "$SRC/TwProtocol.java" \
  "$SRC/MaintenanceItem.java" "$SRC/ReverseGeometry.java" "$SRC/ReverseGate.java" "$SRC/ButtonStyle.java" \
  "$SRC/IsoTp.java" "$SRC/IsoTpTx.java" "$SRC/Ssm4Security.java" "$SRC/DtcDictionary.java" "$SRC/Ssm4Client.java" \
  "$SRC/ClimatePopupStyle.java" "$SRC/SpeedcamStore.java" "$SRC/GlbModel.java" "$SRC/VehicleCommand.java" \
  tests/V11Test.java tests/V12Test.java tests/V13Test.java tests/V14Test.java tests/V15Test.java tests/V16Test.java tests/V17Test.java tests/V18Test.java tests/V19Test.java tests/V20Test.java tests/V21Test.java tests/V22Test.java tests/V23Test.java tests/V24Test.java tests/V25Test.java tests/V26Test.java tests/V27Test.java tests/V28Test.java tests/V30Test.java tests/V31Test.java tests/V32Test.java tests/V33Test.java tests/V34Test.java tests/V35Test.java tests/V36Test.java
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V11Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V12Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V13Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V14Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V15Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V16Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V17Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V18Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V19Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V20Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V21Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V22Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V23Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V24Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V25Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V26Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V27Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V28Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V30Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V31Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V32Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V33Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V34Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V35Test
"$JAVA" -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp build/test_obj V36Test
rm -rf build/test_obj
