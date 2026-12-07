# Newland CEM200 USB

`newland.scanner.cem200` obsługuje jeden skaner **Newland NLS-CEM200-SM** (Sunmi sprzedaje go jako „CPad Price Checker”)
w jego fabrycznym trybie USB `1EAB:1D22` (klawiatura + HID POS), przez Android USB Host API (minSdk 24). Moduł
`plugins/newland/plugin-newland-scanner-cem200-lib` dostarcza AAR; HAL Sunmi ma go wbudowanego, inne buildy dostają go
z osobnego APK `plugin-newland-bundle` (`dev.duma.android.hal.plugins.newland`, Service `NewlandCem200ScannerService`),
który zastępuje kopię wbudowaną, gdy jest zainstalowany. Części wspólne ze skanerem SS2222 (składanie raportów HID,
tabela AIM, opcje, parametry JSON, cykl życia USB) są w `plugins/common/usb-scanner-lib`.

Urządzenie, protokół komend, raporty i wszystkie parametry opisuje specyfikacja referencyjna
[`newland-cem200-protocol.md`](newland-cem200-protocol.md) ze zrzutem [`newland-cem200-params.tsv`](newland-cem200-params.tsv).

Provider `barcodeScanner` ma priorytet **105**: za SS2222 (110), przed skanerem wbudowanym (100). Dostępność jest
zgłaszana po otwarciu i przygotowaniu skanera. Dwa podłączone CEM200 to błąd `ambiguous_device` (otwarty jest wtedy oddawany).

## Połączenie

HAL nie zmienia trybu USB skanera i nie wymaga skanowania kodów konfiguracyjnych:

1. przejmuje tylko interfejs HID POS (IF1); IF0 zostaje klawiaturą Androida;
2. odczytuje raport funkcji `FE`, ustawia `FE 01` (komendy działają, kody idą raportami, klawiatura milknie) i sprawdza,
   że się ustawił;
3. `QRYSYS`: model musi zaczynać się od `NLS-CEM200`, inaczej `unexpected_model`;
4. odczytuje zakończenie kodu (`TSU`), które potem obcina z każdego kodu;
5. ustawia tymczasowo AIM (`AIDENA1`), tryb Level (`SCNMOD0`, skaner czyta tylko na żądanie), sesję bez limitu
   (`ORTSET0`) i, przy beepie z urządzenia, cichy skaner (`GRBENA0`); na koniec `SCNTRG0`, bo świeżo zasilony skaner ignoruje pierwsze `SCNTRG1`.

Wszystkie zapisy są tymczasowe (`#`). Przed pierwszą zmianą każdego ustawienia HAL zapisuje jego dotychczasową wartość
w SharedPreferences. Zamknięcie przywraca te wartości i ustawia `FE 00`, więc skaner znów pisze jako klawiatura.
Skaner zastany z `FE 01` zostawiła sesja, która nie posprzątała (zabity HAL): HAL od razu przywraca zapisane wartości,
a dla ustawień bez zapisu bierze fabryczne (`&`). Odłączenie zasilania samo kasuje `FE` i wszystkie zapisy `#`.

Nieudane połączenie (np. interfejs trzymany jeszcze przez poprzedni proces) jest ponawiane po 1 s, 2 s … do 30 s.
Komenda bez odpowiedzi przez 1,5 s kończy się `command_timeout`; połączenie jest wtedy zamykane i nawiązywane od nowa.

## Sesje

- `trigger`: `SCNTRG1` w trybie Level; skaner czyta jeden kod, bez limitu czasu, potem sesja kończy się sama
  (`stateChanged` → `IDLE`). `stop` wysyła `SCNTRG0`.
- `startContinuous`: tryb Continuous (`SCNMOD3`) z włączonym `RRDENA1` (fabrycznie: ten sam kod nie wraca przez 300 ms,
  licznik odnawia się, dopóki kod jest w kadrze), więc każdy pokazany kod jest czytany raz; `stop` wraca do Level.
  Fabryczny tryb Sense (`SCNMOD2`) nie zauważa kodów na ekranie: rolling QR nie dał w nim ani jednego odczytu,
  w Continuous wszystkie klatki (ok. 5 kodów/s).
- Kolejny start aktywnej sesji zwraca `busy`; zmiana ustawień w trakcie sesji — `invalid_state`.

Ustawienia pluginu jak w SS2222: **„Disable the scanner between scans”** (`disableWhenIdle`, domyślnie włączone; wyłączone
= odczyt ciągły w tle, każdy kod jako zdarzenie) i **„Beep from the device's speaker”** (`deviceBeep`, domyślnie
włączone; dźwięk z `plugins/common/scan-feedback-lib`, skaner milczy; zmiana skanera działa od razu, a przy następnym
połączeniu także jego wyciszenie). Trybu USB do wyboru nie ma.

## Metody

Natywne nazwy mają prefiks `newland.scanner.cem200.`. Wszystkie parametry są obiektami JSON.

| Metoda | Parametry | Wynik |
|---|---|---|
| `trigger` | `{}` | `{}` po potwierdzeniu, potem jeden wynik |
| `stop` | `{}` | `{}`; w bezczynności od razu |
| `startContinuous` | `{}` | `{}`, kolejne wyniki |
| `getStatus` | `{}` | `state`, `available`, `keyboardFilterEnabled`, `continuous`, `deviceBeep`, `device` (jak `getDeviceInfo`; `null` bez skanera) |
| `getDeviceInfo` | `{}` | `model`, `serialNumber`, `hardwareVersion`, `firmwareVersion`, `decoderVersion` |
| `getSymbologies` / `setSymbologies` | `{}` / podzbiór kluczy | `{"EAN13":true,…}`; nieznana wartość to `null` |
| `getSymbologyOptions` / `setSymbologyOptions` | `{}` / podzbiór | opcje poniżej |
| `isBeep` / `setBeep` | `{}` / `{"enabled":false}` | jak w SS2222 |
| `beep` | `{}`, `{"kind":"ok"}` lub `{"kind":"error"}` | z urządzenia albo `BEEPON` skanera |

`barcodeScanner.trigger` zwraca `{"status":"scanning"}`, natywne `trigger` — `{}`. Metod diagnostycznych (surowe komendy)
nie ma: HAL zapisuje tylko ustawienia z tabeli `Cem200Settings` i nigdy `@`, `FACDEF`/`CUS…`, `ALL…` ani `INTERF`.

Symbologie: `EAN13`, `EAN8`, `UPC_A`, `UPC_E`, `CODE128`, `GS1_128`, `CODE39`, `CODE93`, `ITF`, `CODABAR`, `CODE11`,
`GS1_DATABAR`, `QR_CODE`, `MICRO_QR`, `DATA_MATRIX`, `PDF417`, `AZTEC` (fabrycznie włączone jak w TSV).

Opcje (wartość fabryczna pierwsza):

| Symbologia | Opcja | Wartości | Parametr |
|---|---|---|---|
| `EAN13` | `transmitCheckDigit` | `true`, `false` | `E13CHK` (2/1) |
| `EAN13` | `addOn2`, `addOn5`, `requireAddOn` | `false`, `true` | `E13AD2`, `E13AD5`, `E13REQ` |
| `EAN13` | `convertToIssn`, `convertToIsbn` | **`true`**, `false` | `ISSENA`, `ISBENA` |
| `EAN13` | `isbnFormat` | `isbn10`, `isbn13` | `ISBT10` |
| `EAN8` | `transmitCheckDigit` | `true`, `false` | `EA8CHK` |
| `EAN8` | `addOn2`, `addOn5`, `requireAddOn`, `convertToEan13` | `false`, `true` | `EA8AD2`, `EA8AD5`, `EA8REQ`, `EA8EXP` |
| `UPC_A`, `UPC_E` | `preamble` | `system`, `none`, `country` | `UPAPRE`, `UPEPRE` |
| `UPC_A`, `UPC_E` | `transmitCheckDigit` | `true`, `false` | `UPACHK`, `UPECHK` |
| `CODE39` | `checkDigit` | `none`, `verify`, `verifyAndTransmit` | `C39CHK` |
| `CODE39` | `transmitStartStop`, `fullAscii` | `false`, `true` | `C39TSC`, `C39ASC` |
| `ITF`, `CODABAR` | `checkDigit` | `none`, `verify`, `verifyAndTransmit` | `I25CHK`, `CBACHK` |
| `CODABAR` | `transmitStartStop` | `false`, `true` | `CBATSC` |
| `CODE11` | `transmitCheckDigit` | `true`, `false` | `C11TCK` |

Różnice wobec SS2222: Code 39, ITF i Codabar mają jedną opcję `checkDigit`, bo skaner trzyma to w jednym parametrze;
ISSN i ISBN są włączone fabrycznie (ISBN-10 psuje kody 979, jak w SS2222); dodatki EAN czytają się pewnie tylko
z `requireAddOn`, bez niego skaner zwykle przysyła sam kod; dodatków UPC i konwersji UPC-E na UPC-A nie ma
(firmware nie zna `UPEEXP`). Opcje Code 39, ITF, Codabar i Code 11 nie były sprawdzane na kodach.

## Zdarzenia

`newland.scanner.cem200.barcode` i `barcodeScanner.onScan`: `data` (UTF-8), `format`, `rawData` (Base64, bez AIM
i zakończenia), `aimId`. `format` wynika z AIM: `]E0` 13 cyfr to `EAN13`, 10–12 `UPC_A` (12 to `EAN13`, gdy HAL wyłączył
jego cyfrę kontrolną), 6–9 `UPC_E`; `]E3` EAN-13 z dodatkiem; `]E4` EAN-8 (także z dodatkiem); `]X0` ISSN/ISBN — `EAN13`.
Do tego `newland.scanner.cem200.stateChanged {state}` (`DISCONNECTED`, `WAITING_FOR_PERMISSION`, `CONNECTING`, `IDLE`,
`SCANNING`, `ERROR`) i `newland.scanner.cem200.error {code, message}`.

## Filtr klawiatury i awaria

Plugin rejestruje regułę filtra klawiatury `1EAB:1D22`: zanim HAL otworzy skaner i gdy HAL nie działa, skaner pisze jako
klawiatura. Gdy HAL zostanie zabity, skaner zostaje z `FE 01` i milczy (także jako klawiatura), aż HAL połączy się
ponownie albo skaner zostanie przepięty.

Sprawdzone na FLEX 3 (2 grudnia 2026) przez API HAL-a: `trigger` natywny i z interfejsu, `stop`, odczyt ciągły, odczyt
i zmiana opcji, formaty EAN-13 (z cyfrą kontrolną i bez), ISSN i Code 128, oddanie skanera po zatrzymaniu HAL-a
(klawiatura pisze pełne kody bez AIM), ponowne przejęcie po restarcie HAL-a i po zabiciu procesu bundle'a.
