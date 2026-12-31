#!/bin/sh
# Runs the tests that need a phone and then the benchmark, on the connected phone or emulator. Both the debug and
# the release build have to be there. The results end up in build/benchmark/android.
set -eu
cd "$(dirname "$0")/../.."
app=io.github.erstinn.kamomemo
runner=$app.test/androidx.test.runner.AndroidJUnitRunner
results=build/benchmark/android
rm -rf $results && mkdir -p $results

use() {
  adb install -r -t "app/build/outputs/apk/$1/app-$1.apk"
  adb install -r -t "app/build/outputs/apk/androidTest/$1/app-$1-androidTest.apk"
}

run() {
  adb shell am instrument -w "$@" $runner | tee build/device-tests.log
  # It always ends well, even when tests failed.
  grep -q "^OK (" build/device-tests.log
}

# Reads the pictures and gives the results a name. Android compiles a release build better than a debug build.
read_pictures() {
  name=$1
  shift
  adb shell rm -rf "/sdcard/Android/data/$app/files/benchmark"
  run -e benchmark true "$@"
  adb pull "/sdcard/Android/data/$app/files/benchmark" build/benchmark/pulled
  for file in build/benchmark/pulled/*.json; do mv "$file" "$results/$name$(basename "$file")"; done
  rm -r build/benchmark/pulled
}

use debug
run -e class $app.DeviceTest
read_pictures debug-1- -e sets test -e class $app.OcrBenchmark#readsEveryPicture
use release
run -e class $app.DeviceTest
read_pictures "" -e class $app.OcrBenchmark
use debug
read_pictures debug-2- -e sets test -e class $app.OcrBenchmark#readsEveryPicture
use release
adb shell cmd package compile -m speed -f $app
read_pictures compiled- -e sets test -e class $app.OcrBenchmark#readsEveryPicture
ls -l $results
