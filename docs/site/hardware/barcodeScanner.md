## Read a barcode

Subscribe before sending the trigger. The command starts the scan and the event carries the decoded data and format. For a specific scanner, use the same [provider suffix](/guides/provider-selection) on the event and both commands.

```ts
const stop = await client.on('barcodeScanner.onScan', (_, data, meta) => {
  console.log(data, meta?.source);
});
await client.execute('barcodeScanner.trigger', {});

// Run this when the user leaves the scanning screen.
await client.execute('barcodeScanner.stop', {});
await stop();
```

[Subscription examples in other SDKs](/getting-started/first-event)
