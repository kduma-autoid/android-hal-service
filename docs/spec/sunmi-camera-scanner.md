# Sunmi: skaner kamerowy

`sunmi.scanner.camera` czyta kody kamerą urządzeń Sunmi. Na D3 Mini i T2 Mini kamera jest jedynym skanerem: to
kamera 0, skierowana do klienta („front”), 1280×720, ze stałą ostrością, a jej flesz to światło skanera (albo wskaźnik,
gdzie trzymać kod). Moduł `plugins/sunmi/sunmiscannersdk/plugin-sunmi-scanner-camera-lib`. Plugin jest eksperymentalny:
jest tylko w buildzie `sunmi` `development` i w bundlu `plugin-sunmi-sunmiscannersdk-bundle`; w `stable` jego deskryptor
jest pusty.

Provider `barcodeScanner` ma priorytet **40**, najniższy: kamera czyta wolniej niż głowica skanera.

## Dekoder

Kody dekoduje Sunmi „Camera-Based Barcode Scanner SDK” w wersji 1.5.8
([dokumentacja](https://docs.sunmi.com/en-US/cdixeghjk491/xfafeghjk535), „Method 2”): `libs/sunmiscan-1.5.8.jar`
(pakiet `com.sunmi.camerascan`, jar `V1.3.0`) i `src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libsunmiscan.so`
(`V1.5.8`, zbudowane 2024-08-05, NDK r21, API 21). SDK nie jest w Maven; plik pochodzi z zipa
`libs(sunmi_scanner_sdk_v1.5.8).zip` ze strony dokumentacji. Licencji, klucza ani aktywacji nie ma. Biblioteka
sprawdza `ro.product.brand` i poza Sunmi `isImageScannerReady()` zwraca `false` (plugin zgłasza wtedy `unavailable`).
Jest jedna instancja dekodera i nie jest wielowątkowa, więc dekoduje tylko wątek kamery.

„Method 1” z dokumentacji (Intent `com.sunmi.scanner.qrscanner` do UI ScannerHead) to to, czego używał poprzedni
plugin przez `CameraScanner` z SunmiScannerSdk 1.1.12. Teraz HAL nie pokazuje UI Sunmi.

Wersje `libsunmiscan` na urządzeniach (7 grudnia 2026):

| Skąd | Urządzenie | Wersja |
|---|---|---|
| zip z dokumentacji (w HAL) | — | V1.5.8, 2024-08-05 |
| ScannerHead 4.12.1 | L3 | V1.5.8 (ten sam build) |
| ScannerHead 4.5.22 / 4.7.10 | D3 Mini / FLEX 3 | V1.5.7, 2024-03-20 |
| SunmiNewCit | D3 Mini, FLEX 3 | V1.5.7_CIT, starsze JNI |
| SunmiBaseService 5.2.x | D3 Mini, FLEX 3, L3 | V1.5.2, starsze JNI |

Zaszyfrowane teksty biblioteki (odszyfrowane zrzutem pamięci po załadowaniu) to komunikaty logów, nazwy symbologii,
`ro.product.brand` i właściwość `sunmi_camscanner_debug`; nie ma tam adresów ani kluczy. Biblioteka zna też nazwy
symbologii, których jar nie udostępnia (Industrial 2 of 5, Matrix 2 of 5, China Post, MSI Plessey, UK Plessey), oraz
funkcje JNI `Symbol.getModifierMask`/`getConfigMask`, których jar nie deklaruje.

## Kamera

`Camera2FrameSource` otwiera kamerę tylną, a gdy jej nie ma — pierwszą (na D3 Mini/T2 Mini: 0), z samym `ImageReader`
(bez podglądu) w YUV 1280×720 albo w największym mniejszym rozmiarze. Dekoder dostaje płaszczyznę Y. Autofokus
ciągły, jeśli kamera go ma; przy włączonym świetle `FLASH_MODE_TORCH`. Kamera i światło działają tylko w trakcie sesji;
otwarcie zajmuje ok. 0,8 s. Pusta klatka dekoduje się ok. 37 ms, klatka z kodem 75–90 ms (D3 Mini).

Android daje kamerę tylko aplikacji z widocznym oknem albo z foreground service typu `camera` uruchomionym na
pierwszym planie. HAL ma usługę typu `connectedDevice` (start przy boot), a bundle to zwykły bound service. Gdy kamera
odmówi (`camera_disabled`) albo brak uprawnienia `CAMERA` (`permission_denied`), plugin otwiera
`CameraScanActivity` — przezroczyste okno 1×1, które nie bierze dotyku ani fokusu — i próbuje drugi raz. Okno prosi
też o uprawnienie `CAMERA`, jeśli go nie ma (wtedy przyjmuje dotyk do czasu odpowiedzi). Zostaje otwarte do końca
sesji; aplikacja pod nim jest w tym czasie wstrzymana (`onPause`). `getStatus.cameraWindow` mówi, czy okno jest otwarte.

## Sesje

- `trigger`: czyta jeden kod, bez limitu czasu; po kodzie sesja kończy się sama (`stateChanged` → `IDLE`), kamera
  i światło gasną. `stop` kończy wcześniej.
- `startContinuous`: czyta do `stop`. Ten sam kod (symbologia i bajty) nie wraca, dopóki jest w kadrze i przez 1 s po
  zniknięciu.
- `trigger`/`startContinuous` wracają, gdy kamera już działa (do 8 s, potem `command_timeout`). Start w trakcie sesji
  to `busy`; `stop` przed startem kamery kończy start błędem `cancelled`.
- Stany: `IDLE`, `STARTING`, `SCANNING`.

Ustawienia pluginu:

- **„Turn on the scan light while reading”** (`illumination`, domyślnie włączone) — światło w trakcie odczytu. Na czas
  działania pluginu zmienia je też `setIllumination`. Działa od następnej sesji.
- **„Beep for each code read”** (`deviceBeep`, domyślnie włączone) — dźwięk z `plugins/common/scan-feedback-lib`.

## Metody

Natywne nazwy mają prefiks `sunmi.scanner.camera.`. Parametry to obiekty JSON; nieznany klucz to `bad_request`.

| Metoda | Parametry | Wynik |
|---|---|---|
| `trigger` | `{}` | `{}` (z interfejsu `{"status":"scanning"}`), potem jeden wynik |
| `stop` | `{}` | `{}`; w bezczynności od razu |
| `startContinuous` | `{}` | `{}`, kolejne wyniki |
| `getStatus` | `{}` | `state`, `available`, `session` (`NONE`/`SINGLE`/`CONTINUOUS`), `illumination`, `deviceBeep`, `cameraWindow` |
| `getDeviceInfo` | `{}` | `decoderVersion` (`null` przed pierwszym odczytem), `cameraId`, `facing`, `width`, `height`, `flash` |
| `getSymbologies` / `setSymbologies` | `{}` / podzbiór kluczy | `{"EAN13":true,…}` |
| `getSymbologyOptions` / `setSymbologyOptions` | `{}` / podzbiór | opcje poniżej |
| `isIllumination` / `setIllumination` | `{}` / `{"enabled":false}` | światło przy odczycie |
| `isBeep` / `setBeep` | `{}` / `{"enabled":false}` | dźwięk przy kodzie, do restartu pluginu |
| `beep` | `{}`, `{"kind":"ok"}` lub `{"kind":"error"}` | dźwięk z urządzenia |

Ustawienia dekodera trzyma HAL i zapisuje je do dekodera przy jego utworzeniu (pierwszy odczyt) i przy każdej zmianie,
także w trakcie sesji; obowiązują do zatrzymania HAL-a.

Symbologie (fabrycznie jak w dokumentacji Sunmi; wyłączone: `ITF`, `CODE11`, `GS1_DATABAR_LIMITED`, `MICRO_PDF417`,
`HANXIN`): `EAN13`, `EAN8`, `UPC_A`, `UPC_E`, `CODE128`, `CODE39`, `CODE93`, `ITF`, `CODABAR`, `CODE11`, `GS1_DATABAR`,
`GS1_DATABAR_EXPANDED`, `GS1_DATABAR_LIMITED` (nieudokumentowana), `QR_CODE`, `MICRO_QR`, `DATA_MATRIX`, `PDF417`,
`MICRO_PDF417`, `AZTEC`, `HANXIN`.

Opcje (wartość fabryczna pierwsza):

| Symbologia | Opcja | Wartości | Dekoder |
|---|---|---|---|
| `EAN13` | `isbn` | `off`, `isbn10`, `isbn13` | `ISBN10`/`ISBN13` `ENABLE` (nigdy oba naraz) |
| `QR_CODE`, `MICRO_QR`, `DATA_MATRIX`, `AZTEC`, `HANXIN` | `inverse` | `auto`, `normal`, `inverseOnly` | `ENABLE_INVERSE` 2/0/1 |

Dekoder nie ma opcji cyfr kontrolnych, dodatków EAN, długości ani ISSN (ISSN jest w opisie SDK, ale nie ma stałej).
Kilka kodów w jednej klatce (`ENABLE_MULTILESYMS`) jest wyłączone; w trybie ciągłym kolejne kody przychodzą z kolejnych
klatek. Gdy w kadrze są naraz dwa kody, dekoder co klatkę zwraca jeden z nich, więc każdy potrafi zniknąć na dłużej niż
1 s i wrócić jako nowy odczyt (na D3 Mini EAN-13 i QR z ekranu L3 wracały co 1–4 s; jeden kod w kadrze — raz).
Włączenie `ENABLE_MULTILESYMS` było gorsze: QR przestał się czytać, a EAN-13 dalej wracał.

## Zdarzenia

`sunmi.scanner.camera.barcode` i `barcodeScanner.onScan`: `data` (UTF-8), `format`, `rawData` (Base64), `aimId`.
Dekoder podaje tylko symbologię, bez identyfikatora AIM i modyfikatora, więc `aimId` wynika z symbologii: `]E0` EAN-13,
UPC-A, UPC-E; `]E4` EAN-8; `]X0` ISBN (format `EAN13`); `]C0` Code 128; `]A0` Code 39; `]G0` Code 93; `]I0` ITF;
`]F0` Codabar; `]H0` Code 11; `]e0` DataBar; `]Q1` QR i Micro QR; `]d1` Data Matrix; `]L0` PDF417 i MicroPDF417; `]z0`
Aztec; `]h0` Han Xin. GS1-128 nie da się odróżnić od Code 128.

Do tego `sunmi.scanner.camera.stateChanged {state}` i `sunmi.scanner.camera.error {code, message}`, gdy kamera padnie
w trakcie sesji (`camera_in_use`, `camera_error`, `camera_disabled`).

## Zmiany wobec poprzedniej wersji

Poprzedni plugin otwierał UI Sunmi (Metoda 1) i miał metody `configure`/`getConfig` z kluczami extras Intentu oraz event
`sunmi.scanner.camera.cancelled`. Zostały usunięte; plugin nie zależy już od `plugin-sunmi-sunmiscannersdk-sdk`.
