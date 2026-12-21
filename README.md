# Scope

Scope includes two offline viewers for the Generic HD inspection camera with USB ID `349c:0411`. The [macOS player](macos/) uses AVFoundation. The [Android app](app/) supports live viewing and PNG capture.

## Scope Live for macOS

Use macOS 14 or newer and Xcode or the Command Line Tools with Swift and the macOS 14 SDK or newer. From the repository root, build and install the app in your user Applications folder.

```sh
./macos/build.sh
mkdir -p "$HOME/Applications"
ditto "macos/build/Scope Live.app" "$HOME/Applications/Scope Live.app"
open "$HOME/Applications/Scope Live.app"
```

Connect the probe before opening Scope Live and allow camera access when prompted. The player selects only the external camera matching `349c:0411`. The header shows the frame dimensions and measured frame rate. Press Space to freeze or resume, use **Rotate** and **Mirror** to orient the picture, and click **Stop** to quit. Video stays in memory.

The build script renders the lens icon at Finder and Dock sizes, bundles it with the player and ad hoc signs the app for local use. Rebuilding may trigger a new camera permission prompt.

## Scope for Android

Scope prefers the direct USB host connection. If that USB ID is absent, it also looks for a Camera2 external camera offering 640 × 480 YUV video. It does not open a built-in camera or request network access.

### Try it

1. Install a signed build on an Android 10 or newer phone with USB host support. If switching from a debug build to a release signed with a different key, uninstall the debug build first.
2. Unlock the phone, connect the probe and open Scope. Use a data-capable USB OTG adapter if the plug does not fit. Enable OTG in the phone settings if your model has a switch.
3. Accept the Android camera and USB prompts. If the five-second scan ends without finding a camera, tap **Scan again** after reconnecting.
4. Rotate and mirror the image as needed. **Freeze** holds the current frame. **Save photo** writes the displayed orientation to a PNG in `Pictures/Scope`. Tap **Resume** to return to live video.

### Connection report

- **No USB devices detected** means Android returned an empty USB list to Scope. A lit probe confirms power only. Try a wired mouse on the same adapter or connect the probe through a known working USB data adapter.
- **Probe not found** shows the vendor and product IDs Android did return. Check for the expected `349c:0411`.
- **USB host unavailable** means the device does not advertise USB host support and Scope found no compatible external camera through Camera2.

For a busy camera, close other camera apps and reconnect. If the error persists, record the exact message, phone model and Android version. The phone must support high-speed USB isochronous transfers. A lower frame rate cannot change the bandwidth reserved by this probe's single active alternate setting.

## USB camera profile

The Mac reported USB 2.0 at 480 Mb/s. The configuration descriptor requests up to 256 mA. The camera advertises UVC 1.0, YUY2 only, at 640×480, 320×240, 640×360, 480×360, 352×288 and 176×144. Each frame descriptor lists 30 and 5 fps. See [the configuration bytes](tests/usb-descriptors.hex).

The Android USB reader selects format 1, frame 1, interval 333333 in 100 ns units (approximately 30 fps). It claims interfaces 0 and 1, negotiates a 26-byte probe and commit, and selects alternate setting 1. Endpoint 0x81 has wMaxPacketSize 0x1400, allowing 3072 bytes per microframe. The native reader assembles complete 614400-byte frames and converts YUY2 to ARGB. It releases the device when the app stops.

## Android build and tests

Use JDK 17, Android SDK 36, NDK 27.1.12297006 and CMake 3.22.1. Set ANDROID_HOME or configure sdk.dir in local.properties.

```sh
./gradlew assembleDebug lintDebug
clang -std=c11 -O2 -Wall -Wextra -Werror tests/frames.c -o /tmp/scope-frames && /tmp/scope-frames
javac -d build/test-classes app/src/main/java/sk/viktor/scope/Yuv420.java tests/Yuv420Test.java
java -cp build/test-classes sk.viktor.scope.Yuv420Test
```

The debug APK is built at `app/build/outputs/apk/debug/app-debug.apk`. It includes arm64-v8a, armeabi-v7a and x86_64.

### Signed releases

Run `./release.sh` with `ANDROID_HOME` set and Android Build Tools 36.0.0 installed. It builds, signs and verifies `Scope.apk` in the project root. The script looks for a PKCS12 keystore named `release.p12` with alias `scope` and a single-line password file named `password` under `~/.android/usb-scope`. Set `SCOPE_SIGNING_DIR` to use a different private directory.

For a new independent build, generate your own key once. Keep both files private and backed up. Updates must use the original signing key.

```sh
(
  set -e
  umask 077
  keys="${SCOPE_SIGNING_DIR:-$HOME/.android/usb-scope}"
  mkdir "$keys"
  openssl rand -hex 32 > "$keys/password"
  keytool -genkeypair -storetype PKCS12 -keystore "$keys/release.p12" \
    -storepass:file "$keys/password" -alias scope -keyalg RSA -keysize 3072 \
    -validity 10000 -dname "CN=Scope"
)
```

## Verification

Scope Live received live 640 × 480 frames from the physical camera on macOS.

The physical camera enumerated in the Android 16 emulator but USB passthrough failed to set configuration 1 before the app could claim the interfaces. A simulated USB device with the same descriptors delivered YUY2 test bars over the emulator's USB stack. The emulator test covered negotiation, native transfers, preview, orientation, freeze, PNG capture, detach and restart. Live video from the physical probe on a phone still needs verification.
