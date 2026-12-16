# Pierwsze zdarzenie

Zasubskrybuj `barcodeScanner.onScan` przed uruchomieniem skanowania. Użyj klienta po [pobraniu tokenu](/start/komenda) i sprawdź w katalogu, czy dostępny jest interfejs `barcodeScanner`. Odczyt pochodzi z wybranego providera skanera, np. skanera wbudowanego, USB lub kamery.

::: code-group

```ts [TypeScript]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// Po zakończeniu nasłuchu:
await stop();
```

```ts [Expo]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// Przy odmontowaniu ekranu:
await stop();
```

```ts [Capacitor]
const stop = await client.on('barcodeScanner.onScan', (name, data, meta) => {
  console.log(name, data, meta?.source);
});

// Przy zamknięciu widoku:
await stop();
```

```kotlin [Kotlin]
val scans = scope.launch {
    client.events("barcodeScanner.onScan").collect { event ->
        println("${event.source}: ${event.data}")
    }
}

// Po zakończeniu nasłuchu:
scans.cancel()
```

```java [Java]
var scans = client.on(
    "barcodeScanner.onScan",
    event -> System.out.println(event.getSource() + ": " + event.getData()),
    error -> System.err.println(error.getMessage())
);

// Po zakończeniu nasłuchu:
scans.close();
```

```jsonl [WebSocket]
{"id":"4","type":"subscribe","events":["barcodeScanner.onScan"]}
{"id":"4","type":"response","result":{}}
{"type":"event","event":"barcodeScanner.onScan","source":"sunmi.scanner.inner","data":{"data":"5901234123457","format":"EAN13"}}
```

:::

W przykładzie Kotlin `scope` jest zakresem korutyn właściciela subskrypcji, np. `lifecycleScope`. Komentarze o sprzątaniu oznaczają osobny etap po zakończeniu skanowania. W surowym WebSocket do zakończenia nasłuchu służy ramka `unsubscribe` z tym samym wzorcem.

Przez sam HTTP możesz wysłać komendę skanowania. Do odbioru wyniku użyj WebSocket lub natywnego klienta Binder. [Porównaj transporty](/poradniki/transport).
