#!/bin/bash
# Installs XcodeGen on the build machine. The download has code for both kinds of Mac.
set -euo pipefail
curl -sSfL -o /tmp/xcodegen.zip https://github.com/yonaskolb/XcodeGen/releases/download/2.45.3/xcodegen.zip
unzip -qo /tmp/xcodegen.zip -d /tmp
echo /tmp/xcodegen/bin >> "$GITHUB_PATH"
