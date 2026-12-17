# Hybrid mode

The Android SDK mode determines where the client runs commands and receives events.

| Mode | Available routes |
| --- | --- |
| `HalMode.AUTO` | Local and remote. With an installed plugin host, the client can use both. |
| `HalMode.REMOTE_ONLY` | Commands and events through HAL Service. |
| `HalMode.LOCAL_ONLY` | Embedded plugins. This mode requires an installed host. |

In `AUTO` mode, use `localRoute(method, pluginId)` or `localRoutePrefix(prefix, pluginId)` before building the client to configure a private route. Locally executed operations do not require a HAL Service token.

`getDescribe()` returns the merged catalog when both sides are available. A local-only response uses `offline` mode and may include `remoteError`. Expo and Capacitor also expose this catalog through `getDescribe()`. A raw Kotlin `execute("system.describe")` call goes to HAL Service.

If several processes use the same hardware, expose the plugin as `SHARED` so HAL can coordinate ownership. [Hybrid routing and ownership (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/android-client-sdk.md#routing-hybrydowy)
