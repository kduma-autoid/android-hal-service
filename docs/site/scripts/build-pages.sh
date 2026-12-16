#!/usr/bin/env bash
set -euo pipefail

# Builds a Pages payload. This script only reads git refs and writes local files.
repo=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
site="$repo/docs/site"
output=$(realpath -m "${1:?Podaj katalog wyjściowy}")
minimum_version=v0.0.18

temp=$(mktemp -d)
source="$temp/source"
cleanup() {
  if [[ -d "$source" ]]; then
    git -C "$repo" worktree remove --force "$source"
  fi
  rm -rf "$temp"
}
trap cleanup EXIT

mkdir -p "$output/versions"
mapfile -t tags < <(git -C "$repo" tag --merged HEAD --sort=-version:refname |
  awk -v minimum="$minimum_version" '/^v[0-9]+\.[0-9]+\.[0-9]+$/ { print } $0 == minimum { exit }')
if [[ ${#tags[@]} -eq 0 || "${tags[-1]}" != "$minimum_version" ]]; then
  echo "Nie znaleziono tagu $minimum_version w historii bieżącej gałęzi." >&2
  exit 1
fi

generate_reference() {
  local docs_site=$1 base=$2 tag=$3
  local revision
  revision=$(git -C "$source" rev-parse HEAD)
  pnpm --dir "$source/clients/ts" install --frozen-lockfile
  HAL_SOURCE="$source" DOCS_VERSION="${tag#v}" DOCS_BASE="$base" npm --prefix "$docs_site" run api:ts
  HAL_SOURCE="$source" DOCS_VERSION="${tag#v}" DOCS_BASE="$base" HAL_REVISION="$revision" \
    "$repo/gradlew" -p "$docs_site/dokka" dokkaGenerate
}

build_site() {
  local docs_site=$1 base=$2 tag=$3 destination=$4 references=$5
  DOCS_BASE="$base" DOCS_VERSION="${tag#v}" npm --prefix "$docs_site" run build
  mkdir -p "$destination"
  rsync -a --delete "$docs_site/.vitepress/dist/" "$destination/"
  mkdir -p "$destination/reference"
  cp -a "$references/typescript" "$references/android" "$destination/reference/"
  for page in index.html sprzet/drukarki.html reference/typescript/index.html reference/android/index.html hal-mark.svg; do
    test -s "$destination/$page"
  done
}

# Current guides come from this checkout. References come from the latest stable tag.
latest="${tags[0]}"
git -C "$repo" worktree add --quiet --detach "$source" "$latest"
generate_reference "$site" /docs/ "$latest"
build_site "$site" /docs/ "$latest" "$output/site" "$site/.generated"
git -C "$repo" worktree remove --force "$source"

# Published snapshots are immutable. The initial tag predates the site, so its
# reference comes from the tag and its guides from the checkout that adds docs.
for tag in "${tags[@]}"; do
  if [[ -n "${PAGES_REF:-}" ]] && git -C "$repo" cat-file -e "$PAGES_REF:docs/versions/$tag/index.html" 2>/dev/null; then
    continue
  fi
  git -C "$repo" worktree add --quiet --detach "$source" "$tag"
  snapshot_site="$source/docs/site"
  if [[ -f "$snapshot_site/package-lock.json" ]]; then
    npm --prefix "$snapshot_site" ci --no-audit --no-fund
  elif [[ "$tag" == "$minimum_version" ]]; then
    snapshot_site="$site"
  else
    echo "Tag $tag powstał przed dodaniem strony. Pomijam archiwum przewodników."
    git -C "$repo" worktree remove --force "$source"
    continue
  fi
  base="/docs/versions/$tag/"
  generate_reference "$snapshot_site" "$base" "$tag"
  build_site "$snapshot_site" "$base" "$tag" "$output/versions/$tag" "$snapshot_site/.generated"
  git -C "$repo" worktree remove --force "$source"
done
