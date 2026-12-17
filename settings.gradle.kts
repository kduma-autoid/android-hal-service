pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // HAL libraries (dev.duma.android.hal, dev.duma.android.hal.vendor) now live in the Serverless
        // Registry. Read order: private registry (needs a read credential; skipped when none is configured),
        // public read-only host, then GitHub Packages.
        val halGroups = listOf("dev.duma.android.hal", "dev.duma.android.hal.vendor")
        val registryUrl = (System.getenv("REGISTRY_URL")?.takeIf { it.isNotBlank() }
            ?: providers.gradleProperty("registry.url").orNull?.takeIf { it.isNotBlank() }
            ?: "https://registry.caston.pl").trimEnd('/')
        // Token format `project:secret` -> Basic credentials username=project, password=secret.
        val registryToken = System.getenv("REGISTRY_TOKEN")?.takeIf { it.isNotBlank() }
            ?: providers.gradleProperty("registry.token").orNull?.takeIf { it.isNotBlank() }
        val registryUser = System.getenv("REGISTRY_USER")?.takeIf { it.isNotBlank() }
            ?: providers.gradleProperty("registry.user").orNull?.takeIf { it.isNotBlank() }
            ?: registryToken?.substringBefore(':', "")?.takeIf { it.isNotEmpty() }
        val registryPassword = registryToken?.let { if (':' in it) it.substringAfter(':') else it }
        if (registryUser != null && registryPassword != null) {
            maven {
                name = "HalRegistry"
                url = uri("$registryUrl/maven")
                credentials {
                    username = registryUser
                    password = registryPassword
                }
                content { halGroups.forEach { includeGroup(it) } }
            }
        }
        maven {
            name = "HalRegistryPublic"
            url = uri("https://hal-registry.duma.dev/maven")
            content { halGroups.forEach { includeGroup(it) } }
        }
        // Last fallback, kept until the migration to the registry is verified (scripts/registry-migration,
        // docs/spec/distribution.md): historical versions stay resolvable if a registry grant is missing.
        // Remove together with the GitHub Packages publishing leftovers once `verify` reports a complete copy.
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/kduma-autoid/android-hal-service")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                    ?: providers.gradleProperty("gpr.user").orNull ?: ""
                password = System.getenv("GITHUB_TOKEN")
                    ?: providers.gradleProperty("gpr.key").orNull ?: ""
            }
            content { halGroups.forEach { includeGroup(it) } }
        }
    }
}

// Read-only CI checks must be able to build a checkout before its dependencies are published.
if (providers.environmentVariable("GITHUB_EVENT_NAME").orNull == "pull_request") {
    apply(from = "scripts/contracts/vendor.settings.gradle")
}

rootProject.name = "HAL Service"

include(":shared:hal-routing-core")
include(":shared:hal-descriptors")
include(":shared:hal-interfaces")
include(":shared:hal-descriptor-export")
include(":shared:hal-descriptor-ksp", ":shared:hal-descriptor-fixture")

include(":clients:android:hal-client-contract")
include(":clients:android:hal-client-core")
include(":clients:android:hal-client-aidl")
include(":clients:android:hal-client-routing")
include(":clients:android:hal-client-embedded")
include(":clients:android:hal-client-provider")
include(":clients:android:hal-client")
include(":clients:android:hal-client-bridge")
include(":clients:android:example")

include(":service:hal-contract")
include(":service:hal-service")

include(":service:transport:transport-core")
include(":service:transport:transport-ktor-core")
include(":service:transport:transport-aidl")
include(":service:transport:transport-ws")
include(":service:transport:transport-http")
include(":service:transport:transport-intent")
include(":service:transport:transport-broadcast")

include(":plugins:common:scan-feedback-lib")
include(":plugins:common:usb-scanner-lib")
include(":plugins:common:camera-scanner-lib")

include(":plugins:generic:plugin-generic-lib")
include(":plugins:generic:plugin-generic-demo-lib")
include(":plugins:generic:plugin-generic-demo-beta-bundle")

include(":plugins:msr605x:plugin-msr605x-lib")
include(":plugins:msr605x:plugin-msr605x-bundle")

include(":plugins:dymo:plugin-dymo-m10-lib")
include(":plugins:dymo:plugin-dymo-bundle")

include(":plugins:newland:plugin-newland-scanner-cem200-lib")
include(":plugins:newland:plugin-newland-bundle")

include(":plugins:mlkit:plugin-mlkit-scanner-camera-lib")
include(":plugins:mlkit:plugin-mlkit-bundle")

include(":plugins:zxingcpp:plugin-zxingcpp-scanner-camera-lib")
include(":plugins:zxingcpp:plugin-zxingcpp-bundle")

include(":plugins:sunmi:plugin-sunmi-bundle")
include(":plugins:sunmi:plugin-sunmi-scanner-lib")
include(":plugins:sunmi:plugin-sunmi-scanner-ss2222-lib")

include(":plugins:sunmi:sunmiperipher:plugin-sunmi-sunmiperipher-sdk")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-statuslight-lib")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-nfc-lib")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-card-lib")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-screen-lib")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-docker-lib")
include(":plugins:sunmi:sunmiperipher:plugin-sunmi-sunmiperipher-bundle")

include(":plugins:sunmi:tms:plugin-sunmi-tms-sdk")
include(":plugins:sunmi:tms:plugin-sunmi-device-lib")
include(":plugins:sunmi:tms:plugin-sunmi-led-lib")
include(":plugins:sunmi:tms:plugin-sunmi-software-lib")
include(":plugins:sunmi:tms:plugin-sunmi-system-lib")
include(":plugins:sunmi:tms:plugin-sunmi-network-lib")
include(":plugins:sunmi:tms:plugin-sunmi-kiosk-lib")
include(":plugins:sunmi:tms:plugin-sunmi-tms-bundle")

include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-sunmiscannersdk-sdk")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-rfid-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-common-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-inner-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-camera-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-legacycamera-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-scanner-external-lib")
include(":plugins:sunmi:sunmiscannersdk:plugin-sunmi-sunmiscannersdk-bundle")

include(":plugins:sunmi:printerx:plugin-sunmi-printerx-sdk")
include(":plugins:sunmi:printerx:plugin-sunmi-manager-lib")
include(":plugins:sunmi:printerx:plugin-sunmi-printer-lib")
include(":plugins:sunmi:printerx:plugin-sunmi-drawer-lib")
include(":plugins:sunmi:printerx:plugin-sunmi-lcd-lib")
include(":plugins:sunmi:printerx:plugin-sunmi-printerx-bundle")

include(":vendor")
