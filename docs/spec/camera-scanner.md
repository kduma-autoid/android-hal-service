# Skanery kamerowe: ML Kit i zxing-cpp

Dwa pluginy `barcodeScanner`, które czytają kody kamerą na **dowolnym** urządzeniu z kamerą
(`FEATURE_CAMERA_ANY`), z dekoderem w oprogramowaniu:

| plugin | dekoder | priorytet | moduł |
|---|---|---|---|
| `mlkit.scanner.camera` (`MlKitCameraScannerPlugin`) | Google ML Kit `barcode-scanning` 17.3.0, model w APK (bez Google Play services) | **35** | `plugins/mlkit/plugin-mlkit-scanner-camera-lib` |
| `zxingcpp.scanner.camera` (`ZxingCppCameraScannerPlugin`) | zxing-cpp `android` 3.1.1 (Apache 2.0, natywny) | **30** | `plugins/zxingcpp/plugin-zxingcpp-scanner-camera-lib` |

Oba są wbudowane w każdy build HAL (`generic` i `sunmi`, `stable` i `development`), nie są eksperymentalne, i mają
osobne APK: `plugin-mlkit-bundle` (`dev.duma.android.hal.plugins.mlkit`) i `plugin-zxingcpp-bundle`
(`dev.duma.android.hal.plugins.zxingcpp`), flavory stable/development. Zainstalowany bundle wypiera wersję wbudowaną;
wtedy uprawnienia `CAMERA` i „Wyświetlanie nad innymi aplikacjami” oraz usługa kamery należą do aplikacji bundle'a.

Priorytety są poniżej głowic skanerów (100 i wyżej) i poniżej [`sunmi.scanner.camera`](sunmi-camera-scanner.md) (40),
więc na urządzeniu ze skanerem albo na Sunmi z kamerą-skanerem default się nie zmienia. W buildzie `generic` bez
skanera USB defaultem `barcodeScanner` jest teraz `mlkit.scanner.camera` (wcześniej `scanner.*` było `unavailable`).

## Wspólna biblioteka

`plugins/common/camera-scanner-lib` (pakiet `dev.duma.android.hal.plugins.common.camerascanner`) to wszystko poza
dekoderem, wspólne z [`sunmi.scanner.camera`](sunmi-camera-scanner.md), którego opis kamery, dostępu w tle, podglądu,
sesji, ustawień i metod dotyczy też tych pluginów:

- `Camera2FrameSource` — kamera tylna (albo pierwsza), YUV 1280×720, dekoder dostaje płaszczyznę Y;
- `CameraScanActivity` i `CameraScanService` — dostęp do kamery w tle (okno 1×1 i foreground service `camera`);
- `PreviewOverlay` — okienko z podglądem;
- `CameraScanController` — sesje i filtr duplikatów;
- `DecoderSettings` — tabela symbologii i opcji dekodera, `Sym` — wspólne numery symbologii (stałe `Symbol`
  dekodera Sunmi);
- `CameraScannerPlugin` — cały plugin `barcodeScanner`; plugin dekodera podaje tylko `BarcodeDecoder`, tabelę
  symbologii, nazwę, opis, priorytet i to, na jakim urządzeniu działa.

Kilka skanerów kamerowych w jednym procesie (w buildzie `sunmi` są trzy) dzieli kamerę: czyta tylko jeden naraz.
`CameraLock` procesu trzyma `pluginId` czytającego; `trigger`/`startContinuous` innego skanera kamerowego kończy się
wtedy `busy` („The camera is in use by …”). Usługę kamery zatrzymuje dopiero ostatni plugin, który jej używał, i nie
w trakcie cudzej sesji. Blokada obejmuje tylko jeden proces: bundle działa we własnym, więc gdy jest zainstalowany,
wbudowane w HAL skanery kamerowe mogą otworzyć kamerę w trakcie jego sesji (Android odda ją nowszemu klientowi, a sesja
bundle'a skończy się błędem `camera_in_use`).

## Metody i zdarzenia

Jak w [`sunmi.scanner.camera`](sunmi-camera-scanner.md#metody), z prefiksem `mlkit.scanner.camera.` albo
`zxingcpp.scanner.camera.`, bez `getSymbologyOptions`/`setSymbologyOptions` (te dekodery nie mają opcji symbologii;
wywołanie to `unsupported_method`). `getDeviceInfo.decoderVersion`: `ML Kit barcode-scanning 17.3.0 (bundled)` albo
`zxing-cpp android 3.1.1`. Ustawienie światła działa jak u Sunmi: domyślnie włączone na D2 Mini, D3 Mini i T2 Mini
(lampa kamery to tam światło skanera), gdzie indziej wyłączone (lampa błyskowa).

Symbologie (fabrycznie wyłączone jak u Sunmi: `ITF`, `GS1_DATABAR_LIMITED`, `MICRO_PDF417`):

| | ML Kit | zxing-cpp |
|---|---|---|
| `EAN13`, `EAN8`, `UPC_A`, `UPC_E`, `CODE128`, `CODE39`, `CODE93`, `ITF`, `CODABAR`, `QR_CODE`, `DATA_MATRIX`, `PDF417`, `AZTEC` | ✓ | ✓ |
| `GS1_DATABAR`, `GS1_DATABAR_EXPANDED`, `GS1_DATABAR_LIMITED`, `MICRO_QR`, `MICRO_PDF417` | — | ✓ |

Włączone symbologie to formaty, o które HAL prosi dekoder (ML Kit: `setBarcodeFormats`, skaner tworzony od nowa przed
następną klatką po zmianie; zxing-cpp: `Options.formats`), a wyniki innych symbologii są odrzucane. Wyłączenie
wszystkich znaczy, że nic się nie czyta.

`barcode`/`barcodeScanner.onScan` mają te same pola co u Sunmi (`data`, `format`, `rawData`, `aimId`):

- **zxing-cpp** podaje dokładne bajty kodu i własny identyfikator AIM z modyfikatorem (`symbologyIdentifier`, np.
  `]C1` dla GS1-128, `]Q1`/`]Q3`); identyfikator z tabeli jest tylko zapasem.
- **ML Kit** nie podaje identyfikatora AIM, więc `aimId` wynika z symbologii, jak u Sunmi (`]E0`, `]Q1`, `]C0` …;
  GS1-128 nie da się odróżnić od Code 128). `data` i `rawData` to zdekodowany tekst ML Kit w UTF-8: jego `rawBytes`
  nie są treścią kodu dla każdej symbologii (dla QR to zakodowane segmenty), więc kody binarne nie są dokładne.

## Dekodery

- **ML Kit**: `InputImage.fromByteArray` z NV21 (płaszczyzna Y z kamery, chroma 128 — obraz szary), rotacja 0,
  `Tasks.await` na wątku kamery (limit 5 s). Biblioteka natywna `libbarhopper_v3.so` ma 4,7 MB (arm64).
- **zxing-cpp**: publiczne API przyjmuje tylko `ImageProxy` CameraX i `Bitmap`; czytnik płaszczyzny Y
  (`readYBuffer`) jest prywatny, więc HAL woła go refleksją (reguły ProGuard zxing-cpp trzymają `zxingcpp.**`).
  Opcje: `tryHarder`, `tryRotate` (klatki są w orientacji sensora, więc kody 1D bywają bokiem), `tryInvert`.
  Biblioteka natywna 1,7 MB (arm64). Wersja 3.1.1, bo 3.2.x wymaga Kotlina 2.4.

Porównanie na nagranych klatkach (te same klatki dla każdego dekodera, 7 grudnia 2026):

| dekoder | L3, 150 klatek (QR + EAN-13): klatki z kodem, ms/klatkę | D3 Mini, 120 klatek: klatki z kodem, ms/klatkę |
|---|---|---|
| Sunmi | 109, 54 ms | 30, 52 ms |
| ML Kit | 115, 43 ms | 33, 35 ms |
| zxing-cpp (`tryHarder`, `tryRotate`, `tryInvert`) | 107, 23 ms | 28, 114 ms |

ML Kit czytał najwięcej (zwłaszcza EAN-13 pod kątem i z daleka), stąd wyższy priorytet; zxing-cpp jest szybszy na L3,
ale wolny na słabym D3 Mini, czyta za to DataBar i Micro QR i podaje identyfikatory AIM.

Te same kody z ekranu L3 przed kamerą D3 Mini (7 grudnia 2026, odczyt ciągły 4 s, filtr `off`):

| kod | Sunmi | ML Kit | zxing-cpp |
|---|---|---|---|
| EAN-13 `5901234123457` | `EAN13` `]E0` | `EAN13` `]E0` | `EAN13` `]E0` |
| UPC-A `036000291452` | `UPC_A`, 12 cyfr | `UPC_A`, 12 cyfr | `UPC_A`, 12 cyfr |
| UPC-E `01234565` | `UPC_E`, 8 cyfr | `UPC_E`, 8 cyfr | `UPC_E`, 8 cyfr |
| Code 128 `HAL-128` | `CODE128` `]C0` | `CODE128` `]C0` | `CODE128` `]C0` |
| QR `HAL-QR-TEST-123` | `QR_CODE` `]Q1` | `QR_CODE` `]Q1` | `QR_CODE` `]Q1` |

zxing-cpp sam zwraca UPC-A jako 13-cyfrowy EAN-13, a UPC-E rozwinięty do 13 cyfr; HAL zamienia je na 12 i 8 cyfr
(`ZxingCppSettings.normalize`; gdy `UPC_A` jest wyłączone, UPC-A zostaje 13-cyfrowym `EAN13`). Dekoder Sunmi podaje
UPC-E bez systemu liczbowego (`1234565`); HAL dokłada wiodące `0` (`CameraScanSettings.normalize`). Najwięcej klatek z kodem
miał zwykle ML Kit (np. QR: ML Kit 102, zxing-cpp 55, Sunmi 32).
