# Wybór providera

Interfejs, np. `printer`, opisuje wspólny kontrakt. Provider to plugin realizujący kontrakt dla konkretnego sprzętu. Odczytaj w `system.describe` wpis interfejsu i jego listę `providers`. Wybieraj providera, który zgłasza cechę potrzebną danej metodzie.

Jeżeli klient ma użyć domyślnej drukarki, wywołaj `printer.printEscPos`. Jeżeli operator wskazał konkretną drukarkę, dodaj sufiks `@providerId`:

```ts
await client.execute('printer.printEscPos@sunmi.printerx.printer', {
  data: 'SEFMIFNlcnZpY2UK',
});
```

Sufiks nie zmienia uprawnień. Dla zdarzeń `@source` filtruje emitera, np. `barcodeScanner.onScan@sunmi.scanner.inner`. Reaguj na `system.interfaces.changed` lub `system.plugins.changed`, odświeżając listę w aplikacji.

HAL może wykryć kilka implementacji z tym samym `pluginId`, np. wersję wbudowaną i wersję z bundle APK. Wtedy HAL wybiera aktywne źródło logicznego pluginu. `sourceId` w katalogu rozróżnia te kopie. [Zasady wyboru interfejsu](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/interfaces.md) · [Wybór źródła pluginu](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/plugin-sources.md)
