# WebSocket

Connect to `ws://localhost:8400/ws` or its WSS equivalent. Send messages as JSON text. The client chooses an `id` to match each `response` or `error` to its request. Events arrive independently.

| Client frame type | Fields alongside `id` and `type` |
| --- | --- |
| `requestToken` | `clientId`, optional `requestedPermissions` and `serviceKey` |
| `authenticate` | `token` |
| `command` | `method`, optional `params` |
| `subscribe`, `unsubscribe` | `events`, an array of patterns |

## Responses and events

```jsonl
{"id":"3","type":"response","provider":"sunmi.printerx.printer","result":{}}
{"id":"4","type":"error","error":{"code":"unauthorized","message":"Not authenticated"}}
{"type":"event","event":"barcodeScanner.onScan","source":"sunmi.scanner.inner","data":{"data":"5901234123457","format":"EAN13"}}
```

In a command response, `provider` identifies the plugin that handled the interface command. An event's `source` identifies its emitter. Authenticate and restore subscriptions for every new session. A single rejected pattern causes the entire `subscribe` frame to fail.

[Authentication example](/getting-started/first-command) · [WebSocket protocol specification (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/protocol-ws.md)
