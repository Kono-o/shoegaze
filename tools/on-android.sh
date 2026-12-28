#!/usr/bin/env bash
# Everything CI checks on a running emulator. Carries on after a failure, so one run shows them all.
mkdir -p out; adb logcat -c; adb logcat > out/logcat.txt & log=$!
a=0
# One class at a time: if the emulator itself falls over, the others still get their turn.
for c in LooksOnPhoneTest WholeAppTest; do
  timeout 1200 ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.shoegaze.$c || a=$((a + 1))
  mkdir -p out/$c; cp -r app/build/reports/androidTests app/build/outputs/connected_android_test_additional_output out/$c/ 2>/dev/null
done
tools/try-update.sh /tmp/shoegaze-0.0.1.apk /tmp/shoegaze-0.0.9.apk 0.0.9; b=$?
kill $log; echo "tests $a, update $b"; exit $((a + b))
