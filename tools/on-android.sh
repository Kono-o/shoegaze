#!/usr/bin/env bash
# Everything CI checks on a running emulator. Carries on after a failure, so one run shows them all.
mkdir -p out; adb logcat -c; adb logcat > out/logcat.txt & log=$!
./gradlew connectedDebugAndroidTest; a=$?
tools/try-update.sh /tmp/shoegaze-0.0.1.apk /tmp/shoegaze-0.0.9.apk 0.0.9; b=$?
kill $log; echo "tests $a, update $b"; exit $((a + b))
