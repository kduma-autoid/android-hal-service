# Provider selection

An interface such as `printer` defines a shared contract. A provider is a plugin that implements it for specific hardware. Look up the interface's `providers` in `system.describe` and choose one that advertises the feature your command needs.

To use the default printer, call `printer.printEscPos`. If the operator selects a specific printer, append `@providerId` to the method.

```ts
await client.execute('printer.printEscPos@sunmi.printerx.printer', {
  data: 'SEFMIFNlcnZpY2UK',
});
```

The same permission applies with the suffix. For events, `@source` filters the emitter. For example, `barcodeScanner.onScan@sunmi.scanner.inner` listens to the built-in scanner with that provider ID. Refresh your app's provider list when you receive `system.interfaces.changed` or `system.plugins.changed`.

HAL may discover multiple implementations with the same `pluginId`, such as a built-in copy and one from a bundle APK. It selects an active implementation for the logical plugin. In the catalog, `sourceId` distinguishes those copies.

[Interface selection rules (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/interfaces.md) · [Plugin source selection (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/plugin-sources.md)
