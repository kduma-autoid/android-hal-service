# Sunmi NFC: moduły i położenie anteny

Plugin `sunmi.nfc` (wersja deskryptora `1`, capability `sunmi.nfc`) ma trzy metody:
`sunmi.nfc.getModules`, `sunmi.nfc.switchModule` i `sunmi.nfc.setWatermarkAlpha`,
oraz jedno zdarzenie `sunmi.nfc.modulesChanged`. Odczyt i zdarzenie zwracają
ten sam pełny snapshot.

## Snapshot

Przykład z FLEX 3 z wybranym czytnikiem wbudowanym i podłączonym czytnikiem USB:

```json
{
  "state": "ready",
  "controller": "builtin",
  "watermarkAlpha": 100,
  "modules": [
    {
      "sn": "LE12P59T00066",
      "type": "host",
      "selected": true,
      "hasWatermark": true,
      "location": {
        "displayId": 0,
        "displayWidthPx": 1920,
        "displayHeightPx": 1080,
        "rotationDegrees": 0,
        "rect": { "x": 1200, "y": 470, "width": 200, "height": 200 },
        "estimated": false
      },
      "locationUnavailableReason": null
    },
    {
      "sn": "S123456789100",
      "type": "accessory",
      "selected": false,
      "hasWatermark": false,
      "location": null,
      "locationUnavailableReason": "notBuiltIn"
    }
  ]
}
```

`state` mówi, czy jest już lista modułów:

| Wartość | Znaczenie |
|---|---|
| `initializing` | SDK nie przekazało jeszcze pierwszej listy. `modules: []` nie oznacza wtedy braku czytników. |
| `ready` | Lista otrzymana; może być pusta. |
| `unavailable` | Inicjalizacja SDK nie powiodła się lub plugin nie ma kontekstu. |

- `controller` pochodzi z `device_mgr_nfc_cur_controller`: `builtin`, `external`
  lub `unknown`. `selected` pochodzi z SDK. W trakcie przełączania te dwa pola
  mogą przez chwilę się nie zgadzać. `switchModule` nie ustawia `selected` z góry.
- `type` to `NfcType` z SDK: `host` (wbudowany), `ext`, `accessory` (czytnik
  zewnętrzny), `subScreen` (NFC w ekranie klienta) lub `unknown`.
- `watermarkAlpha` (0–100) to jedna wartość wspólna dla wszystkich modułów ze
  znakiem wodnym. Ma wartość `null`, gdy żaden moduł go nie ma.
  `hasWatermark: false` oznacza, że SDK zgłasza dla modułu `-1`.
- `location` dotyczy tylko modułu `host`. Dla innych modułów jest `null`
  z powodem `notBuiltIn`.

Gdy `location` jest `null`, `locationUnavailableReason` przyjmuje jedną z wartości:

| Powód | Znaczenie |
|---|---|
| `notBuiltIn` | Moduł nie jest czytnikiem wbudowanym; Sunmi nie podaje położenia anten zewnętrznych. |
| `missingLocation` | Brak wpisu położenia lub pusta tablica. Nie oznacza braku NFC. |
| `invalidLocation` | Niepoprawny JSON, liczby, wymiary lub granice prostokąta. |
| `settingsUnreadable` | System odmówił odczytu ustawienia. |
| `displayUnavailable` | Nie można odczytać głównego wyświetlacza. |
| `unsupportedDisplayMetrics` | Rozmiar ekranu nie odpowiada panelowi lub jego parametry nie są obsługiwane. |

Gdy położenie jest poprawne, powód ma wartość `null`. Położenie hosta jest dostępne
także wtedy, gdy wybrany jest inny moduł.

## Metody

| Metoda | Parametry | Zachowanie |
|---|---|---|
| `getModules` | `{}` | Zwraca snapshot. |
| `switchModule` | `{"sn": "..."}` | SN musi być na liście, inaczej `bad_request`. Pusty lub brak SN wybiera moduł `host` (`bad_request`, gdy go nie ma). Przed pierwszą listą zwraca `unavailable`. |
| `setWatermarkAlpha` | `{"alpha": 0-100}` | Poza zakresem zwraca `bad_request`. Zwraca `unavailable` przed pierwszą listą oraz gdy adapter NFC jest wyłączony (kilka sekund po `switchModule`). |

`modulesChanged` jest wysyłane z pełnym snapshotem po zmianie listy SDK,
wyboru modułu, znaku wodnego, położenia, `device_mgr_nfc_cur_controller` lub
głównego wyświetlacza (np. po obrocie). Identyczny snapshot nie jest wysyłany
drugi raz. Obserwatory i listenery są zwalniane w `dispose()`, w obu pakietach
APK udostępniających NFC. Odczyt nie zapisuje ustawień i nie przełącza kontrolera.

## Współrzędne

Położenie pochodzi z nieudokumentowanego klucza Sunmi
`Settings.Global.device_mgr_nfc_watermark_location`. Wartości prostokąta mogą
być stringami lub liczbami całkowitymi. Plugin bierze prostokąt wybrany przez
system i nie łączy go z kluczem `left_and_right`.

Algorytm sprawdza, czy prostokąt mieści się w naturalnych wymiarach panelu,
czy w wymiarach zamienionych miejscami. W drugim przypadku normalizuje
ROTATION_90 do układu naturalnego, a następnie przelicza wynik dla bieżącego
obrotu. Gdy pasują obie interpretacje, wybiera układ naturalny i ustawia
`estimated: true`. Niepoprawnych prostokątów nie przycina do ekranu.

`displayWidthPx`, `displayHeightPx` i `rect` dotyczą pełnego wyświetlacza
w bieżącym obrocie. `rotationDegrees` może wynosić `0`, `90`, `180` lub `270`
i jest liczone względem orientacji naturalnej Androida. Wartości są w pikselach
fizycznych, a nie w dp ani w pikselach CSS. Niestandardowe skalowanie
rozdzielczości nie jest obsługiwane.

Przed rysowaniem w natywnym widoku trzeba odjąć położenie widoku na ekranie.
Insetów nie odejmuje się drugi raz:

```kotlin
val origin = IntArray(2)
view.getLocationOnScreen(origin)
val left = rect.x - origin[0]
val top = rect.y - origin[1]
canvas.drawRect(
    left.toFloat(), top.toFloat(),
    (left + rect.width).toFloat(), (top + rect.height).toFloat(), paint
)
```

Widok musi należeć do wyświetlacza wskazanego przez `displayId`. Podgląd w demo
WWW jest tylko schematem. Rysuje prostokąt jako proporcje wymiarów z HAL,
bez `window.devicePixelRatio`.

## TypeScript

```typescript
import { SunmiNfcClient } from '@kduma-autoid/hal-client-plugin-sunmi-nfc';

const nfc = new SunmiNfcClient(halClient);
const unsubscribe = await nfc.onModulesChanged(render);
render(await nfc.getModules());

const host = (await nfc.getModules()).modules.find(m => m.type === 'host');
if (host?.location) drawAntenna(host.location);

await nfc.switchModule('S123456789100'); // switchModule() selects the host
await unsubscribe();
```

Typy: `NfcModules` (to samo co `NfcModulesChangedEvent`), `NfcModule`,
`NfcAntennaLocation`, `NfcLocationUnavailableReason`. Demo pokazuje położenie
anteny jako ikonę w tabeli modułów. Kliknięcie ikony otwiera pełny podgląd
w oknie dialogowym.

## Weryfikacja na urządzeniach

Debugowy widok (nie ma go w APK release) co 500 ms wywołuje `sunmi.nfc.getModules`
i rysuje obrys anteny na ekranie:

```bash
adb shell am start -n dev.duma.android.hal.service/.service.NfcAntennaDiagnosticActivity
```

Kolor cyjan oznacza rozstrzygnięty układ, przerywany bursztynowy — szacowany.
Widok odpytuje odczyt, więc nie potwierdza dostarczania zdarzeń; do tego służy
demo WWW. Prostokąty oczekiwane przy fabrycznej rozdzielczości:

| Obrót | FLEX 3, panel 1920×1080 | CPAD, panel naturalny 1200×1920 |
|---|---|---|
| 0° | `(1200,470,200,200)` | `(740,1460,460,460)` |
| 90° | `(470,520,200,200)` | `(1460,0,460,460)` |
| 180° | `(520,410,200,200)` | `(0,0,460,460)` |
| 270° | `(410,1200,200,200)` | `(0,740,460,460)` |

FLEX 3 przy 0° został sprawdzony z aplikacji. Pozostałe obroty i CPAD pochodzą
z odczytu ADB i transformacji. Przed wydaniem trzeba je sprawdzić na urządzeniu.
Nie zmieniaj kontrolera przez `settings put`, bo sam wpis nie przełącza sprzętu.
Położenie anten zewnętrznych i kalibracja są poza tym kontraktem.
