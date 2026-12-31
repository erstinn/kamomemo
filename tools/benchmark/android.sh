#!/bin/sh
# Runs the benchmark on the connected phone or emulator. The results end up in build/benchmark/android.
set -eu
cd "$(dirname "$0")/../.."
app=io.github.erstinn.kamomemo
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e benchmark true -e class $app.OcrBenchmark $app.test/androidx.test.runner.AndroidJUnitRunner
mkdir -p build/benchmark/android
for file in $(adb shell run-as $app ls files/benchmark | tr -d '\r'); do
  adb exec-out run-as $app cat "files/benchmark/$file" > "build/benchmark/android/$file"
done
ls -l build/benchmark/android
