#!/bin/sh
# Runs the offline tests on the connected Android phone or emulator. Installs no app: it writes one file,
# /data/local/tmp/skr-check.jar, which the next run overwrites and which you can delete.
# With a name (run.sh yourname.skr), also reads it on mainnet from the phone.
# Needs adb and ANDROID_HOME. Set ANDROID_SERIAL to choose between several devices.
set -e
case "$1" in *[!a-zA-Z0-9._-]*) echo "plain letters, digits, - and _ only" >&2; exit 1 ;; esac
cd "$(dirname "$0")/../.."
./gradlew -q --console=plain testClasses androidCheckLibs
out=build/on-android
mkdir -p "$out/dex"
jar cf "$out/main.jar" -C build/classes/kotlin/main .
jar cf "$out/test.jar" -C build/classes/kotlin/test .
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)
platform=$(ls -d "$ANDROID_HOME"/platforms/android-* | tail -1)
# 30: the names of the tests have spaces, which older formats refuse.
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 30 --output "$out/dex" \
  --lib "$platform/android.jar" "$out/main.jar" "$out/test.jar" "$out"/libs/*.jar
jar cf "$out/check.jar" -C "$out/dex" . -C src/test/resources parity.json
# The double slashes keep Git Bash on Windows from rewriting the phone's paths.
adb push "$out/check.jar" //data/local/tmp/skr-check.jar > /dev/null
adb shell "getprop ro.product.model; getprop ro.build.version.release; CLASSPATH=/data/local/tmp/skr-check.jar app_process /system/bin io.github.solanachetis.skr.OnAndroid $1"
