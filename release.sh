#!/bin/sh
# Build and sign with the same private key for every update.
set -eu
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK directory}"
tools="$ANDROID_HOME/build-tools/36.0.0"
keys="${SCOPE_SIGNING_DIR:-$HOME/.android/usb-scope}"
if [ ! -r "$keys/release.p12" ] || [ ! -r "$keys/password" ]; then
    echo "Missing release.p12 or password in $keys. See README.md." >&2
    exit 1
fi

./gradlew :app:assembleRelease :app:lintRelease
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/zipalign" -c -P 16 4 "$unsigned"
"$tools/apksigner" sign --ks "$keys/release.p12" --ks-key-alias scope \
    --ks-pass "file:$keys/password" --v4-signing-enabled false \
    --out Scope.apk "$unsigned"
"$tools/apksigner" verify --verbose --print-certs Scope.apk
