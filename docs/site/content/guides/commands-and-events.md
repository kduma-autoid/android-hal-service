# Commands and events

A command returns a response to a specific request. An event arrives asynchronously after you subscribe. For example, `barcodeScanner.trigger` starts a scan, and `barcodeScanner.onScan` delivers the decoded barcode later.

1. Call `system.describe` and check the command name, parameters, permissions, and available providers.
2. Subscribe before you send a command that may emit the event.
3. Handle the command response and the event separately. End the subscription when the screen or task that owns it closes.

## Event patterns

`barcodeScanner.onScan` matches one event. `barcodeScanner.*` matches the prefix, and `barcodeScanner.onScan@sunmi.scanner.inner` selects a specific source. Subscribing to `*` requires the `*` permission. System catalog events are available to any valid token.

Event data and its source are separate values. In TypeScript, read `meta?.source`. In Kotlin and Java, read it from `HalEvent`. In WebSocket, read the frame's `source` field.

[Error codes (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/error-codes.md)
