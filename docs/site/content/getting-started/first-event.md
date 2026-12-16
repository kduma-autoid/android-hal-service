# First event

Subscribe to `barcodeScanner.onScan` before you start scanning. [Request a token](/getting-started/first-command) and check the catalog for the `barcodeScanner` interface. Scans can come from a built-in scanner, a USB scanner, or a camera.

::: code-group

```ts [TypeScript]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// When you finish listening
await stop();
```

```ts [Expo]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// When the screen unmounts
await stop();
```

```ts [Capacitor]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// When the view closes
await stop();
```

```kotlin [Kotlin]
val scans = scope.launch {
    client.events("barcodeScanner.onScan").collect { event ->
        println("${event.source}: ${event.data}")
    }
}

// When you finish listening
scans.cancel()
```

```java [Java]
var scans = client.on(
    "barcodeScanner.onScan",
    event -> System.out.println(event.getSource() + ": " + event.getData()),
    error -> System.err.println(error.getMessage())
);

// When you finish listening
scans.close();
```

```jsonl [WebSocket]
{"id":"4","type":"subscribe","events":["barcodeScanner.onScan"]}
{"id":"4","type":"response","result":{}}
{"type":"event","event":"barcodeScanner.onScan","source":"sunmi.scanner.inner","data":{"data":"5901234123457","format":"EAN13"}}
```

:::

In the Kotlin example, `scope` belongs to the subscription owner. You can use `lifecycleScope` for a screen. Run the cleanup after you finish scanning. With a direct WebSocket connection, send an `unsubscribe` frame with the same event pattern.

You can start a scan over HTTP. Use WebSocket or the native Binder client to receive the result. [Compare transports](/guides/transport-selection).
