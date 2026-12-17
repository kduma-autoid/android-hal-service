# Embedded plugins

An embedded plugin runs as part of your Android app. Resolve the plugin and its dependencies through Maven, then configure it when you build the app.

| Exposure | Access |
| --- | --- |
| `PRIVATE` / `private` | The client in the app that embeds the plugin |
| `SHARED` / `shared` | The local client and HAL Service after it discovers the provider service |

## Android

Add `hal-client-embedded` and the plugin artifact. Install the host before creating your first client. On a compatible Sunmi device, add `plugin-sunmi-nfc-lib` to use the [NFC plugin](/hardware/plugins/sunmi/nfc).

```kotlin
import android.app.Application
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.plugins.sunmi.nfc.SunmiNfcPlugin

class PosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        HalEmbeddedPlugins.install(this) {
            register(factory = { SunmiNfcPlugin(this@PosApplication) })
        }
    }
}
```

Register `PosApplication` in the manifest. For `SHARED` exposure, also add `hal-client-provider` and declare the provider service with a unique `plugin.id`. [Host specification and example manifest (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/embedded-plugins.md)

## Expo and Capacitor

Each `embeddedPlugins` entry specifies an `artifact` and a fully qualified `pluginClass`. To make the plugin discoverable by HAL Service, set `exposure: 'shared'` and specify its `pluginId`. Exposure defaults to `private`.

- **Expo** accepts the list in the options for `@kduma-autoid/hal-client-expo`. Run prebuild after editing the configuration.
- **Capacitor** accepts the list under `plugins.HalClient`. Run `cap sync android` with the hook from [Capacitor setup](/sdks/capacitor).

Rebuild the app after changing the list. [Mobile configuration examples (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/mobile-integrations.md)
