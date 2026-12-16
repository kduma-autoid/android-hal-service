#!/usr/bin/env bash
# Packs every public package of the pnpm workspace and uploads the tarballs to the Serverless Registry with
# `sreg npm publish --archive`.
#
# `pnpm pack` is used (not `npm pack`) because it rewrites `workspace:*` dependencies to the concrete
# version; the script refuses to upload a tarball that still contains a `workspace:` or `link:` specifier.
# Private packages ("private": true) are skipped. Build first (`pnpm build`): the tarballs contain `dist/`.
#
# Usage: scripts/registry/publish-npm.sh [options]
#   --workspace DIR     pnpm workspace root (default: <repo root>/clients/ts); packages are DIR/packages/*
#   --out DIR           where tarballs are written (default: <workspace>/.registry-pack)
#   --tag TAG           npm dist-tag (default: sreg's: latest, or next for prereleases)
#   --auth MODE         oidc | token | auto (default auto: REGISTRY_TOKEN if set, else OIDC)
#   --skip-existing     pass sreg's own --skip-existing (already published exits 0 instead of 2). Only exit code 0
#                       counts as success: any other code (including 2 = usage error) fails
#   --dry-run           pack and list what would be published; sreg is not called
#   --sreg-dry-run      call `sreg ... --dry-run` (registry validates the declaration, nothing is stored)
#   --sreg PATH         sreg binary (default: sreg from PATH)
# Environment: REGISTRY_URL (default https://registry.caston.pl), REGISTRY_TOKEN, REGISTRY_OIDC_PROJECT.
# Exit code: 0 all published or skipped, 1 at least one failure (every package is still attempted).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
workspace="${root}/clients/ts"
out=""
tag=""
auth="auto"
skip_existing=0
dry_run=0
sreg_dry_run=0
sreg_bin="sreg"
export REGISTRY_URL="${REGISTRY_URL:-https://registry.caston.pl}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --workspace) workspace="${2:?--workspace needs a directory}"; shift 2 ;;
    --out) out="${2:?--out needs a directory}"; shift 2 ;;
    --tag) tag="${2:?--tag needs a value}"; shift 2 ;;
    --auth) auth="${2:?--auth needs a mode}"; shift 2 ;;
    --skip-existing) skip_existing=1; shift ;;
    --dry-run) dry_run=1; shift ;;
    --sreg-dry-run) sreg_dry_run=1; shift ;;
    --sreg) sreg_bin="${2:?--sreg needs a path}"; shift 2 ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "publish-npm: unknown argument: $1" >&2; exit 64 ;;
  esac
done
out="${out:-${workspace}/.registry-pack}"

if [[ "${auth}" == "auto" ]]; then
  if [[ -n "${REGISTRY_TOKEN:-}" ]]; then auth="token"; else auth="oidc"; fi
fi
case "${auth}" in
  oidc|token) ;;
  *) echo "publish-npm: --auth must be oidc, token or auto" >&2; exit 64 ;;
esac
auth_args=()
if [[ "${auth}" == "oidc" ]]; then
  auth_args+=(--oidc)
  if [[ -n "${REGISTRY_OIDC_PROJECT:-}" ]]; then auth_args+=(--oidc-project "${REGISTRY_OIDC_PROJECT}"); fi
fi
tag_args=()
if [[ -n "${tag}" ]]; then tag_args+=(--tag "${tag}"); fi

rm -rf "${out}"
mkdir -p "${out}"

failures=0
published=0
count=0
for dir in "${workspace}"/packages/*/; do
  dir="${dir%/}"
  [[ -f "${dir}/package.json" ]] || continue
  # node prints "<private>\t<name>"; exits non-zero on a malformed manifest.
  info="$(node -e 'const p=require(process.argv[1]);console.log((p.private===true?"private":"public")+"\t"+p.name+"\t"+(p.files||[]).includes("dist"))' "${dir}/package.json")"
  IFS=$'\t' read -r visibility name has_dist <<<"${info}"
  if [[ "${visibility}" == "private" ]]; then
    echo "publish-npm: skipping private package ${name}"
    continue
  fi
  if [[ "${has_dist}" == "true" && ! -d "${dir}/dist" ]]; then
    echo "::error::publish-npm: ${name} has no dist/; run 'pnpm build' first"
    failures=$((failures + 1))
    continue
  fi
  count=$((count + 1))
  pack_dir="${out}/$(basename "${dir}")"
  mkdir -p "${pack_dir}"
  (cd "${dir}" && pnpm pack --pack-destination "${pack_dir}" >/dev/null)
  archive="$(find "${pack_dir}" -maxdepth 1 -name '*.tgz' | head -n 1)"
  if [[ -z "${archive}" ]]; then
    echo "::error::publish-npm: pnpm pack produced no tarball for ${name}"
    failures=$((failures + 1))
    continue
  fi
  if tar -xzOf "${archive}" package/package.json | grep -Eq '"(workspace|link|file):'; then
    echo "::error::publish-npm: ${archive} still contains a workspace:/link:/file: dependency specifier"
    failures=$((failures + 1))
    continue
  fi
  version="$(tar -xzOf "${archive}" package/package.json | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).version))')"

  if [[ ${dry_run} -eq 1 ]]; then
    echo "DRY-RUN ${name}@${version} (${archive}) -> ${REGISTRY_URL} tag=${tag:-<default>}"
    continue
  fi
  cmd=("${sreg_bin}" npm publish --archive "${archive}" "${tag_args[@]}" "${auth_args[@]}")
  if [[ ${skip_existing} -eq 1 ]]; then cmd+=(--skip-existing); fi
  if [[ ${sreg_dry_run} -eq 1 ]]; then cmd+=(--dry-run); fi
  echo "::group::publish ${name}@${version}"
  set +e
  "${cmd[@]}"
  rc=$?
  set -e
  echo "::endgroup::"
  if [[ ${rc} -eq 0 ]]; then
    published=$((published + 1))
  else
    echo "::error::publish-npm: ${name}@${version} failed (sreg exit code ${rc})"
    failures=$((failures + 1))
  fi
done

if [[ ${count} -eq 0 ]]; then
  echo "publish-npm: no public packages found under ${workspace}/packages" >&2
  exit 1
fi
if [[ ${dry_run} -eq 1 ]]; then
  echo "publish-npm: dry run, ${count} package(s) packed (failures: ${failures})"
else
  echo "publish-npm: ${published} succeeded (published or already present with --skip-existing), ${failures} failed"
fi
if [[ ${failures} -gt 0 ]]; then exit 1; fi
