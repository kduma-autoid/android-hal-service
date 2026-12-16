# Barcode scanners

The `barcodeScanner` interface supports built-in, USB, and camera-based scanners. Depending on the device, the provider might be `sunmi.scanner.inner`, `sunmi.scanner.ss2222`, or a camera scanner. Check the catalog for the provider IDs available on your device.

```ts
const stop = await client.on('barcodeScanner.onScan', (_, data, meta) => {
  console.log(data, meta?.source);
});
await client.execute('barcodeScanner.trigger', {});
// When you finish scanning
await client.execute('barcodeScanner.stop', {});
await stop();
```

The scan event contains the decoded data and its format. To run commands on one scanner and listen only to that scanner, append its ID after `@` on both the command and the event name.

[Subscription examples in other SDKs](/getting-started/first-event)
