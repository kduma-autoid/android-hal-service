#!/usr/bin/env bash
# Keep signing credentials out of the build jobs for the example apps.
set -euo pipefail
label=${1:?expected version label}
output=${2:?expected output directory}
tools="$ANDROID_HOME/build-tools/37.0.0"
version=$(sed -n 's/^projectVersion=//p' gradle.properties)
code=$(sed -n 's/^projectVersionCode=//p' gradle.properties)
mkdir -p "$output"

# The unsigned .NET APK may not yet be aligned for devices with 16 KiB pages.
"$tools/zipalign" -f -P 16 4 build/mobile-examples/maui.apk build/mobile-examples/maui-aligned.apk
mv build/mobile-examples/maui-aligned.apk build/mobile-examples/maui.apk
for app in expo capacitor maui; do
  apk="$output/example-$app-$label.apk"
  "$tools/apksigner" sign --ks keys.jks --ks-key-alias release \
    --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_KEY_PASSWORD \
    --v4-signing-enabled false --out "$apk" "build/mobile-examples/$app.apk"
  "$tools/apksigner" verify --verbose "$apk"
  badging=$("$tools/aapt" dump badging "$apk")
  grep -F "package: name='dev.duma.android.hal.example.$app' versionCode='$code' versionName='$version'" <<<"$badging"
  if grep -q 'application-debuggable' <<<"$badging"; then
    echo "Debuggable example: $apk" >&2
    exit 1
  fi
  if [[ "$app" == maui ]]; then
    manifest=$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)
    grep -F 'dev.duma.android.hal.client.bridge.HalBridgeInitProvider' <<<"$manifest"
    grep -F 'dev.duma.android.hal.client.provider.HalPluginSlot0' <<<"$manifest"
    grep -F '"demo.alpha"' <<<"$manifest"
  fi
  # Require the standalone application payload in addition to the manifest.
  python3 - "$apk" "$app" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    if sys.argv[2] == "expo":
        if not apk.getinfo("assets/index.android.bundle").file_size:
            sys.exit("Empty Expo bundle")
    elif sys.argv[2] == "maui":
        if not any(p.filename.endswith("/libmonodroid.so") and p.file_size for p in apk.infolist()):
            sys.exit("Missing .NET for Android runtime")
        required = {b"dev/duma/android/hal/dotnet/DotnetHalClient;",
                    b"dev/duma/android/hal/generated/HalGeneratedPlugins;",
                    b"dev/duma/android/hal/plugins/generic/demo/DemoAlphaPlugin;"}
        for path in apk.namelist():
            if path.startswith("classes") and path.endswith(".dex"):
                dex = apk.read(path)
                required = {name for name in required if name not in dex}
        if required:
            sys.exit(f"Missing MAUI HAL classes: {sorted(required)}")
    else:
        if not apk.getinfo("assets/public/index.html").file_size or not any(
            p.filename.startswith("assets/public/assets/") and p.filename.endswith(".js") and p.file_size
            for p in apk.infolist()
        ):
            sys.exit("Missing Capacitor web assets")
        if b"dev.duma.android.hal.capacitor.HalClientPlugin" not in apk.read("assets/capacitor.plugins.json"):
            sys.exit("Missing Capacitor HAL plugin")
PY
done
