# Plan: przebudowa wtyczek `sunmi.screen` i `sunmi.nfc`

Status: szkic, do realizacji. Ustalenia z dekompilacji `SunmiUsbScreen` v2.8.13,
`SunmiPeripheralManager` v1.0.77 i `sunmiperipher_sdk_v1.0.2.aar` oraz z pomiarów
na OrderPAD 3 i FLEX 3 (2026-11-20).

## 1. Ustalenia

### 1.1. Callback usługi ekranów (`ISetCall`)

Sygnatura to `onCallBack(sn, type, key, value, str)`. Do niedawna wtyczka czytała
ją jako `(sn, type, value, extra1, extra2)`, więc pod `value` był `key`, a
prawdziwe `value` przepadało (poprawione na tej gałęzi).

To **nie** jest zdarzenie o zmianie listy ekranów. To raport wartości parametru,
który MCU ekranu odsyła po USB: potwierdzenie `setParameter` albo zmiana, którą
usługa zrobiła sama (np. przed wyłączeniem ekranu sama wyłącza dotyk).

- `type`: 1 = OPTION (parametr ekranu), 2 = DC_FLAG (`key` = indeks flagi;
  znaczenie flag nieustalone).
  - DC_FLAG idzie do ekranu jako typ protokołu 6 (`TYPE_DISPLAY_DC_FLAG`)
    z parą (indeks, wartość), analogicznie do znaku wodnego NFC (typ 9).
    Usługa sama go nigdy nie wysyła.
  - Test na NP511 `MS02P43R40005` (20.11, OrderPAD 3): ekran przyjmuje
    indeksy 0–3 i odsyła raport z tym samym indeksem. Wartość jest
    sprowadzana do 0/1 (wysłane 50, 99 i 255 wracają jako 1), więc to
    włączniki, a nie skala. Przełączanie pojedynczo i wszystkich naraz
    nie zmienia niczego widocznego na ekranie. To stan w firmware bez
    efektu w UI, więc w API go nie wystawiamy.
- `key` dla OPTION — te same numery co w `setParameter(sn, 1, key, value, str)`:

  | key | parametr | key | parametr |
  |---|---|---|---|
  | 0 | jasność (0–100) | 16 | test panelu dotykowego |
  | 1 | głośność | 18 | nazwa ekranu |
  | 2 | ekran wł./wył. | 19 | przezroczystość nazwy (0–100, globalnie) |
  | 3/4/5 | testy CPU/DDR/pamięci | 20 | pokazywanie nazwy (0/1, globalnie) |
  | 6 | NFC (tylko set) | 21 | temperatura barwowa (0–255) |
  | 7 | dotyk wł./wył. | 257 | tryb pracy |
  | 14 | wyłączenie zasilania (tylko set) | 256/258/259 | logi / restart (tylko set) |

  Przez callback przychodzą tylko 0–5, 7, 16, 18–21 i 257.
- `value`: wartość odesłana przez ekran; `str`: tekst (nazwa ekranu), zwykle pusty.
- Błędy (`value = -1`) usługa wysyła tylko broadcastem, nie przez callback.

### 1.2. Lista ekranów

AIDL usługi (`getDisplayInfo`, `setCallback`, `setParameter`) nie zgłasza
podłączenia ani odłączenia ekranu. Usługa jednak przy każdej zmianie stanu ekranu
przepisuje `Settings.Global.sub_display_device_info` listą **tylko podłączonych**
ekranów, w formacie `getDisplayInfo()`:

```json
[{"sn":"MS02P43R40005","model":"NP511","width":1280,"height":800,"screen_size":"10.1",
  "nfc_type":0,"usb_ports":2,"cpu":"T113-S3","mem":134217728,"storage":134217728,
  "ver_app":"1.4.13","ver_fw":"1.4.13","ver_hw":"1.0","ver_resource":"1.1.1",
  "ver_uboot":"1.2.9","external_display":false,"touch_port":0, ...}]
```

`SubScreenManager.getDeviceInfo()` z SDK obcina to do `sn → model`.

Usługa trzyma też stan per ekran w `Settings.Global`:
`sunmi_subscreen_power/<sn>`, `sunmi_subscreen_touch/<sn>`,
`sunmi_subscreen_brightness/<sn>`, `sunmi_subscreen_nickname/<sn>` oraz globalne
`sunmi_subscreen_nickname_switch`. Nie wiadomo jeszcze, czy to stan bieżący,
czy zapamiętane ustawienie (patrz §6).

### 1.3. Czytniki NFC

Czytnikami zarządza `com.sunmi.peripheralmanager` (`NfcCtrlService`). SDK dostaje
listę przez `INfcListener.onNfcListChanged(List<Nfc>)`; `Nfc` ma pola `sn`,
`type`, `isSelect`, `waterMarkAlpha`. `type` to `NfcType.ordinal()`:

| `type` | `NfcType` | Znaczenie |
|---|---|---|
| 0 | HOST | wbudowane w terminal |
| 1 | EXT | zewnętrzne, stary mechanizm ze stałym SN `S123456789010` |
| 2 | ACCESSORY | zewnętrzny czytnik NFC |
| 3 | SUB_SCREEN | NFC w ekranie zewnętrznym |

Zweryfikowane w HAL na OrderPAD 3 (2026-11-20), listener dostaje listę od razu
po rejestracji:

| SN | `type` | Co to jest |
|---|---|---|
| LE12P59T00066 | 0 (host), `selected` | NFC wbudowane |
| MS02P43R40005 | 3 (subScreen) | NFC w ekranie NP511 |
| S123456789100 | 2 (accessory) | zewnętrzny czytnik NFC |

SN modułu `subScreen` jest równy SN ekranu z `sub_display_device_info` — to
klucz łączący obie wtyczki.

Heurystyka z PR kduma-autoid/android-hal-service#8 (SN hosta z TMS/Androida +
`sub_display_device_info`) daje dla akcesorium `reader: unknown`. Typ z SDK
rozwiązuje to bez zgadywania.

## 2. Wspólne zasady obu wtyczek

- **Kategorie jako string-enum** (camelCase), nigdy jako surowe liczby.
  Surowa wartość może się pojawić tylko pomocniczo obok enuma (np. `key` przy
  `parameter: "unknown"`). Nieznana wartość → `"unknown"`, nie błąd.
- **Odczyt stanu i zdarzenie mają ten sam pełny kształt** (snapshot), z polem
  `state: initializing | ready | unavailable` jak w PR #8. Zdarzenie jest
  deduplikowane i niesie cały stan, a nie różnicę.
- **SN jest kluczem** łączącym ekran z jego modułem NFC. Wtyczki nie zależą od
  siebie nawzajem — obie czytają `sub_display_device_info`.
- Wspólny helper do obserwacji `Settings.Global` (dziś osobno w
  `NfcAntennaEnvironment.kt` z PR #8) w module wspólnym dla bundli Sunmi.
- Walidacja parametrów po stronie HAL (`bad_request`), np. nieznany SN.
- `dispose()` zwalnia callbacki, listenery i obserwatory.
- Obie zmiany są niekompatybilne wstecz: `version` deskryptora → 2, nowe wersje
  główne klientów TS, opis w `docs/spec/sunmi-screen.md` i `docs/spec/sunmi-nfc.md`.

## 3. `sunmi.screen` v2

### Model ekranu

```json
{
  "sn": "MS02P43R40005",
  "model": "NP511",
  "nickname": "Customer display 1",
  "display": { "widthPx": 1280, "heightPx": 800, "sizeInch": 10.1 },
  "hasNfc": true,
  "usbPorts": 2,
  "hardware": { "cpu": "T113-S3", "memoryBytes": 134217728, "storageBytes": 134217728 },
  "firmware": { "app": "1.4.13", "fw": "1.4.13", "hw": "1.0", "resource": "1.1.1", "uboot": "1.2.9" },
  "settings": { "screenEnabled": true, "touchEnabled": true, "brightness": 100 }
}
```

`hasNfc` = `nfc_type != -1`. `settings` z ostatniego raportu callbacku, a przed
pierwszym raportem z `Settings.Global` (jeśli §6 potwierdzi, że to stan bieżący).

### Metody

| Metoda | Parametry | Mapowanie |
|---|---|---|
| `getScreens` | `{}` | `{state, screens}`; zastępuje `getDeviceInfo` |
| `setScreenEnabled` | `{sn, enabled}` | key 2 |
| `setTouchEnabled` | `{sn, enabled}` | key 7 |
| `setBrightness` | `{sn, brightness}` 0–100 | key 0 |
| `setVolume` | `{sn, volume}` | key 1 (zakres do ustalenia) |
| `setColorTemperature` | `{sn, value}` 0–255 | key 21 |
| `setNickname` | `{sn, nickname}` | key 18 + `str` (firmware ekranu ≥ 1.2.5) |
| `setNicknameDisplay` | `{visible, transparency}` | key 20 / 19 (globalnie) |

Wszystkie przez `IUsbScreenInterface.setParameter` bezpośrednio, bez
`SubScreenManager`. Testy CIT, logi, restart i wyłączenie zasilania — poza API.

### Zdarzenia

| Zdarzenie | Payload | Źródło |
|---|---|---|
| `sunmi.screen.screensChanged` | `{state, screens, added, removed}` | `sub_display_device_info` oraz zmiana `settings` |
| `sunmi.screen.parameterChanged` | `{sn, parameter, key, value, str}` | callback, `type=1` |

`parameter`: `brightness`, `volume`, `screenEnabled`, `touchEnabled`,
`nickname`, `nicknameTransparency`, `nicknameVisible`, `colorTemperature`,
`workMode`, `cpuTest`, `ddrTest`, `memTest`, `tpTest`, `unknown`.
Raporty DC_FLAG (`type=2`) tylko logujemy: to włączniki 0/1 w firmware ekranu bez widocznego efektu (§1.1).

## 4. `sunmi.nfc` (zrobione w PR #8, bez zmiany wersji)

Zrealizowane w miejscu (wersja `1`): jeden snapshot dla `getModules` i
`modulesChanged`. Kontrakt jest opisany w `docs/spec/sunmi-nfc.md`.

- Host to moduł z `type: host` z SDK. Znikają rozpoznawanie po SN (TMS,
  `Build.getSerial()`, `ANDROID_ID`), ponawianie odczytu TMS i pole `reader`.
- `location` ma tylko host; inne moduły mają `null` i powód `notBuiltIn`.
  Pola `screen` przy `subScreen` nie dodano: ekran łączy się z modułem po SN
  z `sunmi.screen.getScreens`.
- Powody w camelCase. `getAntennaLocations` i `antennaLocationsChanged` usunięte.
- `switchModule`: SN musi być na liście; pusty SN wybiera `host`.

## 5. Etapy

1. [x] Pola callbacku ekranu, `type` jako enum, typy TS.
2. [x] `sunmi.screen` wg §3 (PR #24, `getScreens` + `screensChanged`).
3. [x] `sunmi.nfc` wg §4 (PR #8).
4. [x] Klienci TS i demo: `ScreensNfcView.vue` pokazuje ekrany i moduły NFC;
   położenie anteny jako ikona w tabeli z podglądem w oknie dialogowym.

## 6. Do sprawdzenia na urządzeniu

- [x] `type` modułów NFC w HAL (0 / 3 / 2 dla host / subScreen / accessory).
- [~] Czy `sunmi_subscreen_power|touch|brightness/<sn>` to stan bieżący.
      Po wyłączeniu ekranu o 17:12 ustawienia nadal pokazują `power=1`, `touch=1`.
      FLEX 3 (2026-12-07): przy zmianach przez `setParameter` z HAL wszystkie trzy
      zmieniają się od razu (touch 1→0, power 1→0 i z powrotem, jasność 80).
      Włączenie ekranu nie przywraca dotyku: zostaje `touch=0`. Nie sprawdzone:
      zmiany zrobione inaczej (uśpienie, przycisk, ustawienia systemu).
      Klucze odłączonych ekranów zostają, więc trzeba filtrować po
      `sub_display_device_info`. Wystawione już w v1 jako `sunmi.screen.getSettings`
      (`{settings: {<sn>: {screenEnabled, touchEnabled, brightness}}}`, tylko
      podłączone ekrany, `null` dla braku klucza).
- [ ] Odczyt przez `setParameter(..., value = -1)` (`GET_VALUE`) dla parametrów
      innych niż nazwa ekranu.
- [ ] Zakres głośności (key 1).
- [x] Skala `watermarkAlpha`: `Nfc.waterMarkAlpha` to 0–100, jedno ustawienie dla
      hosta i ekranu (60 → oba moduły 60, `device_mgr_nfc_watermark_alpha=0.6`).
      Akcesorium bez znaku wodnego ma `-1`. Zmiana wysyła `modulesChanged`.
      Wystawione w `getModules` / `modulesChanged` jako jedno `watermarkAlpha` na
      poziomie snapshotu (`null`, gdy żaden moduł nie ma znaku wodnego) i
      `hasWatermark` na module (`waterMarkAlpha != -1`).
- [x] `switchModule` na akcesorium i na NFC ekranu; czy `selected` i
      `controller` zmieniają się zgodnie. FLEX 3 (2026-12-07): tak, `selected`
      idzie za przełączeniem w `modulesChanged`, a `device_mgr_nfc_cur_controller`
      to `0` dla hosta i `1` dla akcesorium i NFC ekranu.
- [ ] Kiedy pojawia się typ `ext` (stały SN `S123456789010`).
- [x] DC_FLAG: flagi 0–3 to włączniki 0/1 bez widocznego efektu na NP511.
      Zostawione na 0.
- [x] Zachowanie po odłączeniu ekranu z NFC: kolejność zdarzeń `screensChanged`
      i `modulesChanged`. FLEX 3 (2026-12-07), NP511 z wybranym hostem:
      - odłączenie: `screensChanged` z pustą listą, 6 ms później `modulesChanged`
        bez modułu `subScreen`; wybór hosta bez zmian;
      - podłączenie NP511, a potem NPF10: moduł `subScreen` przychodzi w
        `modulesChanged` około 1 s po `screensChanged` z nowym ekranem;
      - przy podłączaniu czytnik USB (`accessory`) na chwilę znika z listy i wraca
        po około 2 s (USB urządzenia jest ponownie wykrywane). Klient nie powinien
        traktować zniknięcia modułu jako trwałego;
      - odłączenie NP511 z wybranym jego NFC: Sunmi samo wraca do hosta.
        `screensChanged` bez NP511, 25 ms później `modulesChanged` z wybranym
        hostem, ale jeszcze `controller: external`, a po kolejnych ~480 ms
        `modulesChanged` z `controller: builtin`. Adapter NFC włącza się
        ponownie po ~2 s (log Sunmi `ACTION_ADAPTER_STATE_CHANGED -> 3`); z kodu
        wynika, że `setWatermarkAlpha` zwraca w tym czasie `unavailable`
        (nie sprawdzone). Przejściowa niezgodność `selected` i `controller` jest
        opisana w specyfikacji.
