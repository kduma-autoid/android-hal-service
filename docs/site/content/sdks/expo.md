# Expo

`@kduma-autoid/hal-client-expo` requires Expo SDK 58 or later. On Android, `createExpoHalClient` connects through a native module and Binder. Expo Web uses HTTP for tokens and commands and WebSocket for events. On iOS, the factory throws an error with code `not_supported`.

## Build the Android app

After [installing the package](/getting-started/installation), add the config plugin to your Expo configuration. If you already have a `plugins` array, append the HAL entry.

```json
{
  "expo": {
    "plugins": ["@kduma-autoid/hal-client-expo"]
  }
}
```

```sh
npx expo prebuild --platform android
npx expo run:android
```

Use a development or production build that includes the native module. In Expo Go on Android, the factory throws `native_module_missing`. Run prebuild and rebuild the app whenever the plugin configuration changes.

In shared code, set `baseUrl` for the web build. On Android the client reaches HAL Service through Binder. [First command](/getting-started/first-command) shows the shared setup.

[Expo example](/examples/expo) · [Embedded plugin configuration](/guides/embedded-plugins)
