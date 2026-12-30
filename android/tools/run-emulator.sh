#!/usr/bin/env bash
# Build, install and select ErgoKey on the connected emulator or device, then open the test app.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew --no-daemon :app:assembleDebug -q -PrustRelease   # optimised core: decoding is too slow in a debug build
adb install -r app/build/outputs/apk/debug/app-debug.apk
# Stopping the app resets the chosen keyboard, so select ErgoKey afterwards.
adb shell am force-stop dev.ergokey
adb shell ime enable dev.ergokey/.ErgoKeyService
adb shell ime set dev.ergokey/.ErgoKeyService
adb shell am start -n dev.ergokey/.MainActivity
