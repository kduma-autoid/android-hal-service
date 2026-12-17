#!/usr/bin/env bash
# Use exactly this checkout, including on a tag before the SDK reaches the registry.
set -euo pipefail
modules=(
  :service:hal-contract :shared:hal-descriptors :shared:hal-routing-core :plugins:generic:plugin-generic-demo-lib
  :clients:android:hal-client{,-core,-contract,-routing,-aidl,-embedded,-provider,-bridge}
)
./gradlew --no-daemon --max-workers=3 "$@" "${modules[@]/%/:publishAllPublicationsToRegistryStagingRepository}"
