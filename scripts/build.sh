#!/usr/bin/env bash
# Needs JDK 17 and the Android SDK (ANDROID_HOME set, platform 35). Gradle 8.9+ on PATH or a wrapper.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ ! -f gradlew ]; then gradle wrapper --gradle-version 8.9; fi
./gradlew --no-daemon testDebugUnitTest assembleDebug
APK=app/build/outputs/apk/debug/app-debug.apk
echo "APK: $APK"
command -v adb >/dev/null && adb install -r "$APK" || echo "adb not found: copy the APK to the phone and open it."
