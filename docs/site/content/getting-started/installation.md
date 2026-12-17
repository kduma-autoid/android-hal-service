# Installation

## Android device

1. Download the HAL Service APK from [GitHub Releases](https://github.com/kduma-autoid/android-hal-service/releases). Choose `sunmi` for supported Sunmi hardware or `generic` for other devices. Start with the stable APK, which has no `-development` suffix.
2. Start the service on the device. If your hardware integration ships separately, install the appropriate plugin bundle as well.
3. For network integrations, check the service address and transport availability. The default port is `8400`. `localhost` refers to the device running the client.

## SDK

JavaScript, Expo, and Capacitor packages are available from the HAL registry. Add the scope to your project's `.npmrc` as shown below.

```ini
@kduma-autoid:registry=https://hal-registry.duma.dev/npm/
```

::: code-group

```sh [TypeScript]
npm install @kduma-autoid/hal-client@__HAL_VERSION__
```

```sh [Expo]
npx expo install @kduma-autoid/hal-client-expo@__HAL_VERSION__
```

```sh [Capacitor]
npm install @kduma-autoid/hal-client-capacitor@__HAL_VERSION__
```

:::

For Kotlin and Java, add the Maven repository and the SDK dependency. Gradle also resolves its transitive dependencies. The Android SDK requires API level 24 or later.

```kotlin
// settings.gradle.kts, inside dependencyResolutionManagement.repositories
maven {
    url = uri("https://hal-registry.duma.dev/maven")
    content {
        includeGroup("dev.duma.android.hal")
        includeGroup("dev.duma.android.hal.vendor")
    }
}

// app/build.gradle.kts, inside dependencies
implementation("dev.duma.android.hal:hal-client:__HAL_VERSION__")
```

Complete the Android setup for [Expo](/sdks/expo) or [Capacitor](/sdks/capacitor) before building your app. You can also use the HTTP and WebSocket protocols without installing an SDK.

## Check the service

```sh
curl --fail-with-body http://localhost:8400/api/health
```

If you run this command on another device, use the HAL Service device's reachable address. For a browser client, make sure the address works with your browser's CORS and TLS settings. Then send your [first command](/getting-started/first-command).
