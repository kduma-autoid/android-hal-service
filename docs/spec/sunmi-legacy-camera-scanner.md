# Sunmi: skaner kamerowy (Legacy Camera)

`sunmi.scanner.legacycamera` czyta jeden kod własną aplikacją skanującą Sunmi, otwieraną na pełnym ekranie. Tak
działał `sunmi.scanner.camera`, zanim dostał dekoder bez UI (commit `b53c712b`). Moduł
`plugins/sunmi/sunmiscannersdk/plugin-sunmi-scanner-legacycamera-lib`. Plugin nie jest eksperymentalny. Jest w obu
buildach HAL `sunmi` (`stable` i `development`) oraz w bundlach `plugin-sunmi-sunmiscannersdk-bundle` i
`plugin-sunmi-bundle`.

Sterownik wymaga urządzenia Sunmi, na którym Android zgłasza kamerę (`FEATURE_CAMERA_ANY`) i może uruchomić
aplikację skanującą Sunmi. Na urządzeniu bez kamery HAL pokazuje sterownik w sekcji „Nieobsługiwane na tym
urządzeniu”. Nie można go wybrać ani uruchomić. HAL pomija go przy automatycznym wyborze skanera i na liście
providerów `barcodeScanner` w API.

Po co, skoro jest [`sunmi.scanner.camera`](sunmi-camera-scanner.md): na T2 Mini HAL nie może włączyć światła skanera.
Kamera T2 Mini (`SunmiUsbCamera`, HAL1, tylna, 640×480) nie ma lampy, a światło to osobna dioda
`/sys/class/leds/aw9106_led/brightness`. SELinux pozwala na zapis tylko aplikacjom z podpisem Sunmi; zwykła aplikacja
(`untrusted_app`) dostaje `avc: denied { write }` (sprawdzone 7 grudnia 2026). Aplikacja Sunmi włącza ją sama.

Provider `barcodeScanner` ma priorytet **25**, najniższy ze skanerów: przejmuje ekran. Żeby był domyślny na T2 Mini,
trzeba go wybrać ręcznie albo wyłączyć skanery kamerowe o wyższym priorytecie.

## Aplikacja Sunmi

Plugin uruchamia ją przez `CameraScanner` z SunmiScannerSdk 1.1.12 (`plugin-sunmi-sunmiscannersdk-sdk`). SDK wybiera:

- `com.sunmi.scanner` (ScannerHead) w wersji 4.4.4 lub nowszej: akcja `com.sunmi.scanner.qrscanner`
  (`com.sunmi.entrance.qrscanner`, `singleTask`);
- w przeciwnym razie starą aplikację Sunmi Scanner (`com.sunmi.sunmiqrcodescanner`): akcja `com.summi.scan`.

Obie czytają te same extras. Światło (`IS_OPEN_LIGHT`) obie włączają tak samo, według `Build.MODEL`: `T2MINI` →
`/sys/class/leds/aw9106_led/brightness` (`255`), `D2MINI` → `/sys/class/flash_led/flash-led/flash` (`255`), `T1MINI`
→ `/sys/class/leds/led_cam/brightness` (`1`); na innych modelach latarka Camera2. Dioda miga (ok. 200 ms włączona,
500 ms przerwy). Na T2 Mini (ScannerHead 4.7.1, Sunmi Scanner 1.3.62) zapalała się przy obu akcjach.

Aplikacja gasi diodę, gdy traci ekran. Zabicie jej procesu (`am force-stop`) zostawia diodę zapaloną, a przycisk
Wstecz w jej ekranie nie działa z adb. Dlatego `stop` zamyka ją przez `finishActivity` z aktywności pośredniczącej.

`getStatus.app` wskazuje wykrytą aplikację (`null`, gdy żadnej nie znaleziono). O dostępności skanera informuje
`getStatus.available`, które uwzględnia również markę urządzenia i obecność kamery.

## Otwieranie z tła

Serwis nie może uruchomić aktywności po wynik, więc `trigger` otwiera przezroczystą
`LegacyCameraProxyActivity` (osobne zadanie, bez historii), a ona aplikację Sunmi przez `startActivityForResult`.
Gdy Android nie pozwoli otworzyć okna z tła w ciągu 5 s (Android 10+ bez uprawnienia „Wyświetlanie nad innymi
aplikacjami”), `trigger` kończy się błędem `ui_blocked`.

## Metody

| Metoda | Parametry | Wynik |
|---|---|---|
| `trigger` (też `barcodeScanner.trigger`) | `{}` | `{}` (`{"status":"scanning"}` z interfejsu); jeden kod, potem aplikacja się zamyka |
| `stop` (też `barcodeScanner.stop`) | `{}` | `{}`; zamyka aplikację Sunmi |
| `getStatus` | `{}` | `state` (`IDLE`/`SCANNING`), `available`, `app`, `illumination`, `deviceBeep` |
| `getSymbologies` / `setSymbologies` | `{}` / podzbiór kluczy | `{"EAN13":true,…}`; od następnego skanu, do restartu pluginu |
| `isIllumination` / `setIllumination` | `{}` / `{"enabled":false}` | światło, od następnego skanu, do restartu pluginu |
| `isBeep` / `setBeep` | `{}` / `{"enabled":false}` | dźwięk aplikacji Sunmi, jw. |

Błędy `trigger`: `unavailable` (inna marka urządzenia, brak kamery lub aplikacji Sunmi), `busy` (już otwarta), `ui_blocked`.

Symbologie mają nazwy jak w pozostałych skanerach i odpowiadają extras Sunmi (`EAN13` → `IS_EAN_13_ENABLE`, `ITF` →
`IS_INTERLEAVED_2_OF_5_ENABLE`, `GS1_DATABAR` → `IS_DATABAR_ENABLE` itd.). Domyślnie wyłączone: `CODE11`,
`GS1_DATABAR`, `GS1_DATABAR_EXPANDED`, `MICRO_QR`, `MICRO_PDF417`, `HANXIN`. ISBN zostaje przy ustawieniu aplikacji.
Przyciski ustawień i galerii w aplikacji Sunmi są ukryte, wibracja wyłączona.

Ustawienia pluginu:

- **„Turn on the scan light while reading”** (`illumination`) — domyślnie włączone na D2 Mini, D3 Mini, T1 Mini i
  T2 Mini (`Build.MODEL` bez znaków innych niż litery i cyfry zaczyna się od `D2MINI`, `D3MINI`, `T1MINI` albo
  `T2MINI`).
- **„Beep for each code read”** (`deviceBeep`, domyślnie włączone) — dźwięk odtwarza aplikacja Sunmi.

## Eventy

- `sunmi.scanner.legacycamera.barcode` — `data`, `format`, `rawData` (Base64) i `symbology`, czyli nazwa Sunmi
  (`getSymbolName()` dekodera, np. `EAN-13`). Obok `barcodeScanner.onScan` (bez `symbology`). `format` to nazwa HAL
  odczytana z nazwy Sunmi (wielkość liter, spacje i myślniki pomijane; ISBN → `EAN13`); nieznana to `UNKNOWN`.
  `aimId` nie ma: aplikacja Sunmi go nie podaje.
- `sunmi.scanner.legacycamera.stateChanged` — `{"state":"SCANNING"}` po otwarciu, `{"state":"IDLE","reason":…}` po
  zamknięciu: `read`, `cancelled` (użytkownik zamknął), `stopped` (`stop`), `error`.
- `sunmi.scanner.legacycamera.error` — aplikacja się nie otworzyła.

Poprzednia wersja tego pluginu brała z `CameraScanner.getScannerResult` pierwszy element pary jako treść kodu, a to
nazwa symbologii; ta wersja bierze drugi.
