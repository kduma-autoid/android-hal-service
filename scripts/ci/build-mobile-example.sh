#!/usr/bin/env bash
# Run from the checkout root after building the TS packages and staging the HAL SDK.
set -euo pipefail
root=$PWD
app=${1:?expected expo or capacitor}
shift
case "$app" in
  expo|capacitor) ;;
  *) echo "Unknown example: $app" >&2; exit 1 ;;
esac

HAL_VERSION=$(sed -n 's/^projectVersion=//p' gradle.properties)
HAL_VERSION_CODE=$(sed -n 's/^projectVersionCode=//p' gradle.properties)
export HAL_VERSION HAL_VERSION_CODE
repo="$root/build/registry-staging"
test -s "$repo/dev/duma/android/hal/hal-client-bridge/$HAL_VERSION/hal-client-bridge-$HAL_VERSION.aar"

cd "clients/ts/examples/$app"
pnpm install --frozen-lockfile
if [[ $app == expo ]]; then
  export NODE_ENV=production
  pnpm run prebuild:android
else
  pnpm run build
  pnpm run sync
fi

cd android
./gradlew --no-daemon --max-workers=3 -Dmaven.repo.local="$repo" \
  -I "$root/scripts/ci/mobile-release.gradle" "$@" :app:assembleRelease
mkdir -p "$root/build/mobile-examples"
cp app/build/outputs/apk/release/app-release-unsigned.apk "$root/build/mobile-examples/$app.apk"
