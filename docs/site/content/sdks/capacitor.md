# Capacitor

`@kduma-autoid/hal-client-capacitor` works with Capacitor 9. Android requires API level 26 or later and Java 21. `createCapacitorHalClient` uses a native plugin on Android and HTTP plus WebSocket in the browser. On iOS, the factory throws an error with code `not_supported`.

## Sync the Android project

After [installing the package](/getting-started/installation), add the hook to your existing `scripts` in `package.json`. It adds the Maven repository and Android dependencies. If you use embedded plugins, it generates their configuration as well.

```json
{
  "scripts": {
    "capacitor:sync:after": "hal-capacitor-sync"
  }
}
```

If the project still needs the Android platform, run `npx cap add android`. Build the web app into `webDir`, then run the following commands.

```sh
npx cap sync android
npx cap open android
```

Use `createCapacitorHalClient` to select the implementation for the current platform. The web build uses `baseUrl`. The Android app sends calls through the native bridge.

[Capacitor example](/examples/capacitor) · [Embedded plugin configuration](/guides/embedded-plugins)
