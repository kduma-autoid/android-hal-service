# Skanery kodów

Interfejs `barcodeScanner` łączy skanery wbudowane, USB i kamerowe. W zależności od urządzenia providerem może być np. `sunmi.scanner.inner`, `sunmi.scanner.ss2222` albo skaner kamerowy. Sprawdź identyfikatory w katalogu danego urządzenia.

```ts
const stop = await client.on('barcodeScanner.onScan', (_, data, meta) => {
  console.log(data, meta?.source);
});
await client.execute('barcodeScanner.trigger', {});
// Gdy skończysz skanowanie:
await client.execute('barcodeScanner.stop', {});
await stop();
```

Odczyt przychodzi jako zdarzenie z danymi kodu i formatem. Aby kierować komendy i nasłuch do jednego skanera, dodaj jego identyfikator po `@` do komendy i do nazwy zdarzenia. [Przykłady subskrypcji w innych SDK](/start/zdarzenie)
