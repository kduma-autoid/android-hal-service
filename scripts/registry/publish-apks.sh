#!/usr/bin/env bash
# One immutable generic package per release, with the same filenames as GitHub.
# --dry-run is local only (sreg's own --dry-run would still contact the registry).
set -euo pipefail
dry_run=false
if [[ ${1:-} == --dry-run ]]; then dry_run=true; shift; fi
if [[ $# != 2 ]]; then echo 'Usage: publish-apks.sh [--dry-run] VERSION APK_DIR' >&2; exit 64; fi
version=$1
shopt -s nullglob
apks=("$2"/*.apk)
if (( ${#apks[@]} < 1 || ${#apks[@]} > 64 )); then
  echo "Expected 1 to 64 APKs, found ${#apks[@]}" >&2
  exit 1
fi
for apk in "${apks[@]}"; do
  if [[ ! -s $apk || ( $apk != *-"$version".apk && $apk != *-"$version"-development.apk ) ]]; then
    echo "Empty APK or wrong version: $apk" >&2
    exit 1
  fi
done
echo "generic android-hal-service@$version: ${#apks[@]} APKs"
if $dry_run; then
  printf '    %s\n' "${apks[@]}"
  exit 0
fi

if [[ ${GITHUB_REF:-} != "refs/tags/v$version" ]]; then
  echo 'Publishing APKs requires the matching release tag' >&2
  exit 1
fi
auth=(--oidc)
if [[ -n ${REGISTRY_OIDC_PROJECT:-} ]]; then auth+=(--oidc-project "$REGISTRY_OIDC_PROJECT"); fi
sreg generic publish android-hal-service "$version" "${apks[@]}" --no-append --skip-existing "${auth[@]}"
# A skipped conflict is only successful if names, sizes and SHA-256 all match.
python3 -I "$(dirname "$0")/verify_registry.py" generic --auth oidc --version "$version" --apk-dir "$2"
