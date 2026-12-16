#!/usr/bin/env bash
# Throwaway npm installs: a clean Expo-style app and a clean Capacitor-style app, each with ONLY an .npmrc that
# maps the @kduma-autoid scope to the npm registry, install the SDK package with npm (not pnpm, as a fresh app
# would) and the installed package is checked (config plugin loads, native Android sources are shipped, bin runs,
# ESM entry resolves, every @kduma-autoid/* dependency resolved at the same version). Plan 18.5.
#
# Usage: scripts/registry/verify-npm-install.sh [--version V] [--registry URL] [--tarballs DIR] [--skip-peers]
#   --registry URL  npm registry for the @kduma-autoid scope (default: $NPM_REGISTRY_URL or
#                   https://hal-registry.duma.dev/npm/ - public, no credentials; for a private registry put the
#                   auth token in your user .npmrc / NPM_CONFIG_USERCONFIG)
#   --version V     version of the HAL packages to install (default: from the tarballs with --tarballs, else
#                   projectVersion from gradle.properties)
#   --tarballs DIR  local mode for testing: install every @kduma-autoid/*.tgz in DIR instead of the registry
#                   (all scoped packages are pinned to the local files via dependencies + overrides, so npm never
#                   contacts a registry for them; third-party packages still come from public npm)
#   --skip-peers    do not install the heavy react-native peer (and use --legacy-peer-deps so npm does not
#                   demand it); expo (needed by the config plugin) and @capacitor/core are still installed.
#                   By default all peers are installed at the newest version their declared range allows.
# Requires node >= 22 and npm.
set -euo pipefail

registry="${NPM_REGISTRY_URL:-https://hal-registry.duma.dev/npm/}"
version=""
tarballs=""
skip_peers=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --registry) registry="${2:?--registry needs a URL}"; shift 2 ;;
    --version) version="${2:?--version needs a value}"; shift 2 ;;
    --tarballs) tarballs="${2:?--tarballs needs a directory}"; shift 2 ;;
    --skip-peers) skip_peers=1; shift ;;
    -h|--help) sed -n "2,20p" "$0"; exit 0 ;;
    *) echo "verify-npm-install: unknown argument: $1" >&2; exit 64 ;;
  esac
done

for tool in node npm tar; do
  command -v "${tool}" >/dev/null || { echo "verify-npm-install: ${tool} is required" >&2; exit 1; }
done

scope_pkgs=()   # tarball mode: absolute paths of all scoped tarballs
if [[ -n "${tarballs}" ]]; then
  tarballs="$(cd "${tarballs}" && pwd)"
  shopt -s nullglob
  scope_pkgs=("${tarballs}"/kduma-autoid-*.tgz)
  shopt -u nullglob
  if [[ ${#scope_pkgs[@]} -eq 0 ]]; then
    echo "verify-npm-install: no kduma-autoid-*.tgz in ${tarballs}" >&2
    exit 1
  fi
  if [[ -z "${version}" ]]; then
    version="$(tar -xzOf "${tarballs}/kduma-autoid-hal-client-expo-"*.tgz package/package.json |
      node -e 'process.stdout.write(JSON.parse(require("fs").readFileSync(0, "utf8")).version)')"
  fi
fi
if [[ -z "${version}" ]]; then
  # npm packages are released with the Maven projectVersion (check-release-version.sh)
  root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
  version="$(sed -n 's/^projectVersion=//p' "${root}/gradle.properties" | tr -d '[:space:]')"
  [[ -n "${version}" ]] || { echo "verify-npm-install: cannot determine the version, use --version" >&2; exit 64; }
fi

tmp="$(mktemp -d)"
trap 'rm -rf "${tmp}"' EXIT

fail() { echo "verify-npm-install: $*" >&2; exit 1; }

# Writes package.json + .npmrc for a consumer. $1 = dir, $2 = package under test.
init_consumer() {
  local dir="$1" pkg="$2"
  mkdir -p "${dir}"
  printf '@kduma-autoid:registry=%s\n' "${registry}" > "${dir}/.npmrc"
  if [[ -n "${tarballs}" ]]; then
    TARBALLS="${scope_pkgs[*]}" PKG="${pkg}" node -e '
      const deps = {}, ov = {};
      for (const f of process.env.TARBALLS.split(" ")) {
        const m = /kduma-autoid-(.+)-\d[^/]*\.tgz$/.exec(f);
        // an Expo app does not carry the Capacitor package and vice versa
        if (/^hal-client-(expo|capacitor)$/.test(m[1]) && "@kduma-autoid/" + m[1] !== process.env.PKG) continue;
        deps["@kduma-autoid/" + m[1]] = "file:" + f;
        ov["@kduma-autoid/" + m[1]] = "file:" + f;
      }
      const out = { name: "clean-consumer", version: "1.0.0", private: true, dependencies: deps, overrides: ov };
      process.stdout.write(JSON.stringify(out, null, 2));' > "${dir}/package.json"
  else
    echo '{"name":"clean-consumer","version":"1.0.0","private":true}' > "${dir}/package.json"
  fi
}

# Reads a peer range of the package under test (from the tarball or, via npm view, the registry).
peer_range() {
  local pkg="$1" peer="$2" json
  if [[ -n "${tarballs}" ]]; then
    json="$(tar -xzOf "${tarballs}/kduma-autoid-${pkg#@kduma-autoid/}-${version}.tgz" package/package.json)"
  else
    json="$(cd "${tmp}" && npm view "${pkg}@${version}" --json --registry "${registry}" --@kduma-autoid:registry="${registry}")"
  fi
  PEER="${peer}" node -e '
    const j = JSON.parse(require("fs").readFileSync(0, "utf8"));
    const r = (j.peerDependencies || {})[process.env.PEER];
    if (!r) { console.error("no peer dependency " + process.env.PEER); process.exit(1); }
    process.stdout.write(r);' <<<"${json}"
}

# npm install of the package under test (+ peers). Args: dir, package, peer names...
install_consumer() {
  local dir="$1" pkg="$2"; shift 2
  local specs=("${pkg}@${version}") peer range
  local flags=(--no-audit --no-fund --loglevel=error)
  if [[ -n "${tarballs}" ]]; then specs=(); fi # already pinned in package.json
  if [[ ${skip_peers} -eq 1 ]]; then flags+=(--legacy-peer-deps); fi
  for peer in "$@"; do
    if [[ ${skip_peers} -eq 1 && "${peer}" == react-native ]]; then continue; fi
    range="$(peer_range "${pkg}" "${peer}")"
    # "*" / ">=x" ranges: install the newest version npm picks for the range.
    specs+=("${peer}@${range}")
  done
  echo "npm install ${specs[*]:-(pinned tarballs)} in $(basename "${dir}")"
  (cd "${dir}" && npm install "${flags[@]}" "${specs[@]}")
}

# Every installed @kduma-autoid/* package (at any depth) must be at the requested version.
check_scope_versions() {
  local dir="$1"
  (cd "${dir}" && npm ls --all --json --depth=99 --omit=peer 2>/dev/null || true) |
    EXPECT="${version}" node -e '
      const tree = JSON.parse(require("fs").readFileSync(0, "utf8"));
      const seen = new Map(); const bad = [];
      (function walk(deps) {
        for (const [name, d] of Object.entries(deps || {})) {
          if (name.startsWith("@kduma-autoid/")) {
            seen.set(name, d.version);
            if (d.version !== process.env.EXPECT) bad.push(name + "@" + d.version);
          }
          walk(d.dependencies);
        }
      })(tree.dependencies);
      if (seen.size === 0) { console.error("no @kduma-autoid packages in the dependency tree"); process.exit(1); }
      if (bad.length) { console.error("version mismatch (expected " + process.env.EXPECT + "): " + bad.join(", ")); process.exit(1); }
      console.log("  " + seen.size + " @kduma-autoid package(s) resolved at " + process.env.EXPECT);'
}

require_file() { [[ -f "$1" ]] || fail "missing in installed package: ${1#"${tmp}"/}"; }

echo "Verifying npm installs of ${version} (scope registry: ${registry}${tarballs:+, local tarballs: ${tarballs}})"

# ---- Expo ----
expo_pkg="@kduma-autoid/hal-client-expo"
expo_dir="${tmp}/expo-app"
init_consumer "${expo_dir}" "${expo_pkg}"
install_consumer "${expo_dir}" "${expo_pkg}" expo react-native
expo_root="${expo_dir}/node_modules/${expo_pkg}"
(cd "${expo_dir}" && node -e '
  const p = require(require.resolve("@kduma-autoid/hal-client-expo/app.plugin.js"));
  if (typeof p !== "function") { console.error("app.plugin.js does not export the config plugin function (got " + typeof p + ")"); process.exit(1); }
  console.log("  config plugin loads and is a function");') || fail "Expo config plugin check failed"
require_file "${expo_root}/android/build.gradle"
require_file "${expo_root}/android/src/main/java/dev/duma/android/hal/client/expo/HalClientModule.kt"
echo "  android/build.gradle and HalClientModule.kt present"
check_scope_versions "${expo_dir}" || fail "Expo dependency tree check failed"
echo "OK: Expo consumer"

# ---- Capacitor ----
cap_pkg="@kduma-autoid/hal-client-capacitor"
cap_dir="${tmp}/capacitor-app"
init_consumer "${cap_dir}" "${cap_pkg}"
install_consumer "${cap_dir}" "${cap_pkg}" @capacitor/core
cap_root="${cap_dir}/node_modules/${cap_pkg}"
bin="${cap_dir}/node_modules/.bin/hal-capacitor-sync"
[[ -e "${bin}" ]] || fail "bin hal-capacitor-sync was not linked"
(cd "${cap_dir}" && ./node_modules/.bin/hal-capacitor-sync --help >/dev/null) || fail "hal-capacitor-sync --help failed"
echo "  hal-capacitor-sync --help runs"
# Without an Android project the sync must fail cleanly (non-zero, no stack trace), not crash.
set +e
sync_out="$(cd "${cap_dir}" && ./node_modules/.bin/hal-capacitor-sync --project "${cap_dir}" 2>&1)"
sync_rc=$?
set -e
if [[ ${sync_rc} -eq 0 || "${sync_out}" == *"    at "* ]]; then
  fail "hal-capacitor-sync in a directory without a project should fail cleanly (exit ${sync_rc}): ${sync_out}"
fi
echo "  hal-capacitor-sync without a project fails cleanly (exit ${sync_rc})"
require_file "${cap_root}/android/build.gradle"
require_file "${cap_root}/android/src/main/java/dev/duma/android/hal/capacitor/HalClientPlugin.java"
echo "  android/build.gradle and HalClientPlugin.java present"
(cd "${cap_dir}" && cat > check-esm.mjs <<'JS'
import * as entry from '@kduma-autoid/hal-client-capacitor';
import * as sync from '@kduma-autoid/hal-client-capacitor/sync';
if (Object.keys(entry).length === 0 || Object.keys(sync).length === 0) {
  console.error('ESM entry resolved but exports nothing');
  process.exit(1);
}
console.log(`  ESM import resolves (${Object.keys(entry).length} exports, sync: ${Object.keys(sync).length})`);
JS
  node check-esm.mjs) || fail "Capacitor ESM import failed"
check_scope_versions "${cap_dir}" || fail "Capacitor dependency tree check failed"
echo "OK: Capacitor consumer"

echo "verify-npm-install: all checks passed"
