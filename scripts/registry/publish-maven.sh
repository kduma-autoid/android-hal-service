#!/usr/bin/env bash
# Uploads every artifact version found in a local Maven repository to the Serverless Registry with
# `sreg maven publish` (one call per artifact + version: the registry accepts uploads only through sreg's
# init -> presigned PUT -> commit flow, never through a Maven HTTP PUT).
#
# The repository is produced by Gradle:  ./gradlew publishAllPublicationsToRegistryStagingRepository
# (default location: build/registry-staging). Checksum files (*.md5/.sha1/.sha256/.sha512) and
# maven-metadata.xml in that tree are skipped by sreg on purpose: the registry computes the checksums and
# generates the metadata itself.
#
# Usage: scripts/registry/publish-maven.sh [options]
#   --repo DIR          local Maven repository (default: <repo root>/build/registry-staging)
#   --auth MODE         oidc | token | auto (default auto: REGISTRY_TOKEN if set, else OIDC inside GitHub Actions)
#   --skip-existing     pass sreg's own --skip-existing (an already published version exits 0 instead of 2). Only exit
#                       code 0 counts as success: any other code (including 2 = usage error) fails. Content is NOT
#                       compared here; scripts/registry/verify_registry.py does that afterwards.
#   --group GROUP       only publish this exact groupId (repeatable; no prefix matching, so
#                       dev.duma.android.hal does not select dev.duma.android.hal.vendor). Default: all groups.
#   --dry-run           only list what would be published; sreg is not called at all
#   --sreg-dry-run      call `sreg ... --dry-run`: the registry validates the declaration (needs credentials), nothing is stored
#   --sreg PATH         sreg binary (default: sreg from PATH)
# Environment: REGISTRY_URL (default https://registry.caston.pl), REGISTRY_TOKEN, REGISTRY_OIDC_PROJECT.
# Exit code: 0 all published or skipped, 1 at least one failure (every artifact is still attempted).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
repo="${root}/build/registry-staging"
auth="auto"
skip_existing=0
groups=()
dry_run=0
sreg_dry_run=0
sreg_bin="sreg"
export REGISTRY_URL="${REGISTRY_URL:-https://registry.caston.pl}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --repo) repo="${2:?--repo needs a directory}"; shift 2 ;;
    --auth) auth="${2:?--auth needs a mode}"; shift 2 ;;
    --skip-existing) skip_existing=1; shift ;;
    --group) groups+=("${2:?--group needs a groupId}"); shift 2 ;;
    --dry-run) dry_run=1; shift ;;
    --sreg-dry-run) sreg_dry_run=1; shift ;;
    --sreg) sreg_bin="${2:?--sreg needs a path}"; shift 2 ;;
    -h|--help) sed -n '2,27p' "$0"; exit 0 ;;
    *) echo "publish-maven: unknown argument: $1" >&2; exit 64 ;;
  esac
done

if [[ ! -d "${repo}" ]]; then
  echo "publish-maven: ${repo} does not exist; run publishAllPublicationsToRegistryStagingRepository first" >&2
  exit 1
fi

if [[ "${auth}" == "auto" ]]; then
  if [[ -n "${REGISTRY_TOKEN:-}" ]]; then auth="token"; else auth="oidc"; fi
fi
case "${auth}" in
  oidc|token) ;;
  *) echo "publish-maven: --auth must be oidc, token or auto" >&2; exit 64 ;;
esac

auth_args=()
if [[ "${auth}" == "oidc" ]]; then
  auth_args+=(--oidc)
  if [[ -n "${REGISTRY_OIDC_PROJECT:-}" ]]; then auth_args+=(--oidc-project "${REGISTRY_OIDC_PROJECT}"); fi
fi

# Discover <group>:<artifact>:<version> from <group path>/<artifact>/<version>/<artifact>-<version>.pom.
mapfile -t poms < <(cd "${repo}" && find . -type f -name '*.pom' | sed 's|^\./||' | LC_ALL=C sort)
if [[ ${#poms[@]} -eq 0 ]]; then
  echo "publish-maven: no .pom files under ${repo}" >&2
  exit 1
fi

failures=0
published=0
listed=0
for pom in "${poms[@]}"; do
  version_dir="$(dirname "${pom}")"
  version="$(basename "${version_dir}")"
  artifact_dir="$(dirname "${version_dir}")"
  artifact="$(basename "${artifact_dir}")"
  group_path="$(dirname "${artifact_dir}")"
  group="${group_path//\//.}"
  if [[ "$(basename "${pom}")" != "${artifact}-${version}.pom" || "${group_path}" == "." ]]; then
    echo "publish-maven: unexpected POM layout: ${pom}" >&2
    failures=$((failures + 1))
    continue
  fi
  if [[ ${#groups[@]} -gt 0 ]]; then
    selected=0
    for g in "${groups[@]}"; do
      if [[ "${g}" == "${group}" ]]; then selected=1; fi
    done
    if [[ ${selected} -eq 0 ]]; then continue; fi
  fi
  listed=$((listed + 1))
  coords="${group}:${artifact}"
  cmd=("${sreg_bin}" maven publish --from-dir "${repo}" --coords "${coords}" --version "${version}" "${auth_args[@]}")
  if [[ ${skip_existing} -eq 1 ]]; then cmd+=(--skip-existing); fi
  if [[ ${sreg_dry_run} -eq 1 ]]; then cmd+=(--dry-run); fi

  if [[ ${dry_run} -eq 1 ]]; then
    echo "DRY-RUN ${coords}:${version} -> ${REGISTRY_URL}"
    (cd "${repo}" && find "${version_dir}" -maxdepth 1 -type f ! -name '*.md5' ! -name '*.sha1' ! -name '*.sha256' ! -name '*.sha512' | LC_ALL=C sort | sed 's/^/    /')
    continue
  fi

  echo "::group::publish ${coords}:${version}"
  set +e
  "${cmd[@]}"
  rc=$?
  set -e
  echo "::endgroup::"
  if [[ ${rc} -eq 0 ]]; then
    published=$((published + 1))
  else
    echo "::error::publish-maven: ${coords}:${version} failed (sreg exit code ${rc})"
    failures=$((failures + 1))
  fi
done

if [[ ${listed} -eq 0 && ${failures} -eq 0 ]]; then
  echo "publish-maven: no artifact matched the group filter (${groups[*]:-none})" >&2
  exit 1
fi
if [[ ${dry_run} -eq 1 ]]; then
  echo "publish-maven: dry run, ${listed} artifact version(s) listed"
  exit "$((failures > 0 ? 1 : 0))"
fi
echo "publish-maven: ${published} succeeded (published or already present with --skip-existing), ${failures} failed"
if [[ ${failures} -gt 0 ]]; then exit 1; fi
