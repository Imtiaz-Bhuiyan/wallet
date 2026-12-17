#!/usr/bin/env bash
set -euo pipefail

chmod +x ./gradlew
adb shell input keyevent 82 || true
adb shell wm dismiss-keyguard || true
adb logcat -c || true

mkdir -p emulator-screenshots

# Install synthetic bank notifier BEFORE instrumentation tests so the real NotificationListenerService test exercises it end-to-end
./gradlew :test-bank-notifier:installDebug

# Pre-allow notification listener for the autocapture debug build
adb shell cmd notification allow_listener app.imtiaz.wallet.v2.debug/app.imtiaz.wallet.service.WalletNotificationListenerService

set +e
./gradlew :app:connectedGithubAutocaptureDebugAndroidTest
TEST_STATUS=$?
set -e

echo "=== ANDROID TEST STATUS: $TEST_STATUS ==="
if [ "$TEST_STATUS" -ne 0 ]; then
  echo "=== LOGCAT ERRORS ==="
  adb logcat -d -v time AndroidRuntime:E TestRunner:I Compose:E *:S | tail -n 120 || true
  adb exec-out screencap -p > emulator-screenshots/failure_screen.png || true
  exit "$TEST_STATUS"
fi

# Pull all captured screenshots from /sdcard/Download/wallet-screenshots
adb pull /sdcard/Download/wallet-screenshots/. emulator-screenshots/
ls -la emulator-screenshots/

# Assert expected screenshots were actually generated
test -s emulator-screenshots/01_home_dark.png
test -s emulator-screenshots/08_home_light.png

exit 0
