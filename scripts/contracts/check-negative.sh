#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
log=$(mktemp)
trap 'rm -f "$log"' EXIT
if ./gradlew "$@" -PnegativeHalFixture :shared:hal-descriptor-fixture:kspKotlin >"$log" 2>&1; then
  echo "KSP accepted a duplicate operation" >&2
  exit 1
fi
grep -F 'Duplicate operation invalid.stop' "$log" || { cat "$log"; exit 1; }
