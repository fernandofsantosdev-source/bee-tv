#!/bin/bash
# Build manual sem Gradle: compila o Java do app, gera dex e injeta no APK base.
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME=$PWD/.toolchain/jdk21; export PATH=$JAVA_HOME/bin:$PATH
AJAR=$PWD/.toolchain/android-sdk/platforms/android-35/android.jar
BT=$PWD/.toolchain/android-sdk/build-tools/35.0.0
CP=$AJAR:android/app/build/intermediates/compile_and_runtime_not_namespaced_r_class_jar/release/processReleaseResources/R.jar:$(find .toolchain/manual-deps -name classes.jar | tr '\n' ':')$(find .toolchain/gradle-home/caches/modules-2 -name "*.jar" | grep -v sources | head -300 | tr '\n' ':')
rm -rf /tmp/bee-manual/classes /tmp/bee-manual/dex /tmp/bee-manual/apk
mkdir -p /tmp/bee-manual/classes /tmp/bee-manual/dex /tmp/bee-manual/apk
javac -proc:none -encoding UTF-8 -source 17 -target 17 -cp "$CP" -d /tmp/bee-manual/classes android/app/src/main/java/br/com/nexustv/app/*.java
echo "classes: $(ls /tmp/bee-manual/classes/br/com/nexustv/app/*.class | wc -l)"
$BT/d8 --lib $AJAR --min-api 26 --output /tmp/bee-manual/dex $(find /tmp/bee-manual/classes -name '*.class')
cd /tmp/bee-manual/apk && unzip -q ~/workspace/nexus-tv/release/BEE-TV-release.apk && cp /tmp/bee-manual/dex/classes.dex classes.dex
python3 ~/workspace/nexus-tv/tools/patch-manifest.py AndroidManifest.xml
rm -rf META-INF && rm -f /tmp/bee-manual/bee-unsigned.apk /tmp/bee-manual/bee-aligned.apk
zip -q -r /tmp/bee-manual/bee-unsigned.apk . && $BT/zipalign -f 4 /tmp/bee-manual/bee-unsigned.apk /tmp/bee-manual/bee-aligned.apk
cd ~/workspace/nexus-tv && PASS=$(cat release/bee-tv-keystore-senha.txt)
$BT/apksigner sign --ks release/bee-tv-release.keystore --ks-pass pass:$PASS --ks-key-alias bee-tv --key-pass pass:$PASS --out release/BEE-TV-release.apk /tmp/bee-manual/bee-aligned.apk
rm -f release/BEE-TV-release.apk.idsig
$BT/aapt2 dump badging release/BEE-TV-release.apk | head -2
