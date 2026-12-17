# HAL MAUI example

This .NET 10 Android app consumes the [client NuGet package](../README.md) and embeds two classes from
`plugin-generic-demo-lib`. The `DemoInterface` definition uses the default private exposure.
The `demo.alpha` provider is shared with HAL Service through an exported plugin slot.
The app runs on Android 7.0 (API 24) and newer on ARMv7, ARM64 and x86-64. The app ID is
`dev.duma.android.hal.example.maui`, so it can coexist with the Expo and Capacitor examples.

Install `example-maui-<version>.apk` from [GitHub Releases](https://github.com/kduma-autoid/android-hal-service/releases).
To build from a checkout, run `scripts/ci/build-dotnet.sh` from the repository root with JDK 21,
the Android SDK, .NET 10 and the `maui-android` workload installed. The script stages this checkout's
NuGet package and Maven artifacts, then builds the example with the version and build number from
`gradle.properties`. CI signs the APK in a separate job. For local testing, use the locally signed
`*-Signed.apk` under `clients/dotnet/example/bin/Release/net10.0-android/`. Switching between local and
release signatures may require uninstalling the previous example, which clears its data.

1. Without HAL Service installed, tap **Run command**. The prefilled `demo.echo` should return
   `HELLO FROM MAUI` locally. Change the method or JSON parameters to experiment.
2. Tap **Listen for events**, then **Emit demo.notice**. Check that the event reports `demo.alpha`
   as its source. Listening again replaces the subscription. Leaving the page releases it.
3. Use **Describe devices** and **Show status** to inspect the offline catalog.
4. Install HAL Service, tap **Request HAL access** and approve the `system` and `demo` permissions. Repeat the
   catalog calls to see the combined service and embedded devices. The example displays granted
   permissions and connection state without showing the token.
