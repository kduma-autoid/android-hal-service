#!/usr/bin/env bash
# Keep the first signed bytes on retries, even when a rebuild is not byte-identical.
# The caller publishes the resulting directory to the generic registry as well.
set -euo pipefail
dir=${1:?APK directory required}
tag=${GITHUB_REF_NAME:?release tag required}
tools="$ANDROID_HOME/build-tools/37.0.0"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

signer() {
  "$tools/apksigner" verify --print-certs "$1" | awk '/certificate SHA-256 digest:/ {print $NF}' | sort -u
}

# Pin the signer from a fresh local build before restoring any GitHub assets.
shopt -s nullglob
apks=("$dir"/*.apk)
shopt -u nullglob
(( ${#apks[@]} )) || { echo "No APKs in $dir" >&2; exit 1; }
expected=$(signer "${apks[0]}")
[[ -n "$expected" ]] || { echo "Missing signing certificate" >&2; exit 1; }
if ! existing=$(gh release view "$tag" --json assets --jq '.assets[].name'); then
  gh release create "$tag" --title "$tag" --generate-notes
  existing=""
fi
if grep -q '\.apk$' <<< "$existing"; then
  gh release download "$tag" --pattern '*.apk' --dir "$tmp"
  for previous in "$tmp"/*.apk; do
    name=${previous##*/}
    if [[ ! -f "$dir/$name" ]]; then
      echo "Unexpected APK in $tag: $name" >&2
      exit 1
    fi
  done
fi

missing=()
for apk in "${apks[@]}"; do
  name=${apk##*/}
  if [[ -f "$tmp/$name" ]]; then
    mv "$tmp/$name" "$apk"
  else
    missing+=("$apk")
  fi
  actual=$(signer "$apk")
  if [[ "$actual" != "$expected" ]]; then
    echo "Unexpected signer for $name" >&2
    exit 1
  fi
done
if (( ${#missing[@]} )); then
  gh release upload "$tag" "${missing[@]}"
fi
