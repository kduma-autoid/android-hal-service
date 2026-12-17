# Sunmi: skaner kamerowy

`sunmi.scanner.camera` czyta kody kamerą urządzeń Sunmi. Na D3 Mini i T2 Mini kamera jest jedynym skanerem. Na D3 Mini
to kamera 0, skierowana do klienta („front”), 1280×720, ze stałą ostrością, a jej flesz to światło skanera (albo
wskaźnik, gdzie trzymać kod). Na T2 Mini to kamera USB (`SunmiUsbCamera`, HAL1, „back”, 640×480) bez lampy: światło
skanera to dioda, której HAL nie może włączyć (SELinux), więc ten plugin czyta tam bez światła; ze światłem czyta
[`sunmi.scanner.legacycamera`](sunmi-legacy-camera-scanner.md). Moduł `plugins/sunmi/sunmiscannersdk/plugin-sunmi-scanner-camera-lib`. Plugin nie jest
eksperymentalny (nie trzeba go włączać ani mieć dostępu experimental). Jest w obu buildach HAL `sunmi`
(`stable` i `development`) oraz w bundlach `plugin-sunmi-sunmiscannersdk-bundle` i `plugin-sunmi-bundle`.
Kamera, dostęp w tle, podgląd, sesje i cały plugin są we wspólnej bibliotece `plugins/common/camera-scanner-lib`,
z której korzystają też skanery kamerowe na każde urządzenie, [ML Kit i zxing-cpp](camera-scanner.md); w tym module
jest tylko dekoder Sunmi i jego tabela symbologii. Ze skanerów kamerowych w jednym procesie czyta naraz tylko jeden
(inny dostaje `busy`).

Provider `barcodeScanner` ma priorytet **40**: poniżej głowic skanerów (kamera czyta wolniej), powyżej skanerów
kamerowych ML Kit (35) i zxing-cpp (30). Na D3 Mini i T2 Mini
jest jednak domyślny, bo `sunmi.scanner.inner` jest tam niedostępny (ScannerHead zgłasza model głowicy `NONE`).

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

Na L3 (z głowicą Zebra) plugin wybiera tylną kamerę 0 (1280×720, z lampą). Głowica skanera jest tam w systemie kamerą 2,
której używa ScannerHead; gdy HAL otwiera kamerę 0, CameraService Sunmi zatrzymuje głowicę („stopScanner”), więc w trakcie
sesji kamery głowica nie czyta. Na L3 QR z ekranu Maca dekodował się w każdej klatce (ok. 15/s w trybie `off`), EAN-13
i QR przychodziły po 1–2 s od startu.

Android daje kamerę tylko aplikacji z widocznym oknem albo z foreground service typu `camera` uruchomionym, gdy
aplikacja ma widoczne okno. HAL ma usługę typu `connectedDevice` (start przy boot), a bundle to zwykły bound service,
więc w tle kamera odmawia (`CameraService: Access … has been restricted` → `camera_disabled`). Brakującą zgodę
`CAMERA` obsługuje [kolejka HAL](device-permissions.md). Po uzyskaniu zgody plugin na moment otwiera `CameraScanActivity` — przezroczyste okno 1×1 bez
animacji, które nie bierze dotyku ani fokusu — i w tym czasie uruchamia `CameraScanService`, foreground service typu
`camera` z cichym powiadomieniem („Camera scanner”), po czym zamyka okno i próbuje drugi raz. Tylko w trybie zgodności ze starszym hostem okno samo prosi o
uprawnienie `CAMERA`, jeśli go nie ma. Usługa działa do zamknięcia pluginu,
więc okno miga tylko przy pierwszej sesji; `getStatus.cameraService` mówi, czy działa. Usługi nie da się uruchomić bez
okna: Android ją wystartuje (HAL ma już foreground service), ale bez kamery („Foreground service started from background
can not have … camera access”). Okno nie może zostać na czas sesji: na Androidzie 13+ aktywność innej aplikacji nad
aplikacją z pierwszego planu zabiera jej cały dotyk (`ActivityRecordInputSink`), nawet przezroczysta i 1×1.

Okno otwierane z tła Android wpuszcza tylko z wyjątkiem, a dla HAL jest nim uprawnienie „Wyświetlanie nad innymi
aplikacjami” (`SYSTEM_ALERT_WINDOW`). Bez niego start okna jest blokowany po cichu („Background activity launch
blocked”), więc HAL w tle w ogóle nie dostaje kamery: plugin czeka do 10 s na otwarcie okna (zapas na wolne urządzenia)
i kończy `trigger` błędem `camera_disabled` z dopiskiem o uprawnieniu (sprawdzone na L3). Usługa uruchomiona wcześniej
działa dalej i bez uprawnienia, a po jego przyznaniu kamera działa od następnego startu, bez restartu HAL. Dashboard HAL
sam otwiera ekran tego uprawnienia, gdy go brakuje.

Pierwszy start w tle (z mignięciem okna) trwa ok. 2,4 s na D3 Mini i ok. 1,1 s na L3, kolejne ok. 0,5 s.

### Podgląd

Przy włączonym podglądzie (ustawienie albo `setPreview`) plugin po starcie kamery pokazuje nakładkę
(`TYPE_APPLICATION_OVERLAY`) — małe okienko w prawym górnym rogu ekranu, pod paskiem statusu (dłuższy bok 45% krótszego
boku ekranu), wjeżdżające z prawej krawędzi i odjeżdżające za nią (200 ms), z obrazem kamery i ostatnim kodem (zielony
pasek na 2 s). Obraz to klatki, które dostaje dekoder: szare, zmniejszone do ok. 640 px szerokości, obrócone do ekranu
według `SENSOR_ORIENTATION` i obrotu ekranu (kamera przednia jak lustro). Nakładka nie bierze fokusu i nie wstrzymuje
aplikacji pod spodem; dotyk poza nią trafia do tej aplikacji (sprawdzone na D3 Mini i L3), a dotknięcie nakładki kończy sesję
(`stop`). Nakładka wymaga uprawnienia „Wyświetlanie nad innymi aplikacjami” (`SYSTEM_ALERT_WINDOW`; na D3 Mini było już
przyznane); bez niego odczyt idzie bez podglądu, a `getStatus.previewAllowed` jest `false`. Przyznanie z adb:
`adb shell appops set dev.duma.android.hal.service SYSTEM_ALERT_WINDOW allow`. `previewShown` mówi, czy nakładka jest
widoczna. Na D3 Mini (poziomo, kamera przednia) i L3 (pionowo, tylna) obraz stoi prosto.

## Sesje

- `trigger`: czyta jeden kod, bez limitu czasu; po kodzie sesja kończy się sama (`stateChanged` → `IDLE`), kamera
  i światło gasną. `stop` kończy wcześniej.
- `startContinuous`: czyta do `stop`. Powtórki tego samego kodu (symbologia i bajty) ustala filtr duplikatów
  (`setDuplicateFilter`, działa od razu, także w trakcie sesji, do restartu pluginu):
  - `reread` (domyślnie, `timeoutMs` 1000): kod nie wraca, dopóki jest w kadrze i przez `timeoutMs` po zniknięciu —
    jak „reread timeout” Newlanda (`RRDENA`/`RRDDUR`, licznik odnawiany przy każdym odczycie);
  - `session`: każdy kod raz, do `stop`;
  - `off`: kod z każdej klatki, w której się zdekodował (kilka na sekundę).
- `trigger`/`startContinuous` wracają, gdy kamera już działa (do 8 s, potem `command_timeout`). Start w trakcie sesji
  to `busy`; `stop` przed startem kamery kończy start błędem `cancelled`.
- Stany: `IDLE`, `STARTING`, `SCANNING`.

Ustawienia pluginu:

- **„Turn on the scan light while reading”** (`illumination`) — światło w trakcie odczytu. Domyślnie włączone na
  modelach, gdzie kamera jest skanerem: D2 Mini, D3 Mini, T2 Mini (`Build.MODEL` bez znaków
  innych niż litery i cyfry zaczyna się od `D2MINI`, `D3MINI` albo `T2MINI`, np. `D3 MINI`, `T2mini_s`); gdzie indziej
  (L3, FLEX 3 itd.) to zwykła lampa błyskowa i domyślnie jest wyłączone. Kamera T2 Mini (i według aplikacji Sunmi
  także D2 Mini) nie ma lampy, więc tam ustawienie nic nie włącza. Na czas
  działania pluginu zmienia je też `setIllumination`. Działa od następnej sesji.
- **„Beep for each code read”** (`deviceBeep`, domyślnie włączone) — dźwięk z `plugins/common/scan-feedback-lib`.
- **„Show a live camera preview while reading”** (`preview`, domyślnie włączone we wszystkich skanerach kamerowych) — okienko z podglądem (niżej). Na czas
  działania pluginu zmienia je też `setPreview`. Działa od następnej sesji.

## Metody

Natywne nazwy mają prefiks `sunmi.scanner.camera.`. Parametry to obiekty JSON; nieznany klucz to `bad_request`.

| Metoda | Parametry | Wynik |
|---|---|---|
| `trigger` | `{}` | `{}` (z interfejsu `{"status":"scanning"}`), potem jeden wynik |
| `stop` | `{}` | `{}`; w bezczynności od razu |
| `startContinuous` | `{}` | `{}`, kolejne wyniki |
| `getStatus` | `{}` | `state`, `available`, `session` (`NONE`/`SINGLE`/`CONTINUOUS`), `illumination`, `deviceBeep`, `preview`, `previewAllowed`, `previewShown`, `cameraService` |
| `getDeviceInfo` | `{}` | `decoderVersion` (`null` przed pierwszym odczytem), `cameraId`, `facing`, `width`, `height`, `flash` |
| `getSymbologies` / `setSymbologies` | `{}` / podzbiór kluczy | `{"EAN13":true,…}` |
| `getSymbologyOptions` / `setSymbologyOptions` | `{}` / podzbiór | opcje poniżej |
| `isIllumination` / `setIllumination` | `{}` / `{"enabled":false}` | światło przy odczycie |
| `isPreview` / `setPreview` | `{}` / `{"enabled":false}` | okienko z podglądem przy odczycie |
| `getDuplicateFilter` / `setDuplicateFilter` | `{}` / `{"mode":"session"}`, `{"timeoutMs":2500}` | `{"mode":"reread","timeoutMs":1000}`; `mode`: `reread`, `session`, `off`; `timeoutMs` 0–3600000 |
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
1 s i wrócić jako nowy odczyt (na D3 Mini EAN-13 i QR z ekranu L3 wracały co 1–4 s; jeden kod w kadrze — raz). Wtedy
pomaga dłuższy `timeoutMs` albo tryb `session`.
Włączenie `ENABLE_MULTILESYMS` było gorsze: QR przestał się czytać, a EAN-13 dalej wracał.

## Zdarzenia

`sunmi.scanner.camera.barcode` i `barcodeScanner.onScan`: `data` (UTF-8), `format`, `rawData` (Base64), `aimId`.
Dekoder podaje tylko symbologię, bez identyfikatora AIM i modyfikatora, więc `aimId` wynika z symbologii: `]E0` EAN-13,
UPC-A, UPC-E; `]E4` EAN-8; `]X0` ISBN (format `EAN13`); `]C0` Code 128; `]A0` Code 39; `]G0` Code 93; `]I0` ITF;
`]F0` Codabar; `]H0` Code 11; `]e0` DataBar; `]Q1` QR i Micro QR; `]d1` Data Matrix; `]L0` PDF417 i MicroPDF417; `]z0`
Aztec; `]h0` Han Xin. GS1-128 nie da się odróżnić od Code 128.
UPC-E dekoder podaje bez systemu liczbowego (7 cyfr, `1234565`); HAL dokłada wiodące `0`, jak podają go ML Kit, zxing-cpp
i skanery (`01234565`).

Do tego `sunmi.scanner.camera.stateChanged {state}` i `sunmi.scanner.camera.error {code, message}`, gdy kamera padnie
w trakcie sesji (`camera_in_use`, `camera_error`, `camera_disabled`).

## Zmiany wobec poprzedniej wersji

Poprzedni plugin otwierał UI Sunmi (Metoda 1) i miał metody `configure`/`getConfig` z kluczami extras Intentu oraz event
`sunmi.scanner.camera.cancelled`. Zostały usunięte; plugin nie zależy już od `plugin-sunmi-sunmiscannersdk-sdk`.
