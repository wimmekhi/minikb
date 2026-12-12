#!/bin/bash
# 用法：bash build.sh <versionCode> <versionName>   产物 out/onerow-<versionName>.apk
set -e
cd "$(dirname "$0")"
T=/workspace/work/android; J=$T/jdk/bin; AAPT2=$T/armtools/build-tools/aapt2; ZA=$T/armtools/build-tools/zipalign; PLAT=$T/android-34/android.jar
VC=${1:-1}; VN=${2:-1.0}
rm -rf build && mkdir -p build/classes build/gen out
$AAPT2 compile --dir res -o build/res.zip
$AAPT2 link -I $PLAT --manifest AndroidManifest.xml -A assets -o build/base.apk --java build/gen --min-sdk-version 26 --target-sdk-version 34 --version-code $VC --version-name $VN build/res.zip
$J/javac -nowarn -source 8 -target 8 -bootclasspath $PLAT -classpath $PLAT -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v "warning" || true
$J/java -cp $T/android-14/lib/d8.jar com.android.tools.r8.D8 --release --min-api 26 --lib $PLAT --output build $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk && (cd build && zip -q -j unsigned.apk classes.dex)
$ZA -f -p 4 build/unsigned.apk build/aligned.apk
$J/java -jar $T/android-14/lib/apksigner.jar sign --ks release.jks --ks-pass file:ks.pass --out out/onerow-$VN.apk build/aligned.apk
$J/java -jar $T/android-14/lib/apksigner.jar verify --print-certs out/onerow-$VN.apk | head -3
ls -la out/
