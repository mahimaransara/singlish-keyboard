#!/bin/bash
# Builds an .ipa without an Apple account. Whoever installs it signs it with their own (see README.md).
set -euo pipefail
cd "$(dirname "$0")/.."
xcodegen --quiet
xcodebuild build -project SinglishKeyboard.xcodeproj -scheme SinglishKeyboard -configuration Release -sdk iphoneos \
  -destination generic/platform=iOS -derivedDataPath /tmp/build-ipa CODE_SIGNING_ALLOWED=NO > /tmp/ipa.log 2>&1 \
  || { grep -E "error:|FAILED" /tmp/ipa.log | sort -u | head -60; exit 1; }
app=/tmp/build-ipa/Build/Products/Release-iphoneos/SinglishKeyboard.app
# An empty signature that names the shared folder, so installing tools know to ask for it.
codesign -f -s - --entitlements Keyboard/Keys.entitlements "$app/PlugIns/Keys.appex"
codesign -f -s - --entitlements App/App.entitlements "$app"
rm -rf /tmp/pack && mkdir -p /tmp/pack/Payload && cp -R "$app" /tmp/pack/Payload/
version=$(grep 'MARKETING_VERSION:' project.yml | cut -d'"' -f2)
(cd /tmp/pack && zip -qry "/tmp/singlish-keyboard-ios-$version.ipa" Payload)
du -sh "$app" "$app/PlugIns/Keys.appex" /tmp/*.ipa
