#!/bin/bash
# Builds and signs FocusGuard.apk with the portable JDK and SDK in C:\game\tools\android-build.
set -e
cd "$(dirname "$0")"
T=/c/game/tools/android-build; J=$(ls -d $T/jdk-17*)/bin; export JAVA_HOME=$(cygpath -w $(dirname $J)); export PATH="$J:$PATH"; B=$T/sdk/build-tools/34.0.0; JAR=$(cygpath -w $T/sdk/platforms/android-33/android.jar)
rm -rf out && mkdir -p out/classes out/dex
"$B/aapt2.exe" compile --dir res -o out/res.zip
"$B/aapt2.exe" link -I "$JAR" --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 33 --version-code 11 --version-name 3.4 -o out/base.apk out/res.zip
"$J/javac.exe" -source 1.8 -target 1.8 -bootclasspath "$JAR" -Xlint:-options -d out/classes src/local/thor/focusguard/*.java
"$B/d8.bat" --lib "$JAR" --min-api 26 --output out/dex $(find out/classes -name '*.class')
python -c "import zipfile,shutil;shutil.copy('out/base.apk','out/unsigned.apk');z=zipfile.ZipFile('out/unsigned.apk','a');z.write('out/dex/classes.dex','classes.dex');z.close()"
"$B/zipalign.exe" -f -p 4 out/unsigned.apk out/aligned.apk
[ -f focusguard.keystore ] || "$J/keytool.exe" -genkeypair -keystore focusguard.keystore -alias focusguard -keyalg RSA -keysize 2048 -validity 36500 -storepass focusguard -keypass focusguard -dname "CN=Thor Focus Guard"
"$B/apksigner.bat" sign --ks focusguard.keystore --ks-pass pass:focusguard --out FocusGuard.apk out/aligned.apk
"$B/apksigner.bat" verify FocusGuard.apk && ls -la FocusGuard.apk
