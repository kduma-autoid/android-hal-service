#!/usr/bin/env bash
# Throwaway Gradle resolution: a clean project whose ONLY repositories are Google, Maven Central and the
# Serverless Registry resolves every required `dev.duma.android.hal*` artifact (with its transitive
# dependencies, through the published POM/Gradle module metadata). Proves a consumer needs nothing else
# (in particular not GitHub Packages).
#
# Usage: scripts/registry/verify-gradle-resolution.sh [--repo-url URL] [--version V] [--staging DIR]
#   --repo-url URL   Maven repository to resolve from (default: $REGISTRY_URL/maven with credentials from
#                    $REGISTRY_TOKEN = project:secret, or - when it is unset inside a GitHub Actions job with
#                    `id-token: write` - a fresh `_:gh.<jwt>` token from the OIDC token (verify_registry.py token),
#                    requested right before Gradle starts because ID tokens live only minutes; a file:// URL
#                    and https://hal-registry.duma.dev/maven use no credentials)
#   --version V      version of the HAL libraries (default: projectVersion from gradle.properties)
#   --staging DIR    take the artifact list from a staging repository instead of the repo layout
# Uses the repository's Gradle wrapper (-p <tmp dir>), so no other Gradle installation is required;
# set GRADLE_CMD to use another launcher.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
repo_url="${REGISTRY_URL:-https://registry.caston.pl}/maven"
version_args=()
staging_args=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --repo-url) repo_url="${2:?--repo-url needs a URL}"; shift 2 ;;
    --version) version_args=(--version "${2:?--version needs a value}"); shift 2 ;;
    --staging) staging_args=(--staging "${2:?--staging needs a directory}"); shift 2 ;;
    -h|--help) sed -n "2,18p" "$0"; exit 0 ;;
    *) echo "verify-gradle-resolution: unknown argument: $1" >&2; exit 64 ;;
  esac
done

mapfile -t coords < <(python3 -I "${root}/scripts/registry/verify_registry.py" list "${version_args[@]}" "${staging_args[@]}")
if [[ ${#coords[@]} -eq 0 ]]; then
  echo "verify-gradle-resolution: no artifacts to resolve" >&2
  exit 1
fi

tmp="$(mktemp -d)"
trap 'rm -rf "${tmp}"' EXIT

# Emulate a fresh consumer. If the same AAR is cached from another repository, Gradle
# first sends HEAD to validate that copy. A 404 there prevents the actual GET. Never
# reuse a runner's dependency cache or init scripts when checking the live registry.
if [[ "${repo_url}" != file:* ]]; then
  export GRADLE_USER_HOME="${tmp}/gradle-home"
fi

# Warm up the wrapper download and the Gradle JVM BEFORE the short-lived OIDC token is requested, so the token's
# minutes are spent on resolution only.
read -ra gradle_cmd <<<"${GRADLE_CMD:-${root}/gradlew --no-daemon --console=plain}"
"${gradle_cmd[@]}" -p "${tmp}" --version >/dev/null

creds=""
if [[ "${repo_url}" != file:* && "${repo_url%/}" != https://hal-registry.duma.dev/maven ]]; then
  if [[ -z "${REGISTRY_TOKEN:-}" && -n "${ACTIONS_ID_TOKEN_REQUEST_URL:-}" && -n "${ACTIONS_ID_TOKEN_REQUEST_TOKEN:-}" ]]; then
    # Audience = the registry URL (without a trailing slash), as for `sreg --oidc`. Never echoed; masked in the log.
    REGISTRY_TOKEN="$(python3 -I "${root}/scripts/registry/verify_registry.py" token --auth oidc \
      --registry "${REGISTRY_URL:-https://registry.caston.pl}")"
    echo "::add-mask::${REGISTRY_TOKEN}"
    export REGISTRY_TOKEN
  fi
  if [[ -z "${REGISTRY_TOKEN:-}" || "${REGISTRY_TOKEN}" != *:* ]]; then
    echo "verify-gradle-resolution: REGISTRY_TOKEN (project:secret, or the GitHub OIDC environment) is required for ${repo_url}" >&2
    exit 1
  fi
  creds='credentials { username = providers.environmentVariable("REGISTRY_TOKEN").get().substringBefore(":"); password = providers.environmentVariable("REGISTRY_TOKEN").get().substringAfter(":") }'
fi

{
  echo 'rootProject.name = "verify-registry-resolution"'
} > "${tmp}/settings.gradle.kts"

{
  cat <<GRADLE
repositories {
    val halGroups = listOf("dev.duma.android.hal", "dev.duma.android.hal.vendor")
    google { content { halGroups.forEach { excludeGroup(it) } } }
    mavenCentral { content { halGroups.forEach { excludeGroup(it) } } }
    maven {
        url = uri("${repo_url}")
        ${creds}
        content { halGroups.forEach { includeGroup(it) } }
    }
}

val probe = configurations.create("probe") {
    isCanBeConsumed = false
    isCanBeResolved = false
}

dependencies {
GRADLE
  for c in "${coords[@]}"; do echo "    \"probe\"(\"${c}\")"; done
  cat <<'GRADLE'
    // Vendor publications are raw, unclassified AARs with POMs and no Gradle module
    // metadata. Specify the extension so Gradle does not probe AAR vs JAR.
    components {
        all {
            if (id.group == "dev.duma.android.hal.vendor") {
                val aar = "${id.name}-${id.version}.aar"
                allVariants {
                    withFiles {
                        removeAllFiles()
                        addFile(aar)
                    }
                }
            }
        }
    }
}

// A plain Gradle project has no Android plugin to select a product flavor. Resolve each
// runtime independently so that both published AARs (e.g. SS2222) must be downloadable.
val runtimes = listOf("stable", "development").associateWith { stability ->
    configurations.create("${stability}Runtime") {
        isCanBeConsumed = false
        extendsFrom(probe)
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(Attribute.of("com.android.build.api.attributes.ProductFlavor:stability", String::class.java), stability)
        }
    }.incoming.artifacts
}

tasks.register("resolveAll") {
    doLast {
        for ((stability, artifacts) in runtimes) {
            val files = artifacts.artifacts.map { it.id.componentIdentifier.displayName + " -> " + it.file.name }
            files.sorted().forEach { println(it) }
            println("$stability resolved ${files.size} artifacts")
        }
    }
}
GRADLE
} > "${tmp}/build.gradle.kts"

echo "Resolving ${#coords[@]} artifact(s) from ${repo_url}"
# gradle_cmd was defined (and warmed up) above; GRADLE_CMD overrides the launcher.
"${gradle_cmd[@]}" -p "${tmp}" --no-configuration-cache resolveAll
