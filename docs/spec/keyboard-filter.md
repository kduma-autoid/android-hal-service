# Filtr klawiatury HAL

Część peryferiów (skanery, czytniki kart magnetycznych) emuluje klawiaturę USB HID: oprócz danych
dostarczanych przez API vendora „wpisuje” je jako naciśnięcia klawiszy, łącznie z końcowym Enterem.
Gdy klient HAL odbiera dane przez plugin, te naciśnięcia trafiałyby do aplikacji na pierwszym planie.

Filtr klawiatury HAL pochłania zdarzenia DOWN/UP z takich urządzeń.

## Architektura

- **Jedna usługa dostępności** — `dev.duma.android.hal.service.keyboardfilter.HalKeyboardFilterService`
  w głównym APK HAL (`dev.duma.android.hal.service`), z `flagRequestFilterKeyEvents`
  i `canRetrieveWindowContent=false`. Nie czyta treści okien.
- Pluginy **nie deklarują własnych usług**. Zgłaszają reguły przez
  `HalPlugin.getKeyboardFilterRules(): List<KeyboardFilterRule>` (patrz [Reguły](#reguły)). Użytkownik
  włącza jedną usługę niezależnie od liczby urządzeń.
- `PluginRegistry` pyta plugin raz, przy rejestracji (built-in i z bundla), i utrzymuje sumę list
  jako niezmienny snapshot `keyboardFilterRules`. Przy wyparciu, rozłączeniu bundla i przywróceniu
  wypartego built-in lista jest podmieniana razem z pluginem. Plugin nieobsługiwany (`isSupported=false`)
  nic nie wnosi; wyjątek z `getKeyboardFilterRules()` oznacza brak reguł, rejestracja trwa.
- Usługa działa w procesie HAL i przy każdym zdarzeniu czyta snapshot z `HalService.pluginRegistry`.
  Konsumuje wyłącznie `ACTION_DOWN`/`ACTION_UP` pasujące do którejś reguły; inne klawiatury, inne
  wstrzykiwane zdarzenia i inne akcje przechodzą. Gdy HAL nie działa albo nikt nic nie zgłosił, nie filtruje niczego.
- Filtr działa przez cały czas, gdy usługa jest włączona — także poza aktywnym skanowaniem.

## Reguły

`KeyboardFilterRule` to sealed interface; każdy rodzaj reguły mówi wprost, co dopasowuje. Dziś jest
jeden:

| Reguła | Dopasowuje | Kiedy |
|--------|------------|-------|
| `UsbDevice(vendorId, productId)` | każde zdarzenie z urządzenia wejściowego o tym VID/PID | urządzenie samo jest klawiaturą USB HID (keyboard wedge), np. skanery SS2222 (PR #9) i Newland CEM200 (`1EAB:1D22`); Newland NS021 reguły nie ma, bo w trybie klawiatury plugin przejmuje urządzenie sam ([`newland-ns021.md`](newland-ns021.md)) |

Nowy rodzaj reguły to kolejny wariant z własnym `@SerialName`.

### Czego filtr nie złapie: zdarzeń wstrzykiwanych programowo

Usługa dostępności dostaje wyłącznie zdarzenia z fizycznych urządzeń wejściowych. Naciśnięcia, które
aplikacja wstrzykuje przez `InputManager.injectInputEvent` (np. serwis producenta „wpisujący” dane
czytnika), trafiają od razu do okna z fokusem — `onKeyEvent` ich nie widzi, niezależnie od urządzenia
i `source`. Zmierzone na FLEX 3: w jednym oknie 318 zdarzeń skanera SM-2D (`324F:0113`) dotarło do
filtra, a z 26 przeciągnięć karty (serwis Sunmi, `source` `0x98123456`) i z `adb shell input keyevent`
— żadne. Takich naciśnięć nie da się pochłonąć żadną regułą.

```kotlin
override fun getKeyboardFilterRules() = listOf(
    KeyboardFilterRule.UsbDevice(vendorId = 0x324F, productId = 0x0113),
)
```

Lista powinna być stała dla instancji pluginu (jest odczytywana tylko przy rejestracji).

## Zgodność AIDL

Pluginy z bundli przekazują listę przez `IHardwarePlugin.getKeyboardFilterRulesJson()` — JSON z rodzajem
reguły w polu `type` (dziś tylko `usb`), np. `[{"type":"usb","vendorId":12879,"productId":275}]`. Lista
z nieznanym rodzajem reguły jest odrzucana w całości (brak filtrowania zamiast filtrowania częściowego).
Metoda jest dopisana na końcu interfejsu (numery wcześniejszych transakcji bez zmian). Nie jest to pole `PluginDescriptor`,
bo stary host dekoduje deskryptor bez `ignoreUnknownKeys`.

- nowy host + stary bundle — brak transakcji: `null`/wyjątek → brak reguł;
- stary host + nowy bundle — host nigdy nie woła nowej metody; brak filtrowania.

## Status

`KeyboardFilter.isEnabled(context)` (hal-contract) sprawdza globalne włączenie dostępności i dokładny
komponent `dev.duma.android.hal.service/…HalKeyboardFilterService` w `ENABLED_ACCESSIBILITY_SERVICES`.
Działa również w bundlu (Settings.Secure jest czytelne dla każdej aplikacji). Pokazuje wyłącznie stan
ustawień — nie dowodzi, że usługa otrzymuje zdarzenia (Android/OEM, inne filtry dostępności, HAL musi
działać); skuteczność trzeba sprawdzić na sprzęcie.

Włączenie usługi wykonuje zawsze użytkownik; aplikacja pokazuje stan i prowadzi do ustawień dostępności.
Stan jest odświeżany po każdym powrocie do aplikacji (`ON_RESUME`).

## Gdzie to widać w aplikacji

Interfejs jest w Jetpack Compose (`service/hal-service/.../service/ui/`); dawna `PluginDetailActivity` została usunięta.
Filtr jest jedną usługą dla całego HAL, więc status jest globalny, a ekrany pokazują tylko to, których urządzeń
dotyczy i dokąd przejść, żeby go włączyć. Wszystkie miejsca pojawiają się tylko wtedy, gdy co najmniej jeden
(wspierany) plugin zgłasza reguły.

- **Sprzęt → plugin → Przegląd: karta „Filtr klawiatury”** (`PluginDetail.kt`, `KeyboardFilterCard`). Karta zawiera
  reguły tego pluginu jako gotowe napisy z rejestru (np. `USB 324F:0113`, bez parsowania).
  - Filtr **włączony**: jeden wiersz „Filtr klawiatury” z regułami i etykietą „Wł.” oraz przycisk „Ustawienia
    dostępności”; nic nie wymaga działania.
  - Filtr **wyłączony**: pełna karta z opisem („Nie pozwala temu urządzeniu wpisywać znaków w innych aplikacjach.”),
    etykietą „Wył.”, listą „Obejmuje”, przyciskiem „Otwórz ustawienia dostępności” i uwagą, że aplikacja pokazuje
    tylko ustawienie Androida i trzeba sprawdzić działanie na urządzeniu.
  - Przycisk otwiera `Settings.ACTION_ACCESSIBILITY_SETTINGS`. Gdy urządzenie tego nie pozwala (kiosk/MDM), aplikacja
    pokazuje komunikat „Nie udało się otworzyć ustawień Androida”, oznacza wiersz jako zablokowany i przechodzi do
    Ustawienia → Urządzenie i uprawnienia → Filtr klawiatury (patrz niżej).
- **Sprzęt → lista pluginów:** plugin z regułami przy wyłączonym filtrze ma etykietę „Filtr wyłączony”.
- **Ustawienia → Urządzenie i uprawnienia → wiersz „Filtr klawiatury”** (`SettingsScreen.kt`). Etykieta „Włączony”
  albo przycisk „Włącz”; w opisie lista pluginów korzystających z filtra („Używany przez: …”, dla więcej niż dwóch
  „Używany przez N pluginy”). Wiersz jest ukryty, gdy żaden plugin nie zgłasza reguł. Przy blokadzie urządzenia wiersz
  pokazuje „Zablokowane” i wiersz „Jak to włączyć” (arkusz z poleceniem `adb`; polecenie zastępuje listę włączonych
  usług dostępności, więc przy innych włączonych usługach trzeba dopisać komponent).
- **Przegląd → „Wymaga uwagi”:** wiersz „Filtr klawiatury jest wyłączony” (nazwa pierwszego pluginu i liczba
  pozostałych) prowadzi do wiersza w Ustawienia → Urządzenie i uprawnienia, podświetlonego po wejściu. Pojawia się,
  gdy filtr jest wyłączony, a jakiś plugin zgłasza reguły.
- **Onboarding:** opcjonalny krok „Filtr klawiatury” (tylko gdy są pluginy z regułami).

## Diagnostyka

- `adb shell setprop log.tag.HalKbdFilter DEBUG` — usługa loguje raz na urządzenie jego metadane
  (id, nazwa, VID:PID, descriptor) i czy jest filtrowane. Nigdy nie loguje kodów klawiszy.
- `KeyboardFilter.describeInputDevices(filtered)` — lista `InputDevice` znanych Androidowi
  (bez zdarzeń klawiszy); plugin może ją udostępnić jako metodę diagnostyczną, aby ustalić VID/PID
  urządzenia, z którego faktycznie przychodzą naciśnięcia.
- Gdy żadna klawiatura nie odpowiada urządzeniu, a znaki i tak się pojawiają, są wstrzykiwane programowo:
  `adb shell getevent -l` nie pokaże wtedy `EV_KEY`, a `dumpsys input` pokaże zdarzenia klawiszy. Filtr
  ich nie złapie (patrz wyżej).

## Migracja istniejących filtrów

Plugin mający własną usługę dostępności powinien ją usunąć (klasa, wpis w manifeście, XML, stringi),
nadpisać `getKeyboardFilterRules()` regułą `UsbDevice` ze swoim VID/PID, a pole statusu
(np. `keyboardFilterEnabled`) liczyć przez `KeyboardFilter.isEnabled`. Tak przeszedł SS2222 (PR #9),
który wcześniej miał własną `Ss2222KeyboardFilterService`.

## Urządzenia

### `sunmi.card` — czytnik kart magnetycznych (FLEX 3): niefiltrowalny, plugin przejmuje go po USB

Plugin nie zgłasza reguł — naciśnięć czytnika nie da się pochłonąć filtrem. Wpisywanie zatrzymuje
zamiast tego przejęcie czytnika po USB (niżej).

- Czytnik `1A86:7523` to mostek USB-serial WCH CH340, a nie klawiatura HID: Android nie ma dla niego
  urządzenia wejściowego (`dumpsys input`), a `getevent` nie pokazuje przy przeciągnięciu żadnego `EV_KEY`.
- Dane czyta serwis Sunmi (`com.sunmi.peripheralmanager:CardRemote`, `CardService.onData`; Sunmi
  Peripheral Manager v1.0.64). Po zdekodowaniu karty zawsze wywołuje `sendText` — wstrzykuje znaki
  (z sufiksem `msr_output_suffix`) przez `InputManager.injectInputEvent` na wirtualnej klawiaturze
  (`KeyCharacterMap` -1, `setSource(0x98123456)`) — a dopiero potem `notifyListener` dla słuchaczy
  `CardManager`.
- Wstrzyknięte naciśnięcia omijają usługę dostępności (patrz
  [Czego filtr nie złapie](#czego-filtr-nie-złapie-zdarzeń-wstrzykiwanych-programowo)); zmierzone na
  FLEX 3 przy 26 przeciągnięciach.
- Sunmi nie daje wyłączyć samego wpisywania: `IMsCardControl` ma tylko `get/setMsrOutputSuffix`.
  Ustawienie systemowe `msr_function_enabled=0` sprawia, że `CardRemote` zamyka czytnik i go nie otwiera.
- **Przejęcie po USB:** plugin `sunmi.card` sam obsługuje czytnik (CH340, 9600 8E1) i dekoduje karty;
  `claimInterface(force = true)` udaje się, także gdy trzyma go `CardRemote`, a przeciągnięcia przestają
  być wstrzykiwane. Szczegóły w [plugins.md](plugins.md#plugin-sunmi-card-lib-sunmicardplugin).
  - Serwis Sunmi nie dostaje wtedy danych, więc `CardManager` nie zgłasza przeciągnięć innym aplikacjom.
  - Sunmi nie odbiera czytnika samo z siebie; otwiera go ponownie dopiero po podłączeniu USB, restarcie
    `CardRemote` albo zmianie `msr_function_enabled`. Plugin zauważa utratę interfejsu i po 5 s przejmuje
    czytnik z powrotem; do tego czasu Sunmi znów wpisuje karty.
