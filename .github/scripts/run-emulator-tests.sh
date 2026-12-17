#!/usr/bin/env bash
set -euo pipefail

chmod +x ./gradlew
adb shell input keyevent 82 || true
adb shell wm dismiss-keyguard || true
adb logcat -c || true

mkdir -p emulator-screenshots

# Install synthetic bank notifier BEFORE instrumentation tests and grant POST_NOTIFICATIONS on Android 13/14+
./gradlew :test-bank-notifier:installDebug
adb shell pm grant app.imtiaz.testbanknotifier android.permission.POST_NOTIFICATIONS
adb shell appops set app.imtiaz.testbanknotifier POST_NOTIFICATION allow || true

set +e
./gradlew :app:connectedGithubAutocaptureDebugAndroidTest
TEST_STATUS=$?
set -e

echo "=== ANDROID TEST STATUS: $TEST_STATUS ==="
adb pull /sdcard/Download/wallet-screenshots/. emulator-screenshots/ || true
ls -la emulator-screenshots/

if [ "$TEST_STATUS" -ne 0 ]; then
  echo "=== LOGCAT ERRORS ==="
  adb logcat -d -v time AndroidRuntime:E TestRunner:I Compose:E *:S | tail -n 150 || true
  adb exec-out screencap -p > emulator-screenshots/failure_screen.png || true
  exit "$TEST_STATUS"
fi

# Assert expected screenshots were actually generated
test -s emulator-screenshots/01_home_dark.png
test -s emulator-screenshots/08_home_light.png

exit 0
