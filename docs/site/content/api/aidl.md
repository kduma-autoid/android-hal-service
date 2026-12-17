# AIDL

HAL Service exposes an AIDL v2 client contract. The Android SDK handles binding, sessions, and state restoration. For a custom client, use the declarations in the `hal-client-contract` module.

| Interface | Purpose |
| --- | --- |
| `IHalService` | Exposes `getProtocolVersion()` and opens a session through `openSession(callback)`. |
| `IHalSession` | Accepts commands, authentication, subscriptions, cancellation, and close requests. |
| `IHalCallback` | Delivers results by request ID, events, and session invalidation. |

The service returns protocol version `2`. `HalPayload` carries JSON and can use a file descriptor for large payloads. `HalResponse` contains a result or error and can include provider metadata. Each session has its own authentication and subscriptions. On Kotlin and Java, `HalClient` manages this lifecycle.

[AIDL source files](https://github.com/kduma-autoid/android-hal-service/tree/v__HAL_VERSION__/clients/android/hal-client-contract/src/main/aidl) · [AIDL v2 specification (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/protocol-aidl.md)
