#!/usr/bin/env bash
# Installs the `sreg` CLI (Serverless Registry client) at a pinned version, verifying the archive's SHA-256
# against a digest pinned in THIS file (not just the one published next to the release, which would be
# fetched over the same channel as the archive).
#
# Usage: scripts/registry/install-sreg.sh [--dest DIR]      (default: $HOME/.local/bin)
# In GitHub Actions the destination is also appended to $GITHUB_PATH.
#
# Bumping the version: change SREG_VERSION and refresh the digests from
#   https://github.com/kduma-OSS/serverless-registry-cli/releases/download/<version>/sreg-cli-<target>.tar.xz.sha256
set -euo pipefail

SREG_VERSION="v0.5.0"

declare -A SREG_SHA256=(
  [x86_64-unknown-linux-musl]="ed2d3cbf2c7fabfb2264a20256f779122d53669610285258117206fb4e4a726a"
  [x86_64-unknown-linux-gnu]="6fa0fe6a9d9da7c2c31e119dc70afd3fabb1cddd703e76bc643868917581ab58"
  [aarch64-unknown-linux-gnu]="b403d9d73a12212a9e6f76db4903aad2471e10756062899556a8ea0d3c1c625c"
  [aarch64-apple-darwin]="5953c8217397698ff4fb4e1f5fa8408fbcdf51a119d79af432c7f729a8a671bc"
  [x86_64-apple-darwin]="9e380688a1dc452a90636bf869a45d28882c38b98c3ea4c2b3a82fffc4ce42b9"
)

dest="${HOME}/.local/bin"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --dest) dest="${2:?--dest needs a directory}"; shift 2 ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    *) echo "install-sreg: unknown argument: $1" >&2; exit 64 ;;
  esac
done

os="$(uname -s)"
arch="$(uname -m)"
case "${os}-${arch}" in
  Linux-x86_64) target="x86_64-unknown-linux-musl" ;;
  Linux-aarch64) target="aarch64-unknown-linux-gnu" ;;
  Darwin-arm64) target="aarch64-apple-darwin" ;;
  Darwin-x86_64) target="x86_64-apple-darwin" ;;
  *) echo "install-sreg: unsupported platform ${os}-${arch}" >&2; exit 1 ;;
esac
expected="${SREG_SHA256[${target}]}"

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

tmp="$(mktemp -d)"
trap 'rm -rf "${tmp}"' EXIT
archive="sreg-cli-${target}.tar.xz"
curl --proto '=https' --tlsv1.2 -fsSL -o "${tmp}/${archive}" \
  "https://github.com/kduma-OSS/serverless-registry-cli/releases/download/${SREG_VERSION}/${archive}"

actual="$(sha256_of "${tmp}/${archive}")"
if [[ "${actual}" != "${expected}" ]]; then
  echo "install-sreg: checksum mismatch for ${archive}: expected ${expected}, got ${actual}" >&2
  exit 1
fi

tar -xJf "${tmp}/${archive}" -C "${tmp}"
mkdir -p "${dest}"
install -m 0755 "${tmp}/sreg-cli-${target}/sreg" "${dest}/sreg"
echo "install-sreg: installed sreg ${SREG_VERSION} (${target}) into ${dest}"

if [[ -n "${GITHUB_PATH:-}" ]]; then
  echo "${dest}" >> "${GITHUB_PATH}"
fi
"${dest}/sreg" --version
