# Newland NS021 USB

`newland.scanner.ns021` obsługuje jeden ręczny skaner **Newland NS021** (Sunmi, VID `324F`) podłączony po USB, przez
Android USB Host API (minSdk 24). Moduł `plugins/newland/plugin-newland-scanner-ns021-lib` dostarcza AAR; HAL Sunmi ma
go wbudowanego, inne buildy dostają go z osobnego APK `plugin-newland-bundle` (Service `NewlandNs021ScannerService`),
który zastępuje kopię wbudowaną, gdy jest zainstalowany. Protokół komend Newland (ramki, składanie odpowiedzi, kontroler
sesji, tabela ustawień, zapis stanu) dzieli z CEM200 przez `plugins/newland/newland-nls-lib`; składanie raportów HID,
AIM i cykl życia USB są w `plugins/common/usb-scanner-lib`.

Urządzenie, tryby USB, komendy i różnice wobec CEM200 opisuje specyfikacja referencyjna
[`newland-ns021-protocol.md`](newland-ns021-protocol.md) ze zrzutem [`newland-ns021-params.tsv`](newland-ns021-params.tsv).

Provider `barcodeScanner` ma priorytet **104**: za SS2222 (110) i CEM200 (105), przed skanerem wbudowanym (100), więc
ogólne `barcodeScanner.*` trafia do NS021 tylko wtedy, gdy wyższych nie ma; metody natywne zawsze. Obsługiwany jest
**jeden** skaner naraz (kilka: kduma-autoid/android-hal-service#54).

## Dwa tryby USB

Fabrycznie NS021 jest klawiaturą USB (`324F:0041`) bez kanału komend. Pełną kontrolę daje dopiero tryb **HID POS**
(`324F:0043`), włączany kodami konfiguracyjnymi, które HAL Service pokazuje na ekranie (niżej). Plugin obsługuje oba;
`getStatus.mode` mówi, który jest otwarty (`HID_POS`, `KEYBOARD`, `null` bez skanera).

### HID POS (`0043`)

1. Przejmuje jedyny interfejs (IN `81`, OUT `02`, 64 B).
2. `QRYSYS`: model musi być `NS021`, inaczej `unexpected_model`.
3. Ustawia tymczasowo (`#`) AIM (`AIDENA1`), sesję bez limitu (`ORTSET0`) i, przy beepie z urządzenia, cichy skaner
   (`GRBENA0`); na koniec `SCNTRG0`. Trybu skanowania (`SCNMOD`) nie zmienia: skaner jest ręczny i wraca do swojego trybu
   (w podstawce model V1.2 i nowsze same przechodzą w Sense).
4. Między sesjami: przy wyłączonym `disableWhenIdle` skaner czyta jak bez HAL-a (spust, podstawka), każdy kod jest
   zdarzeniem; przy włączonym `SCNENA0` blokuje odczyt, także spust.

Wartości sprzed zmian HAL czyta z flasha (`@KEY*`), nie z pamięci podręcznej: zapisy `#` nie zmieniają flasha, więc po
zabiciu HAL-a nic nie trzeba odtwarzać z markerów (stan jest jednak zapisywany w SharedPreferences
`newland_ns021_snapshot` jak w CEM200). Zamknięcie przywraca te wartości. HAL nigdy nie wysyła `@` (zapisu do flasha)
ani `INTERF`.

Nieudane połączenie jest ponawiane po 1 s, 2 s … do 30 s; komenda bez odpowiedzi przez 1,5 s kończy się
`command_timeout` i nowym połączeniem.

### Klawiatura (`0041`) — tryb ograniczony

Plugin przejmuje interfejs klawiatury (jądro go odpina, więc znaki nie trafiają do aplikacji) i składa kody z raportów
boot keyboard (układ US i mapowanie klawiszy funkcyjnych skanera, linia kończy się CR; bez CR kod kończy 300 ms ciszy).
Nie korzysta z filtra klawiatury (usługi dostępności).

Skaner jest wtedy „głupim urządzeniem”: HAL tylko odbiera kody, nie zgaduje AIM ani formatu (`format` `UNKNOWN`,
`aimId` brak, treść dokładnie taka, jak ją wpisał skaner), nie beepa za skaner, a metody wysyłające coś do skanera kończą
się `keyboard_mode`. Tak jest niezależnie od tego, czy skaner przełączył HAL, czy podłączono nowy: po przełączeniu
kodem interfejsu skaner nie restartuje się, więc tymczasowe ustawienia HAL-a (AIM, cichy beep) zostają w nim do
odłączenia zasilania, i to też widać w kodach.

W trybie klawiatury plugin zgłasza powiadomienie (`PluginNotice`, poziom `WARNING`, „The NS021 is in USB keyboard
mode”) z kodami Enter setup i USB HID POS; HAL Service pokazuje je w „Wymaga uwagi”, na liście sprzętu i w szczegółach
pluginu.

## Kody konfiguracyjne

`getSetupCodes()` zwraca kody Code 128 z FNC3 (Reader Initialisation), bez którego skaner traktuje treść jak zwykły kod.
HAL Service pokazuje je w zakładce „Kody konfiguracyjne” pluginu; dotknięcie otwiera kod na pełnym ekranie (jasność
maksymalna, moduł do ok. 0,5 mm według fizycznego dpi ekranu).

| Grupa | Kod | Treść |
|---|---|---|
| Setup mode | Enter setup | `@SETUPE1` — najpierw |
| Setup mode | Exit setup | `@SETUPE0` — zapisuje i kończy; po kodzie interfejsu opcjonalny |
| USB interface | USB HID POS (for HAL) | `@INTERF5` |
| USB interface | USB keyboard (factory) | `@INTERF3` |

Kod interfejsu przełącza skaner **od razu** (USB podłącza się ponownie w ok. 0,5–1 s) i zapisuje wybór na stałe.
Zgodę na USB Android pyta osobno dla `0041` i `0043`; z zaznaczonym „Zawsze otwieraj” kolejne przełączenia jej nie wymagają.

## Ustawienia pluginu

- **„Disable the scanner between scans”** (`disableWhenIdle`, domyślnie **wyłączone**, odwrotnie niż w SS2222 i CEM200:
  skaner jest ręczny i ma czytać spustem): włączone = odczyt tylko w `trigger` / `startContinuous` (`SCNENA`). Tylko HID POS.
- **„Beep from the device's speaker”** (`deviceBeep`, domyślnie włączone): dźwięk z `plugins/common/scan-feedback-lib`,
  skaner milczy (`GRBENA0`). Skaner w trybie klawiatury zawsze beepa sam.

## Sesje

- `trigger`: `SCNENA1`, tryb Level (`SCNMOD0`), `SCNTRG1`; jeden kod, bez limitu czasu, potem `IDLE`. `stop` wysyła `SCNTRG0`.
- `startContinuous`: `SCNENA1`, `RRDENA1`, `SCNMOD3`; `stop` przywraca tryb skanowania sprzed sesji (z flasha).
- Po sesji stan „między sesjami” jak wyżej. Kolejny start aktywnej sesji to `busy`, zmiana ustawień w trakcie — `invalid_state`.

## Metody

Natywne nazwy mają prefiks `newland.scanner.ns021.`. Parametry to obiekty JSON. Jak w CEM200 (`trigger`, `stop`,
`startContinuous`, `getDeviceInfo`, `get/setSymbologies`, `get/setSymbologyOptions`, `isBeep`, `setBeep`, `beep`), z różnicami:

| Metoda | Różnica |
|---|---|
| `getStatus` | dodatkowo `mode` i `disableWhenIdle`, bez `continuous`; w trybie klawiatury `device` ma tylko `model` i `serialNumber` |
| `beep` | zawsze z głośnika urządzenia: NS021 nie zna `BEEPON` (ENQ) |
| pozostałe | w trybie klawiatury błąd `keyboard_mode`; nie dotyczy `beep` ani, przy beepie z urządzenia, `isBeep`/`setBeep` (nie wysyłają nic do skanera) |

Symbologie i opcje jak w CEM200 bez `MICRO_QR` i bez `EAN8.requireAddOn` (firmware odrzuca `MQRENA`, `EA8REQ`). Wartości
fabryczne z TSV różnią się: włączone UPC-E, Data Matrix, PDF417, Aztec; wyłączone Code 93, ITF, GS1 DataBar;
`UPC_A.preamble` fabrycznie `country`, `isbnFormat` `isbn13`.

## Zdarzenia

`newland.scanner.ns021.barcode` i `barcodeScanner.onScan` (`data`, `format`, `rawData`, `aimId` jak w CEM200; w trybie
klawiatury `format` `UNKNOWN` i bez `aimId`), `newland.scanner.ns021.stateChanged {state, mode}` oraz
`newland.scanner.ns021.error {code, message}`.

## Filtr klawiatury

Plugin nie rejestruje reguły filtra: w HID POS skaner nie jest klawiaturą, a w trybie klawiatury HAL przejmuje
urządzenie sam. Zanim HAL je otworzy (i gdy HAL nie działa), skaner w trybie klawiatury pisze do aplikacji.

Sprawdzone na FLEX 3 (16 grudnia 2026), ND10217500948 (V1.2) w podstawce, przez API HAL-a: odczyt spustem,
`trigger`, `startContinuous`/`stop`, `disableWhenIdle` (spust i podstawka nic nie czytają, `trigger` czyta raz),
zmiana symbologii, przełączanie trybów kodami z ekranu HAL Service w obie strony, odczyt w trybie klawiatury
i powiadomienie.
