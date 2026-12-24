#!/bin/bash
# Builds the app, turns the keyboard on in a simulator, and runs all tests. Pictures go to /tmp/shots.
set -euo pipefail
say() { echo "$(date +%T) $*"; }
cd "$(dirname "$0")/.."
xcodegen --quiet
device=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
all = [d for r, l in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in r for d in l]
phones = [d for d in all if d["name"].startswith("iPhone") and "Pro" not in d["name"]]
print((phones or all)[-1]["udid"])')
xcrun simctl list devices | grep "$device"
defaults write com.apple.iphonesimulator ConnectHardwareKeyboard -bool false
xcrun simctl boot "$device" || true
common=(-project SinglishKeyboard.xcodeproj -scheme SinglishKeyboard -destination "id=$device" -derivedDataPath /tmp/build)
say building
xcodebuild build-for-testing "${common[@]}" > /tmp/build.log 2>&1 || { grep -E "error:|warning: unre|FAILED" /tmp/build.log | sort -u | head -60; exit 1; }
grep -E "/ios/.*warning:" /tmp/build.log | sort -u | head -30 || true
say waiting for the simulator
xcrun simctl bootstatus "$device" -b > /dev/null
xcrun simctl install "$device" /tmp/build/Build/Products/Debug-iphonesimulator/SinglishKeyboard.app
xcrun simctl spawn "$device" defaults write -g AppleKeyboards -array lk.singlish.keyboard.keys "en_US@sw=QWERTY;hw=Automatic"
xcrun simctl spawn "$device" defaults write -g AppleKeyboardsExpanded -int 1
xcrun simctl spawn "$device" defaults write com.apple.keyboard.preferences DidShowContinuousPathIntroduction -bool true
# Without moving pictures the slow simulators of the build machines keep up.
xcrun simctl spawn "$device" defaults write com.apple.Accessibility ReduceMotionEnabled -bool true
say testing
xcodebuild test-without-building "${common[@]}" -parallel-testing-enabled NO -test-timeouts-enabled YES -maximum-test-execution-time-allowance 900 > /tmp/test.log 2>&1 && ok=0 || ok=1
grep -E "error:|Test Case .*(passed|failed)|Executed|crash" /tmp/test.log | head -80
cp ~/Library/Logs/DiagnosticReports/{Keys,SinglishKeyboard}*.ips /tmp/shots/ 2>/dev/null || true
say done
exit $ok
