#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
log=$(mktemp)
trap 'rm -f "$log"' EXIT
if ./gradlew "$@" -PnegativeHalFixture :shared:hal-descriptor-fixture:kspKotlin >"$log" 2>&1; then
  echo "KSP accepted invalid HAL declarations" >&2
  exit 1
fi
for diagnostic in \
  'Duplicate operation invalid.stop' \
  'Duplicate field' \
  'invalid.signature.run accepts a JsonObject' \
  'No provider binding for light.on'; do
  grep -F "$diagnostic" "$log" || { cat "$log"; exit 1; }
done
