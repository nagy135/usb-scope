#!/bin/sh
set -eu
cd "$(dirname "$0")"
export MACOSX_DEPLOYMENT_TARGET=14.0
app="$PWD/build/Scope Live.app"
icons="$PWD/build/ScopeLive.iconset"
mkdir -p "$icons" "$app/Contents/MacOS" "$app/Contents/Resources"
xcrun swift Icon.swift "$icons"
iconutil -c icns "$icons" -o "$app/Contents/Resources/ScopeLive.icns"
cp Info.plist "$app/Contents/"
xcrun swiftc -O main.swift -o "$app/Contents/MacOS/ScopeLive"
codesign --force --sign - "$app"
codesign --verify --strict "$app"
echo "$app"
