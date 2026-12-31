#!/bin/sh
# Runs the tests that need a phone and then the benchmark, on the connected phone or emulator:
#
#     ./gradlew :app:assembleRelease :app:assembleReleaseAndroidTest -PtestBuildType=release
#     tools/benchmark/android.sh
#
# It takes the release build, because Android runs a debug build at half the speed. The results end up in
# build/benchmark/android.
set -eu
cd "$(dirname "$0")/../.."
app=io.github.erstinn.kamomemo
apks=app/build/outputs/apk
results=build/benchmark/android
rm -rf build/benchmark/pulled $results && mkdir -p build/benchmark

run() {
  adb shell am instrument -w "$@" $app.test/androidx.test.runner.AndroidJUnitRunner | tee build/device-tests.log
  # It always ends well, even when tests failed.
  grep -q "^OK (" build/device-tests.log
}

adb install -r -t "$apks/release/app-$(adb shell getprop ro.product.cpu.abi | tr -d '\r')-release.apk"
adb install -r -t $apks/androidTest/release/app-release-androidTest.apk
run -e class $app.DeviceTest
adb shell rm -rf "/sdcard/Android/data/$app/files/benchmark"
run -e benchmark true -e class $app.OcrBenchmark
adb pull "/sdcard/Android/data/$app/files/benchmark" $results
ls -l $results
