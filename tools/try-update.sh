#!/usr/bin/env bash
# Tries a whole in-app update on a connected Android: installs an old build, publishes a
# newer one on this machine, and lets the app find, download and install it.
# Usage: tools/try-update.sh old.apk new.apk new-version   (both built with -Pshoegaze.feed)
set -euo pipefail
old=$1 new=$2 version=$3 port=8765
dir=$(mktemp -d); trap 'kill $server 2>/dev/null || true; rm -rf "$dir"' EXIT
cp "$new" "$dir/shoegaze.apk"
cat > "$dir/latest.json" <<J
{"tag_name":"v$version","draft":false,"prerelease":false,"body":"A test release.","assets":[{"name":"shoegaze.apk","size":$(stat -c%s "$new"),"digest":"sha256:$(sha256sum "$new" | cut -d' ' -f1)","browser_download_url":"http://127.0.0.1:$port/shoegaze.apk"}]}
J
python3 -m http.server $port --bind 127.0.0.1 --directory "$dir" >/dev/null 2>&1 & server=$!
adb reverse tcp:$port tcp:$port
adb uninstall app.shoegaze >/dev/null 2>&1 || true
adb install "$old"
adb shell appops set app.shoegaze REQUEST_INSTALL_PACKAGES allow
installed() { adb shell dumpsys package app.shoegaze | grep -m1 versionName | tr -d '\r ' | cut -d= -f2; }
shot() { mkdir -p out; adb exec-out screencap -p > "out/update-$1.png"; }
# Taps the first thing on screen whose text is exactly $1.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  local b; b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -iE "text=\"$1\"" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tail -1 | grep -oE '[0-9]+' | tr '\n' ' ') || return 1
  [ -n "$b" ] || return 1
  read -r l t r d <<<"$b"; adb shell input tap $(((l + r) / 2)) $(((t + d) / 2))
}
echo "installed $(installed)"
adb shell am start -W -n app.shoegaze/.MainActivity >/dev/null
offered=
for i in $(seq 40); do
  [ "$(installed)" = "$version" ] && { echo "updated itself to $version"; exit 0; }
  if tap Update || tap Install; then [ -z "$offered" ] && echo "tapped Update"; offered=1; sleep 2; shot "$i"; else sleep 2; fi
done
shot stuck; echo "still on $(installed)"; adb logcat -d | grep -E "Shoegaze|PackageInstaller" | tail -40; exit 1
