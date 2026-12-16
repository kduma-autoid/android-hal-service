# Komendy i zdarzenia

Komenda zwraca odpowiedź na konkretne wywołanie. Zdarzenie przychodzi asynchronicznie po założeniu subskrypcji. Na przykład `barcodeScanner.trigger` uruchamia skanowanie, a odczyt kodu przychodzi później jako `barcodeScanner.onScan`.

1. Odczytaj `system.describe` i sprawdź nazwę metody, parametry, uprawnienia oraz dostępnego providera.
2. Zasubskrybuj zdarzenie przed wysłaniem komendy, która może je wywołać.
3. Obsłuż wynik komendy i zdarzenie osobno. Zakończ subskrypcję wraz z ekranem lub zadaniem, które jej potrzebuje.

## Wzorce zdarzeń

`barcodeScanner.onScan` słucha konkretnego zdarzenia. `barcodeScanner.*` obejmuje prefiks, a `barcodeScanner.onScan@sunmi.scanner.inner` ogranicza źródło. `*` wymaga uprawnienia `*`. Zdarzenia systemowe dotyczące katalogu są dostępne dla każdego ważnego tokenu.

Dane zdarzenia i identyfikator źródła są osobnymi wartościami. W TypeScript źródło znajdziesz w `meta?.source`, w Kotlinie i Javie na `HalEvent`, a w WebSocket w polu `source` ramki.

[Kody błędów i ich znaczenie](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/error-codes.md)
