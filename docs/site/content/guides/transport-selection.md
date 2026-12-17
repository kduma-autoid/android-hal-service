# Transport selection

| Use case | Transport | How to start |
| --- | --- | --- |
| Android app, including Expo and Capacitor | Binder / AIDL | Use the SDK factory for your platform. |
| Browser with commands and events | HTTP + WebSocket | Use `createWebHalClient`. In __HAL_VERSION__, Expo and Capacitor factories use this combination on the web. |
| Network commands only | HTTP | Use `createHttpHalClient` or [raw HTTP](/api/http). |
| One socket for commands and events | WebSocket | Import `createWsHalClient` from `@kduma-autoid/hal-client/ws`. In __HAL_VERSION__, call `connect()` before `requestToken()`. |
| Integration through Android system actions | Intent / Broadcast | Use the [Intent and Broadcast contracts](/api/intent-broadcast). |

In HTTP + WebSocket mode, both channels use the same token. `connectionState` describes the event socket. HTTP commands can still succeed if the event socket is disconnected.

For a browser client, check that it can reach the Android host and that its origin is allowed. Use HTTPS and WSS where the browser requires secure connections.

[TypeScript factory examples](/sdks/typescript)
