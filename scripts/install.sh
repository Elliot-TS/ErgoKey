#!/usr/bin/env bash
# Build the release APK and install it over adb on one phone (an update keeps settings and the personal dictionary).
# Usage: scripts/install.sh <adb serial>      (list serials with: adb devices)
# The serial is required so that the build never lands on the wrong phone by accident.
set -euo pipefail
serial="${1:?usage: scripts/install.sh <adb serial> (see: adb devices)}"
root="$(cd "$(dirname "$0")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
cd "$root/android"
./gradlew :app:assembleRelease -PrustRelease -q
apk="app/build/outputs/apk/release/app-release.apk"
ls -la "$apk"
adb -s "$serial" install -r "$apk"
cat <<MSG
Installed. On the phone: Settings > System > Keyboard > On-screen keyboard > Manage keyboards > turn on ErgoKey,
then pick it from the keyboard switcher. Open the ErgoKey app for the tutorial and the fit screen.
MSG
