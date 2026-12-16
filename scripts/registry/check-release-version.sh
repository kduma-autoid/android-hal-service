#!/usr/bin/env bash
# Fails unless the release tag matches the project version: `${GITHUB_REF_NAME#v}` (or --tag) must equal
# `projectVersion` in gradle.properties AND the version of every public (non-private) npm package under
# clients/ts/packages. An un-bumped tag must fail loudly instead of "skipping existing" versions to green.
#
# Usage: scripts/registry/check-release-version.sh [--tag vX.Y.Z] [--root DIR]
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tag="${GITHUB_REF_NAME:-}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) tag="${2:?--tag needs a value}"; shift 2 ;;
    --root) root="${2:?--root needs a directory}"; shift 2 ;;
    -h|--help) sed -n '2,7p' "$0"; exit 0 ;;
    *) echo "check-release-version: unknown argument: $1" >&2; exit 64 ;;
  esac
done
if [[ -z "${tag}" ]]; then
  echo "check-release-version: no tag (set GITHUB_REF_NAME or pass --tag)" >&2
  exit 64
fi
expected="${tag#v}"

project_version="$(sed -n 's/^projectVersion=\(.*\)$/\1/p' "${root}/gradle.properties" | head -n 1 | tr -d '[:space:]')"
bad=0
if [[ "${project_version}" != "${expected}" ]]; then
  echo "::error::tag ${tag} does not match projectVersion=${project_version} in gradle.properties"
  bad=1
fi
for manifest in "${root}"/clients/ts/packages/*/package.json; do
  [[ -f "${manifest}" ]] || continue
  info="$(node -e 'const p=require(process.argv[1]);console.log((p.private===true?"private":"public")+"\t"+p.name+"\t"+p.version)' "${manifest}")"
  IFS=$'\t' read -r visibility name version <<<"${info}"
  if [[ "${visibility}" == "public" && "${version}" != "${expected}" ]]; then
    echo "::error::tag ${tag} does not match ${name} version ${version}"
    bad=1
  fi
done
if [[ ${bad} -ne 0 ]]; then exit 1; fi
echo "check-release-version: tag ${tag} matches projectVersion and all public npm packages"
