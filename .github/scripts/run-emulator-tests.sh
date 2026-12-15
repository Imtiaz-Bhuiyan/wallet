#!/usr/bin/env bash
set -u

chmod +x ./gradlew
adb shell input keyevent 82 || true
adb shell wm dismiss-keyguard || true
adb logcat -c || true

mkdir -p emulator-screenshots

./gradlew :app:connectedGithubDebugAndroidTest :test-bank-notifier:installDebug
TEST_STATUS=$?

echo "=== ANDROID TEST STATUS: $TEST_STATUS ==="
if [ "$TEST_STATUS" -ne 0 ]; then
  echo "=== LOGCAT ERRORS ==="
  adb logcat -d -v time AndroidRuntime:E TestRunner:I Compose:E *:S | tail -n 120 || true
  adb exec-out screencap -p > emulator-screenshots/failure_screen.png || true
fi

# Verify synthetic bank notification delivery end-to-end
adb shell cmd notification allow_listener app.imtiaz.wallet.v2.debug/app.imtiaz.wallet.service.WalletNotificationListenerService || true
adb shell "am broadcast -a app.imtiaz.testbanknotifier.POST_NOTIFICATION -n app.imtiaz.testbanknotifier/.PostBankNotificationReceiver --es title 'LHV' --es text 'Card payment of EUR 12.50 at Rimi'" || true
sleep 3

# Pull all captured Compose screenshots from app external files dir
for f in $(adb shell "find /storage/emulated/0/Android/data -name '*.png' 2>/dev/null" | tr -d '\r'); do
  echo "Pulling $f"
  adb pull "$f" emulator-screenshots/ || true
done
ls -la emulator-screenshots/

exit $TEST_STATUS
