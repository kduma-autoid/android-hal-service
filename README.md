<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="branding/hal-logo-dark.svg">
    <img src="branding/hal-logo.svg" alt="HAL Service" width="390">
  </picture>
</p>

HAL Service is a hardware abstraction layer for Android: a foreground service that gives other apps
access to device hardware — printers, barcode scanners, card readers, status lights and more — through
plugins, over HTTP, WebSocket, AIDL, intents and broadcasts.

## Repository

| Path | Contents |
|------|----------|
| `service/hal-service` | The HAL Service app (flavours `generic` / `sunmi` × `stable` / `development`) |
| `service/hal-contract` | The plugin contract, shared by the service and plugins |
| `service/transport/*` | Communication channels: HTTP, WebSocket, AIDL, intents, broadcasts |
| `plugins/` | Plugins — generic hardware interfaces, Sunmi devices — and their standalone bundle apps |
| `clients/android` | Android client SDK (`hal-client` and its modules) and an example app |
| `clients/dotnet` | .NET for Android client, embedded plugin tooling and MAUI example |
| `clients/ts` | TypeScript client library, the Expo and Capacitor integrations, and the demo apps |
| `shared/` | Routing logic shared by the service and the client SDK (`hal-routing-core`) |
| `docs/spec` | Specification (in Polish) |
| `branding/` | Logo, app icons and how to use them |

## Client SDKs

**Android (Kotlin / Java)** — published to the Maven repository `https://hal-registry.duma.dev/maven`
as `dev.duma.android.hal:<artifact>:<version>` (minSdk 24):

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://hal-registry.duma.dev/maven")
            content { includeGroupByRegex("dev\\.duma\\.android\\.hal(\\.vendor)?") }
        }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("dev.duma.android.hal:hal-client:0.0.18")
}
```

Apps that embed plugins also add `hal-client-embedded` (and `hal-client-provider` to share them with HAL Service).

**.NET for Android and MAUI** — install `KDuma.AutoId.Hal.Client` from the HAL NuGet feed.
The [C# SDK](clients/dotnet/README.md) targets .NET 10 and Android API 24 or later.
See the [MAUI example](clients/dotnet/example/README.md) for local commands, events and the shared demo plugin.

```sh
dotnet nuget add source https://hal-registry.duma.dev/nuget/index.json --name hal
dotnet add package KDuma.AutoId.Hal.Client
```

**TypeScript, Expo and Capacitor** — npm packages in the `@kduma-autoid` scope, served from
`https://hal-registry.duma.dev/npm/`. Point the scope at the registry in your project's `.npmrc`
(works for npm and pnpm), then install:

```ini
@kduma-autoid:registry=https://hal-registry.duma.dev/npm/
```

```sh
npm install @kduma-autoid/hal-client                 # web / Node client
npm install @kduma-autoid/hal-client-expo            # Expo (Android + web)
npm install @kduma-autoid/hal-client-capacitor       # Capacitor (Android + web)
```

Private access and the release process are described in [`docs/spec/distribution.md`](docs/spec/distribution.md).

Specifications (Polish):
[Android client SDK](docs/spec/android-client-sdk.md) ·
[embedded plugins](docs/spec/embedded-plugins.md) ·
[plugin sources and selection](docs/spec/plugin-sources.md) ·
[AIDL protocol v2](docs/spec/protocol-aidl.md) ·
[standalone use](docs/spec/standalone-sdk.md) ·
[Expo and Capacitor](docs/spec/mobile-integrations.md) ·
[distribution](docs/spec/distribution.md).
