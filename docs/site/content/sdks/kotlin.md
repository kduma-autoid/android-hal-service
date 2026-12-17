# Android Kotlin

Add the Maven dependency `dev.duma.android.hal:hal-client:__HAL_VERSION__` as shown in [Installation](/getting-started/installation). The SDK uses Binder and [AIDL v2](/api/aidl). The library manifest declares visibility of the HAL Service package.

Create a client with `HalClient.builder(context)`. The default `HalMode.AUTO` connects to HAL Service and can use embedded plugins if the app has installed a host. The connection opens on demand. Call `connect()` to open it early.

| Task | API |
| --- | --- |
| Request a token | `suspend fun requestToken()` |
| Run a command | `execute(method, paramsJson)` or `execute(method, params: JsonElement)` |
| Listen for events | `events(pattern): Flow<HalEvent>` |
| Inspect the catalog and status | `getDescribe()` and `getStatus()` |
| Close the client | `close()` releases the client and its subscriptions |

Run suspending methods in coroutines tied to the client's owner. `HalResult.body` contains JSON text or `null`. For interface commands, `provider` identifies the plugin and `executedLocally` indicates execution by the embedded host.

[Kotlin example](/examples/kotlin) · [Kotlin / Java reference](/api/android)
