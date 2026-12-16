# @kduma-autoid/hal-client-expo

HAL client for Expo apps.

| Platform | What `createExpoHalClient` gives you |
|---|---|
| Android | A client on the native bridge (`HalClient` Expo module over `hal-client-bridge`): the HAL Service through Binder, plus **embedded plugins** compiled into your app and routed locally. |
| Web | The HTTP/WebSocket client (`createWebHalClient`) talking to a HAL Service reachable from the browser. No embedded plugins. |
| iOS / other | Throws `HalNotSupportedError` (`code: 'not_supported'`). |

The package contains the JS API, the Android Expo module and a config plugin. The config plugin sets up
Gradle, the manifest and the embedded-plugin registry during `expo prebuild`; nothing is loaded dynamically,
the list of plugins is fixed at build time.

## Install

```sh
npx expo install @kduma-autoid/hal-client-expo
```

Requires Expo SDK 58 or newer (`expo` is a peer dependency). Then add the config plugin to `app.json`
(or `app.config.js`) and build a development build, see below.

## Usage

```ts
import { createExpoHalClient } from '@kduma-autoid/hal-client-expo';

const client = createExpoHalClient({
  clientId: 'my-pos-app',
  requestedPermissions: ['printer', 'barcodeScanner'],
  // Web only: where the HAL Service listens. Android uses the native bridge and ignores it.
  baseUrl: 'http://localhost:8400',
  webTransport: 'http+ws', // default on web, ignored on Android
});

await client.requestToken();

const result = await client.execute('printer.print', params, {
  onMeta: (meta) => console.log(meta.provider, meta.local),
});

const unsubscribe = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});
await unsubscribe();

client.dispose();
```

`method@provider` pins one provider for a call (`light.on@sunmi.tms.led`), `event@source` does the same for
subscriptions. Calls that resolve to an embedded plugin run in the app process and need no token; the client
asks the bridge first, so no permission dialog is shown for them.

The package also re-exports the low-level pieces for assembling a client by hand: `HalClient`,
`createWebHalClient`, the native transports (`NativeConnection`, `NativeCommandTransport`,
`NativeEventTransport`, `NativeAuthTransport`, `createNativeHalClient`, the `NativeHalBridge` contract), the
HTTP and WebSocket transports and everything from `@kduma-autoid/hal-client-common` (errors, types).
`ExpoHalBridge` is the `NativeHalBridge` implementation over the Expo module.

## Config plugin

```json
{
  "expo": {
    "plugins": [
      [
        "@kduma-autoid/hal-client-expo",
        {
          "embeddedPlugins": [
            {
              "artifact": "plugin-generic-demo-lib",
              "pluginClass": "dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin",
              "exposure": "shared",
              "pluginId": "demo.alpha"
            }
          ]
        }
      ]
    ]
  }
}
```

The plugin is optional for apps that only talk to the HAL Service: with no options it still adds the Maven
repository and the bridge dependency.

| Option | Meaning |
|---|---|
| `embeddedPlugins[].artifact` | Short name (`plugin-generic-demo-lib` becomes `dev.duma.android.hal:plugin-generic-demo-lib:<sdkVersion>`) or full `group:name:version`. |
| `embeddedPlugins[].pluginClass` | Fully qualified class of the `HalPlugin`; public, no-arg constructor. |
| `embeddedPlugins[].exposure` | `private` (default): only this app's client uses the plugin. `shared`: also offered to other HAL clients through the HAL Service. |
| `embeddedPlugins[].pluginId` | **Required for `shared`** (written to `plugin.id`), unique among shared plugins. |
| `embeddedPlugins[].label`, `.version` | Optional display label and integer plugin version of a shared plugin. |
| `mavenUrl` | Maven repository for the HAL artifacts. Default `https://hal-registry.duma.dev/maven`. |
| `sdkVersion` | HAL release to depend on. Default: the version of this npm package. |
| `mavenLocal` | Development only: also resolve from `~/.m2` (unpublished builds). |
| `extraMavenRepositories` | Development only: extra `https:` / `file:` repository URLs. Never put credentials in the URL. |

At most 16 plugins can be `shared`. Invalid options fail `expo prebuild` with a message naming the entry, for
example `embeddedPlugins[1].pluginId: is required (non-empty) when exposure is 'shared'`.

During `expo prebuild` the plugin

1. adds the Maven repository to `android/build.gradle` (a marked `allprojects { repositories { ... } }` block at the end);
2. adds `implementation(...)` lines to `android/app/build.gradle`: `hal-client-bridge` always, `hal-client-embedded`
   with any embedded plugin, `hal-client-provider` with any shared plugin, then each plugin artifact;
3. declares one provider `<service>` (`dev.duma.android.hal.client.provider.HalPluginSlot<n>`) per shared plugin in
   `AndroidManifest.xml`, so the HAL Service can discover it. Other manifest entries are not touched;
4. writes `android/app/src/main/java/dev/duma/android/hal/generated/HalGeneratedPlugins.kt`, the registry the bridge
   loads when the process starts (before `Application.onCreate`, so the plugin is available even when HAL starts
   your app without UI). The file is removed again when no embedded plugin is configured. A file at that path that
   was not generated by the tool is never overwritten.

Everything is idempotent: running `expo prebuild` again, with or without `--clean`, gives identical files, and
removing a plugin from the options removes its services, dependency and registry entry.

## Development build required

The native module and the embedded plugins are compiled into your app, so **Expo Go cannot run HAL on Android**:
use a development build (`npx expo run:android`, or EAS Build with `developmentClient: true`) or a production APK.
Without the module `createExpoHalClient` throws `HalNativeModuleMissingError` (`code: 'native_module_missing'`)
explaining this. Changing the plugin options needs a new `expo prebuild` and native build.

The native side depends on Maven artifacts (`dev.duma.android.hal:*`). The registry URL is added by the
plugin; for unreleased builds enable `mavenLocal` and publish the SDK to `~/.m2` first.

## Web

Choose `webTransport` when calling `createExpoHalClient`. Android always uses the native bridge.

| Mode | Token and commands | Events | Startup |
|---|---|---|---|
| `http+ws` (default) | HTTP | WebSocket | The socket opens on the first subscription or explicit `connect()`. |
| `ws` | WebSocket | Same WebSocket | Call `await client.connect()` before `await client.requestToken()`. |
| `http` | HTTP | Unavailable | Skip `connect()` and `on()`. |

Set `baseUrl` (or `host`/`port`/`secure`). The browser must be allowed to reach the HAL Service (CORS and, for
an `https` page, TLS). Embedded plugins and the config plugin do not apply on the web.

Platform selection happens at call time (`Platform.OS`), and the native module is only touched on Android, so
one bundle works everywhere and the web build never loads Android code.

## JS reload

Each JS client owns one native session. When the JS context is reloaded (Fast Refresh, `reload`) the adapter asks
the module to `closeAll()` the first time it is created, so sessions of the previous JS context do not leak
(subscriptions, Binder connections, in-flight requests). When the Android app context is destroyed the module
closes every client as well.

## Troubleshooting

- **`The 'HalClient' native module is not part of this app`**: running in Expo Go, or the binary predates adding
  the package. Run `npx expo prebuild` and rebuild a development build.
- **`Could not resolve dev.duma.android.hal:...` in Gradle**: the Maven repository is not reachable or the version
  is unpublished. Check `mavenUrl`/`sdkVersion`, or use `mavenLocal: true` with a locally published SDK.
- **`embeddedPlugins[n].<field>: ...` during prebuild**: the plugin options are invalid, the message names the field.
- **`exists but was not generated by @kduma-autoid/hal-client-native-config`**: a hand-written
  `HalGeneratedPlugins.kt` sits at the generated path. Move or delete it.
- **`service_not_installed` / `service_unavailable` errors on Android**: the HAL Service is not installed or not
  reachable. Embedded plugins keep working without it (local routes need no token or service).
- **`unauthorized`**: no token yet; call `client.requestToken()` (shows the permission dialog) or set a service key.
  It is reserved for HAL's own token check, so the client may retry once after renewing. A plugin that returns
  `unauthorized` itself arrives as `plugin_error` and is not retried; that guarantee needs a HAL service with the remap.
- **Manifest merger conflicts for `HalPluginSlot<n>`**: another library declares the same service name; only the
  plugin should own the `dev.duma.android.hal.client.provider.*` services.
- **The root `build.gradle` uses `dependencyResolutionManagement` with `FAIL_ON_PROJECT_REPOS`**: add the Maven
  repository to `settings.gradle` yourself; the plugin only patches the root project's `allprojects`.
- **Web: `HalNotSupportedError`** appears on iOS (and other platforms), where neither transport exists.
