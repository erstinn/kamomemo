#!/bin/sh
# Runs the tests that need a phone and then the benchmark, on the connected phone or emulator. The release build
# has to be there, because Android runs a debug build at half the speed. The results end up in build/benchmark/android.
set -eu
cd "$(dirname "$0")/../.."
app=io.github.erstinn.kamomemo
runner=$app.test/androidx.test.runner.AndroidJUnitRunner
results=build/benchmark/android
rm -rf $results && mkdir -p $results

run() {
  adb shell am instrument -w "$@" $runner | tee build/device-tests.log
  # It always ends well, even when tests failed.
  grep -q "^OK (" build/device-tests.log
}

# Reads the pictures and gives the results a name.
read_pictures() {
  name=$1
  shift
  adb shell rm -rf "/sdcard/Android/data/$app/files/benchmark"
  run -e benchmark true "$@"
  adb pull "/sdcard/Android/data/$app/files/benchmark" build/benchmark/pulled
  for file in build/benchmark/pulled/*.json; do mv "$file" "$results/$name$(basename "$file")"; done
  rm -r build/benchmark/pulled
}

adb install -r -t app/build/outputs/apk/release/app-release.apk
adb install -r -t app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
run -e class $app.DeviceTest
for round in 1 2; do
  for way in off arena shrink default; do
    read_pictures "$way-$round-" -e sets test -e way $way -e class $app.OcrBenchmark#readsEveryPicture
  done
done
read_pictures "" -e class $app.OcrBenchmark
ls -l $results
