#!/usr/bin/env bash
# Runs the whole-app test on the connected emulator, against a new and empty Hearth from its Docker image.
# Set HEARTH_SERVER to use one that's already running; it has to be empty, and reachable from the emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
adb=${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb
if [ -z "${HEARTH_SERVER:-}" ]; then
  id=$(docker run -d --rm -p 127.0.0.1::4870 "${HEARTH_IMAGE:-ghcr.io/dain98/hearth:latest}")
  trap 'docker stop -t 1 "$id" >/dev/null' EXIT
  port=$(docker port "$id" 4870/tcp | sed 's/.*://')
  for _ in $(seq 60); do curl -sf "localhost:$port/api/session" >/dev/null && break; sleep 0.5; done
  # 10.0.2.2 is this computer, seen from the emulator.
  HEARTH_SERVER=http://10.0.2.2:$port
fi
./gradlew -q assembleDebug assembleDebugAndroidTest
app=io.github.dain98.hearth.debug
"$adb" uninstall $app >/dev/null 2>&1 || true
"$adb" install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null
"$adb" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null
out=$("$adb" shell am instrument -w -e server "$HEARTH_SERVER" $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$out"
# The test skips itself without a server, and that mustn't count as passing.
grep -q '^OK (1 test)' <<<"$out"
