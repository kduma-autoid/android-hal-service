#!/usr/bin/env bash
# Keep the signing passwords out of pnpm, Expo, Capacitor and their Gradle projects.
set -euo pipefail
label=${1:?expected version label}
output=${2:?expected output directory}
tools="$ANDROID_HOME/build-tools/37.0.0"
version=$(sed -n 's/^projectVersion=//p' gradle.properties)
code=$(sed -n 's/^projectVersionCode=//p' gradle.properties)
mkdir -p "$output"

for app in expo capacitor; do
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
  # Both apps must start without Metro or Vite.
  python3 - "$apk" "$app" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    if sys.argv[2] == "expo":
        if not apk.getinfo("assets/index.android.bundle").file_size:
            sys.exit("Empty Expo bundle")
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
