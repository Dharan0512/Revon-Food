#!/usr/bin/env bash
# Usage: ./run.sh customer|delivery|restaurant|admin
# Builds, installs and opens one Revon app. Uses a connected phone/emulator (set
# ANDROID_SERIAL if there are several); otherwise starts the Revon_Pixel7 emulator.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"; ADB="$SDK/platform-tools/adb"
case "${1:-}" in
  customer) P=RevonCustomer;; delivery) P=RevonDeliveryPartner;;
  restaurant) P=RevonRestaurantPartner;; admin) P=RevonSuperAdmin;;
  *) echo "Usage: $0 customer|delivery|restaurant|admin"; exit 1;;
esac
(cd "$P" && ./gradlew assembleDebug)
if ! "$ADB" devices | grep -qE '[[:space:]]device$'; then
  setsid nohup "$SDK/emulator/emulator" -avd Revon_Pixel7 >/dev/null 2>&1 &
  timeout 120 "$ADB" wait-for-device
fi
until [ "$("$ADB" shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
"$ADB" install -r "$P/app/build/outputs/apk/debug/app-debug.apk"
"$ADB" shell monkey -p "com.revon.${P,,}" -c android.intent.category.LAUNCHER 1 >/dev/null
echo "Opened $P"
