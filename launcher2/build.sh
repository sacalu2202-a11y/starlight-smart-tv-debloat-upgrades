#!/bin/bash
# Compileaza TV Lite 2 -> tvlite2.apk
set -e
cd "$(dirname "$0")"
T=../tools
export JAVA_HOME=$(echo $T/jdk-*); export PATH=$JAVA_HOME/bin:$PATH
BT=$T/sdk/build-tools/34.0.0; AJ=$T/sdk/platforms/android-28/android.jar
rm -rf build && mkdir -p build/classes build/dex
# aplicatia de telefon, data de televizor prin codul QR (compileaza intai ../remote-phone)
mkdir -p build/assets
TEL=../remote-phone/tvremote.apk; [ -f $TEL ] || TEL=../apk/tv-lite-remote-telefon.apk
cp $TEL build/assets/telefon.apk
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -A assets -A build/assets -I $AJ --manifest AndroidManifest.xml -o build/unsigned.apk build/res.zip --java build/gen
javac -source 8 -target 8 -bootclasspath $AJ:$BT/core-lambda-stubs.jar -classpath $AJ -d build/classes -Xlint:-options $(find src build/gen -name '*.java')
$BT/d8 --min-api 21 --release --lib $AJ --output build/dex $(find build/classes -name '*.class')
cp build/unsigned.apk build/app.apk
(cd build/dex && zip -q ../app.apk classes.dex)
$BT/zipalign -f 4 build/app.apk build/aligned.apk
[ -f tvlite2.keystore ] || keytool -genkeypair -keystore tvlite2.keystore -alias tvlite2 -keyalg RSA -keysize 2048 -validity 20000 -storepass tvlite123 -keypass tvlite123 -dname "CN=TV Lite 2"
$BT/apksigner sign --ks tvlite2.keystore --ks-pass pass:tvlite123 --out tvlite2.apk build/aligned.apk
ls -la tvlite2.apk
