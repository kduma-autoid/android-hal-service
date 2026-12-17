# HAL Service for .NET for Android and MAUI

Use the Android SDK from C# through Binder (AIDL v2), with optional in-process HAL plugins.
Targets .NET 10 for Android and Android 7.0 (API 24) or later. No JavaScript runtime or local HTTP server is required.
The same package works in Android-only projects and the Android target of a MAUI app.

## Install

Keep nuget.org enabled for the Microsoft and Kotlin dependencies. Add the public HAL source once,
then install the client in the Android project.

```sh
dotnet nuget add source https://hal-registry.duma.dev/nuget/index.json --name hal
dotnet add package KDuma.AutoId.Hal.Client
```

In a multi-target MAUI project put the package reference and any plugin items in an
`ItemGroup` with `Condition="'$(TargetFramework)' == 'net10.0-android'"`. Keep platform-specific
registration in the Android target. Set `SupportedOSPlatformVersion` to at least 24.0 for Android.

## Register a session

```csharp
using KDuma.AutoId.Hal.Client;

builder.Services.AddHalClient(options =>
{
    options.ClientId = "my-pos-app";
    options.RequestedPermissions = ["printer", "barcodeScanner"];
});
```

Inject the singleton `HalClient` into your page or service. Without dependency injection, create
`new HalClient(new HalClientOptions { ClientId = "my-pos-app" })` and dispose it when finished.
Create clients after the Android application has started.

```csharp
using System.Text.Json;

await client.RequestTokenAsync();
using var scans = client.Subscribe("barcodeScanner.onScan",
    e => Console.WriteLine($"{e.Source}: {e.Data}"),
    error => Console.WriteLine(error.Code));
var result = await client.ExecuteAsync("printer.print", JsonElement.Parse("""{"text":"Hello"}"""));
Console.WriteLine($"{result.Provider} (local: {result.ExecutedLocally}): {result.Body}");
```

Keep the subscription alive while listening. Disposing it unsubscribes. Callbacks run on the Android
main thread. Use the `JsonElement` overload in trimmed/AOT apps. The object overload uses reflection.
Commands accept a `CancellationToken`. Cancellation after dispatch cannot undo a command.

- `ConnectAsync` is optional. The SDK connects on demand and restores subscriptions on reconnect.
  `Disconnect` pauses the connection. Disposing a client permanently closes the session.
- `RequestTokenAsync` requests consent. Set `AutoRequestToken` to opt in to automatic consent requests.
  `AuthenticateAsync` accepts a saved token. `ClearToken` forgets it. Store secrets outside the app binary.
- `OnConnectionStateChanged`, `OnAuthStateChanged` and `OnProviderChanged` return disposable listeners.
  `HalException.Code` preserves the native error code. The native SDK owns retries and timeouts.
- `GetDescribeAsync` and `GetStatusAsync` include the local catalog when plugins are installed.
  Check `Body.GetProperty("mode")` for offline results. Local commands need no token.

## Embed plugins

Declare each plugin at build time in the application project. A remote-only consumer needs no plugin items.
The following example uses the demo interface privately and shares its Alpha provider with HAL Service.

```xml
<ItemGroup>
  <HalEmbeddedPlugin Include="plugin-generic-demo-lib"
    PluginClass="dev.duma.android.hal.plugins.generic.demo.DemoInterface" />
  <HalEmbeddedPlugin Include="plugin-generic-demo-lib"
    PluginClass="dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin"
    Exposure="shared" PluginId="demo.alpha" />
</ItemGroup>
```

- Use a short Maven artifact name for the SDK version or a full `group:name:version`.
  Classes must have public no-argument constructors. Exposure defaults to `private`.
  Up to 16 shared plugins may specify distinct, required `PluginId` values. `Label` and integer `Version` are optional.
- For embedded builds the bundled Gradle wrapper needs a JDK (tested with 21) and network access on first build.
  MSBuild resolves the plugins from `https://hal-registry.duma.dev/maven` or a custom `HalMavenUrl`
  (HTTPS or a local file URI). It generates the provider manifest and Java registry under `obj`.
  Android installs the plugins before application startup, including service-only starts.
- `HalMode.Auto` selects local and remote providers. Set `LocalRoutes["demo.echo"] = "demo.alpha"`
  or use `LocalRoutePrefixes` to pin a private route. `HalMode.LocalOnly` requires plugins and never
  binds HAL Service. `HalMode.RemoteOnly` ignores local plugins.

See the [MAUI example](https://github.com/kduma-autoid/android-hal-service/tree/main/clients/dotnet/example)
for a complete app. From a checkout, run `scripts/ci/build-dotnet.sh` with .NET SDK 10,
the `maui-android` workload, JDK 21 and the Android SDK. The script tests and packs the library, then builds the
example against this checkout's NuGet package and Maven artifacts.
