# @kduma-autoid/hal-client-capacitor

HAL client for [Capacitor](https://capacitorjs.com) 9 apps.

- **Android**: a native Capacitor plugin (`HalClient`) over the HAL SDK. Plugins that are compiled into
  your app run in the app process; everything else is reached through the HAL Service over Binder.
- **Web**: HTTP for commands and tokens and WebSocket for events by default.
- **iOS / other**: not supported, `createCapacitorHalClient` throws a clear error.

Embedded plugins are fixed at build time (`capacitor.config` + `cap sync`); nothing is loaded dynamically from JS.

## Install

```sh
npm install @kduma-autoid/hal-client-capacitor
npm install -D @capacitor/cli typescript   # your app already has them; only needed for `capacitor.config.ts`
npx cap sync android
```

`@capacitor/core` ^9 is a peer dependency. `@capacitor/cli` is not declared by this package (every Capacitor app has it); the
`hal-capacitor-sync` hook uses it, when present, to load the config when you run it by hand (see below).

## Usage

```ts
import { createCapacitorHalClient } from '@kduma-autoid/hal-client-capacitor';

const client = createCapacitorHalClient({
  clientId: 'my-pos-app',
  requestedPermissions: ['printer', 'barcodeScanner'],
  // Web only: where the HAL Service is. Ignored on Android.
  baseUrl: 'http://localhost:8400',
  webTransport: 'http+ws', // default on web, ignored on Android
});

await client.requestToken();
const result = await client.execute('printer.print', params, { onMeta: (meta) => console.log(meta.provider) });
const off = await client.on('barcodeScanner.onScan', (name, data, meta) => console.log(name, data, meta?.source));
await off();
client.dispose();
```

`createCapacitorHalClient(options, overrides?)` picks the implementation with `Capacitor.getPlatform()`:

| Platform | Client |
|---|---|
| `android` | `createNativeHalClient` over the `HalClient` plugin: one native session per client, local (embedded) routes need no token |
| `web` | `createWebHalClient` with the selected `webTransport` |
| anything else | throws `HalNotSupportedError` (`code: 'not_supported'`, same as the Expo package) |

The package also re-exports the shared types (`@kduma-autoid/hal-client-common`) and the low-level transports (`NativeSession`, `NativeCommandTransport`, ...,
`HttpCommandTransport`, `WsConnection`, ...), `HalClient`, `TokenManager` and `createWebHalClient`, for
assembling a client by hand.

### Reloading the WebView

A WebView reload keeps the native plugin instance, and with it every native client of the previous page,
alive. The first `createCapacitorHalClient` call of a page therefore calls the plugin's `closeAll()` once, so
stale clients (Binder connections, subscriptions) are released. Do not create clients from two JS contexts at
the same time.

### Errors

Native rejections carry `{ code, message }` (the HAL error codes such as `unauthorized`, `user_denied`,
`device_unavailable`, plus bridge codes such as `service_unavailable`, `service_not_installed`,
`request_timeout`, `cancelled`). They surface as `HalError(code)`, `HalConnectionError` or `HalTimeoutError`.
`unauthorized` always means HAL rejected the token before it handed the command to a plugin, so the client may renew
the token and retry once. A plugin that answers `unauthorized` itself reaches you as `plugin_error` and is never retried;
this guarantee needs a HAL service with that remap, because an older HAL passes the plugin's code through unchanged and the
client cannot tell it from a token rejection.
Capacitor's own `UNIMPLEMENTED`/`UNAVAILABLE` (plugin not synced into the app) surface as `HalConnectionError`.

## Embedded plugins: `capacitor.config`

Configure the plugins that are compiled into the app in `capacitor.config.ts|json` under `plugins.HalClient`:

```ts
import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'dev.example.pos',
  appName: 'POS',
  webDir: 'dist',
  plugins: {
    HalClient: {
      embeddedPlugins: [
        {
          artifact: 'plugin-generic-demo-lib',
          pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
          exposure: 'shared',
          pluginId: 'demo.alpha',
        },
      ],
    },
  },
};

export default config;
```

| Option | |
|---|---|
| `embeddedPlugins[].artifact` | Short name (`plugin-generic-demo-lib` -> `dev.duma.android.hal:<name>:<sdkVersion>`) or full `group:name:version` |
| `embeddedPlugins[].pluginClass` | Fully qualified class with a public no-arg constructor |
| `embeddedPlugins[].exposure` | `private` (default: only this app's HAL client sees it) or `shared` (declared to the HAL Service, other apps can use it) |
| `embeddedPlugins[].pluginId` | **Required for `shared`**; written to the manifest as `plugin.id`. Unique, at most 16 shared plugins per app |
| `embeddedPlugins[].label`, `.version` | Optional display label / integer plugin version |
| `mavenUrl` | Maven repository, default `https://hal-registry.duma.dev/maven` (https only, no credentials) |
| `sdkVersion` | HAL SDK release, default: this package's version |
| `mavenLocal`, `extraMavenRepositories` | Development only: resolve unreleased artifacts from `~/.m2` / `https:` or `file:` repositories |

An invalid configuration fails the sync with a message naming the entry (`embeddedPlugins[1].pluginClass: ...`).
Without `plugins.HalClient` the plugin works as a plain remote client.

## The sync hook: `hal-capacitor-sync`

Capacitor generates `android/` and cannot know about the HAL artifacts. Add the hook to your app's
`package.json`, so it runs after every `npx cap sync` / `cap add` / `cap update`:

```json
{
  "scripts": {
    "capacitor:sync:after": "hal-capacitor-sync"
  }
}
```

It reads `plugins.HalClient` and patches the Android project. Every change lives between marker comments
(`// <hal:...>` / `<!-- <hal:...> -->`) and is replaced in place, so running it twice changes nothing and a
changed configuration updates the blocks instead of duplicating them:

| File | Change |
|---|---|
| `android/build.gradle` (`allprojects { repositories {`), or `settings.gradle` when it uses `dependencyResolutionManagement` | Maven repository block (`// <hal:repositories>`), after `google()`/`mavenCentral()`. Always present: the plugin library itself depends on `hal-client-bridge` |
| `android/app/build.gradle(.kts)` `dependencies {` | `hal-client-bridge` always; `hal-client-embedded` with any embedded plugin; `hal-client-provider` with any shared one; each plugin artifact (`// <hal:dependencies>`) |
| `android/app/src/main/AndroidManifest.xml` | One provider `<service>` per shared plugin (`<!-- <hal:provider-services> -->`); removed when none |
| `android/app/src/main/java/dev/duma/android/hal/generated/HalGeneratedPlugins.kt` | Registers the embedded plugins at process start (`HalBridgeInitProvider` looks it up by name); removed when `embeddedPlugins` is empty. A file with that name that this tool did not generate is never overwritten |

The Kotlin registry needs Kotlin support in the app module: Android Gradle Plugin 9 (the Capacitor 9
template) has it built in; with AGP 8 add `apply plugin: 'kotlin-android'` (the hook warns).

Where the configuration comes from, in this order:

1. `CAPACITOR_CONFIG`, which Capacitor sets for its hooks: the fully evaluated config, TypeScript included.
2. `@capacitor/cli`'s config loader, when you run `npx hal-capacitor-sync [--project <dir>]` by hand and the CLI is installed
   (it imports `@capacitor/cli/dist/config`, an internal module; if that ever moves, step 3 applies).
3. Fallback without the CLI: `capacitor.config.json`, or `capacitor.config.js|mjs|cjs`. A `capacitor.config.ts`
   needs one of the two above.

The hook runs once per platform; it skips everything but `android`. Exit code `1` with a message on
stderr for an invalid configuration, an unpatchable file (it says which markers to add by hand), or a
missing Android project (`npx cap add android` first).

Add `android/` to version control as Capacitor recommends; the patches are plain, reviewable text.

## Web

Choose `webTransport` when calling `createCapacitorHalClient`. Android always uses the native bridge.

| Mode | Token and commands | Events | Startup |
|---|---|---|---|
| `http+ws` (default) | HTTP | WebSocket | The socket opens on the first subscription or explicit `connect()`. |
| `ws` | WebSocket | Same WebSocket | Call `await client.connect()` before `await client.requestToken()`. |
| `http` | HTTP | Unavailable | Skip `connect()` and `on()`. |

On web the plugin has no implementation: every method of the raw `HalClient` plugin rejects with
`UNAVAILABLE` ("use createCapacitorHalClient ..."). `createCapacitorHalClient` never calls it; it returns the
HTTP/WebSocket client, which needs `baseUrl` (or `host`/`port`/`secure`) and a service key or a token
request answered on the device. A service key restricted to `origins` is accepted only when the request carries
an `Origin` header: a browser (the web build in a Capacitor WebView) sends one, a Node or native HTTP client does
not and needs a key without that restriction.

## Android requirements

- Capacitor 9 (`minSdk` 26, Java 21, AGP 9).
- The HAL Service app for remote plugins; embedded plugins work without it.
- Native errors are never swallowed; the plugin does not log tokens or service keys.

## Development

```sh
pnpm --dir clients/ts --filter @kduma-autoid/hal-client-capacitor build test typecheck
```

The Android plugin source (`android/src/main/java/.../HalClientPlugin.java`) is checked against the shared
contract fixture `clients/ts/packages/transport-native/contract/bridge-contract.json` by the tests.
