#!/usr/bin/env bash
# Publishes a version. Needs the signing key, so it runs on the maintainer's machine, not in CI.
# Usage: tools/release.sh 0.0.2 notes.md
set -euo pipefail
cd "$(dirname "$0")/.."
v=$1 notes=$2 sdk=${ANDROID_HOME:?set ANDROID_HOME}
grep -q "getOrElse(\"$v\")" app/build.gradle.kts || { echo "Set the version in app/build.gradle.kts to $v and commit it first"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Commit your changes first"; exit 1; }
[ "$(git rev-parse HEAD)" = "$(git rev-parse '@{u}')" ] || { echo "Push first"; exit 1; }
./gradlew assembleRelease
apk=app/build/outputs/apk/release/app-release.apk; tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
"$tools/apksigner" verify --print-certs "$apk" | grep "SHA-256 digest"
"$tools/aapt2" dump badging "$apk" | grep -q "versionName='$v'" || { echo "That APK isn't $v"; exit 1; }
mkdir -p out; cp "$apk" "out/shoegaze-$v.apk"
gh release create "v$v" "out/shoegaze-$v.apk" --target "$(git rev-parse HEAD)" --title "Shoegaze $v" --notes-file "$notes"
