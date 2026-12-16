# NFC

Plugin `sunmi.nfc` obsługuje wykrywanie modułów NFC na zgodnych urządzeniach Sunmi, wybór czytnika i ustawienia znacznika na ekranie. Katalog pozwala sprawdzić, czy plugin jest dostępny. Token potrzebuje uprawnienia `sunmi.nfc`.

```ts
const modules = await client.execute('sunmi.nfc.getModules', {});
console.log(modules);

const stop = await client.on('sunmi.nfc.modulesChanged', (_, snapshot) => {
  console.log(snapshot);
});
// Po zakończeniu nasłuchu:
await stop();
```

`getModules` i `modulesChanged` zwracają pełny stan modułów, w tym wybrany czytnik. Jeśli urządzenie podaje położenie wbudowanej anteny, `location.rect` używa pikseli wyświetlacza dla bieżącego obrotu. Przy braku pozycji sprawdź `locationUnavailableReason`.

`sunmi.nfc.switchModule` przyjmuje identyfikator `sn` z katalogu modułów. `sunmi.nfc.setWatermarkAlpha` przyjmuje `alpha` w zakresie 0–100. [Kontrakt Sunmi NFC](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/sunmi-nfc.md)
