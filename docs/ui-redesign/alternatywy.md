# HAL Service — alternatywne podejścia do interfejsu (spike'i)

> Alternatywne kierunki (spike'i) przygotowane wspólnie z modelem projektowym (Claude Fable) po akceptacji kierunku głównego. Makiety to ekrany Compose Material 3 wyrenderowane na JVM na tych samych fałszywych danych co [propozycja główna](README.md). Wróć do [README](README.md).

| S1 „System settings” | S2 „Devices” | S3 „Control room” |
|---|---|---|
| <img src="img/spikes/S1-01-settings-home-phone-light.png" width="260"> | <img src="img/spikes/S2-01-devices-phone-light.png" width="260"> | <img src="img/spikes/S3-02-control-room-phone-light.png" width="260"> |
| <img src="img/spikes/S1-02-settings-two-pane-pos-light.png" width="300"> | <img src="img/spikes/S2-02-devices-supporting-pane-flex3-light.png" width="300"> | <img src="img/spikes/S3-01-control-room-flex3-light.png" width="300"> |


Uzupełnienie do [`specyfikacja.md`](specyfikacja.md) („propozycja główna": 4 destynacje Overview / Hardware / Connections / Access + Settings). Trzy podejścia różnią się **zasadą organizującą**, nie wyglądem. Wszystkie korzystają z tego samego motywu (sekcja 5 propozycji: TonalSpot + nadpisane `primary*`), tych samych komponentów wspólnych (5.7: `StatusLabel`, `Banner`, `CopyableRow`, `CodeBlock`, `DevBadge`, `EmptyState`) i tych samych fake danych (10.1, stan po rundzie 2: 17 pluginów, w tym SS2222; 6 interfejsów; 4 tokeny; „teraz" = 2026-11-30 09:15). Dialog zgody, powiadomienia i onboarding są wspólne dla wszystkich podejść — spike'i dotyczą panelu.

Rozmiary makiet: `phone` 411×891dp, `pos` 1280×800dp, `flex3` 1506×847dp. Bez paska statusu i bez taskbara Sunmi. Makiety: [`img/spikes/`](img/spikes/).

**Podejście odrzucone przed spike'iem: „Live console / activity-first".** Ekran główny jako strumień wywołań, skanów i próśb wymaga danych, których `HalService` dziś nie ma: nie istnieje rejestr wywołań ani lista sesji (brief §4.1 „Brak w UI"). Makieta pokazywałaby funkcję, której nie da się zbudować bez nowego backendu (bufor zdarzeń, polityka retencji, decyzja co wolno logować z payloadów kart i kodów). Do tego panel jest otwierany rzadko („konfiguruj i zapomnij"), więc feed byłby zwykle pusty albo nieaktualny. Wartościowy fragment — „ostatnie zdarzenia" jako jedna karta — jest w S3 oznaczony jako opcjonalny (B).

---

## S1 — „System settings": aplikacja jako ekran ustawień

### 1. Teza

HAL Service to demon, więc jego panel powinien wyglądać i działać jak ekran ustawień Androida: jedna przewijana lista grup z podsumowaniem stanu w każdym wierszu, bez nawigacji dolnej.

### 2. Ocena

**Wygrywa, gdy** głównym użytkownikiem jest serwisant konfigurujący wiele terminali: wzorzec zna z ustawień systemu, wszystko jest na jednej liście, a każdy wiersz mówi, co jest ustawione, zanim się w niego wejdzie. Najprostsze do wyjaśnienia przez telefon („wejdź w Access requests").

**Wady i ryzyka:**
- Status serwisu staje się jednym z wierszy — słabsza odpowiedź na zadanie nr 1 niż karta statusu. Łagodzę to kartą statusu przypiętą nad listą, ale to już odejście od czystego wzorca.
- Każde zadanie to o jeden poziom głębiej niż w propozycji głównej (lista → grupa → obiekt → szczegóły); brak szybkiego przeskoku między np. Plugins i Tokens.
- Dokumentacja API (25 metod, JSON) nie pasuje do metafory ustawień — deweloper dostaje to samo co w propozycji głównej, tylko głębiej.
- Na FLEX 3 dwupanelowe ustawienia zostawiają dużo pustego miejsca na ekranach z krótką treścią.

**Backend:** żaden ponad propozycję główną (te same statyki, polling).

**Koszt względem głównej: S.** Mniej szkieletu (bez `NavigationSuiteScaffold`, jeden `ListDetailPaneScaffold` na całą aplikację); ekrany szczegółów identyczne.

### 3. IA

Zamiast 4 destynacji — jedna lista główna:

```
[karta statusu]
Needs attention (tylko gdy niepuste)
Service         → Connections, Broadcast events, Server settings (DEV)
Hardware        → Plugins, Interfaces
Access          → Tokens, Access requests (super), Device key
This device     → Notifications, Show over other apps, Keyboard filter
About           → wersja, build, web demo
```

| Zadanie | S1 | Główna |
|---|---|---|
| Czy działa / adres | 0 tapnięć (karta statusu) / 1 (Connections) | 0 / 0 |
| Dlaczego plugin nie działa | 2 (Plugins → plugin); podsumowanie „4 with issues" widać od razu | 2 |
| Domyślny provider | 3 (Interfaces → interfejs → strzałka) | 3 |
| Unieważnij token | 4 (Tokens → token → Revoke → potwierdź) | 4 |
| Uprawnienia Androida | 1–2 (wiersz na liście głównej) | 2–3 |
| Eventy broadcast | 2 | 2 |
| Device key | 2 | 2 |

### 4. Makiety

#### [`S1-01-settings-home-phone-light.png`](img/spikes/S1-01-settings-home-phone-light.png)

Dane: serwis running `127.0.0.1:8400`; attention = filtr klawiatury Off + brak providera `light`; overlay i powiadomienia przyznane.

```
Scaffold(topBar = LargeTopAppBar(title = "HAL Service" + DevBadge, scrollBehavior = exitUntilCollapsed))
└ LazyColumn(contentPadding 16dp)
   ├ StatusCard (jak 6.1, kompaktowa): Row(Icon check_circle, Column("Running", "Listening on 127.0.0.1:8400"), OutlinedButton("Stop"))
   ├ SectionHeader "Needs attention"
   ├ ListItem(leading warning, "Keyboard filter is off", supporting "MSR605X Card Reader/Writer and 1 more may type into other apps.", trailing chevron_right)
   ├ ListItem(leading warning, "No provider for \"light\"", supporting "Apps calling light.* will fail.", trailing chevron_right)
   ├ SectionHeader "Service"
   ├ ListItem(leading lan, "Connections", supporting "ws://127.0.0.1:8400/ws · 6 of 7 transports on")
   ├ ListItem(leading cell_tower, "Broadcast events", supporting "Off · 3 events selected")
   ├ ListItem(leading tune, "Server settings" + DevBadge, supporting "Port 8400 · Local only")
   ├ SectionHeader "Hardware"
   ├ ListItem(leading memory, "Plugins", supporting "11 active · 4 with issues · 2 experimental")
   ├ ListItem(leading schema, "Interfaces", supporting "6 interfaces · 1 without a provider")
   ├ SectionHeader "Access"
   ├ ListItem(leading key, "Tokens", supporting "4 active · 1 with full access")
   ├ ListItem(leading admin_panel_settings, "Access requests", supporting "Super permissions: allowed")
   ├ ListItem(leading password, "Device key", supporting "On")
   ├ SectionHeader "This device"
   ├ ListItem(leading notifications, "Notifications", supporting "Allowed")
   ├ ListItem(leading layers, "Show over other apps", supporting "Allowed")
   ├ ListItem(leading keyboard, "Keyboard filter", supporting "Off", trailing StatusLabel(Warning, "Off"))
   └ ListItem(leading info, "About", supporting "Version 0.0.13 (16) · Generic · Development")
```

`LargeTopAppBar` jest tu uzasadniony (w propozycji głównej był small): to jedyny ekran najwyższego poziomu, a zwijany duży tytuł jest częścią wzorca ustawień. Wiersze bez chevronów poza attention — w ustawieniach M3 cały wiersz jest celem, chevron jest zbędny.

```
┌──────────────────────────────┐
│                              │
│ HAL Service [DEV]            │
├──────────────────────────────┤
│┌────────────────────────────┐│
││ ✔ Running           [Stop] ││
││   Listening on             ││
││   127.0.0.1:8400           ││
│└────────────────────────────┘│
│ Needs attention              │
│ ⚠ Keyboard filter is off   › │
│   MSR605X… and 1 more may…   │
│ ⚠ No provider for "light"  › │
│   Apps calling light.* will… │
│ Service                      │
│ ▢ Connections                │
│   ws://127.0.0.1:8400/ws · … │
│ ▢ Broadcast events           │
│   Off · 3 events selected    │
│ ▢ Server settings [DEV]      │
│   Port 8400 · Local only     │
│ Hardware                     │
│ ▢ Plugins                    │
│   11 active · 4 with issues… │
│ ▢ Interfaces                 │
│   6 interfaces · 1 without … │
│ Access                       │
│ ▢ Tokens                     │
│   4 active · 1 with full ac… │
└──────────────────────────────┘
```

#### [`S1-02-settings-two-pane-pos-light.png`](img/spikes/S1-02-settings-two-pane-pos-light.png)

Dwupanelowe ustawienia (wzorzec ustawień Androida na tabletach): lewy panel = lista główna z S1-01 (360dp, bez karty attention rozwiniętej — wiersze attention zostają), prawy = wybrana grupa. Stan: wybrane „Interfaces", w prawym panelu lista interfejsów z 10.1 (Light z „No provider" na górze).

```
Row
├ Surface(width 360dp, color surfaceContainerLow)
│  └ LazyColumn: TopAppBar-like header "HAL Service" + DevBadge; StatusCard kompaktowa; lista jak S1-01;
│     wybrany wiersz: ListItem(colors = secondaryContainer, shape = large)
├ VerticalDivider
└ Column(padding 24dp, widthIn(max = 840dp))
   ├ Text "Interfaces" (headlineSmall)
   ├ Text "Contracts that several plugins can implement. The top provider that is on and ready handles calls." (bodyMedium, onSurfaceVariant)
   └ ListItem × 6 (jak 6.5): Light [No provider] · Barcode Scanner · Demo · Magnetic Card Reader · Printer · Scale
```

Tap w interfejs zastępuje treść prawego panelu szczegółami (z przyciskiem wstecz w nagłówku panelu) — lewy panel zostaje.

```
┌──────────────────────┬─────────────────────────────────────────────────────────┐
│ HAL Service [DEV]    │ Interfaces                                              │
│ ┌──────────────────┐ │ Contracts that several plugins can implement. The top…  │
│ │ ✔ Running [Stop] │ │                                                         │
│ └──────────────────┘ │ (⬡) Light                              [⛔ No provider] │
│ Needs attention      │     light · 0 of 1 providers ready                      │
│ ⚠ Keyboard filter…   │ (⬡) Barcode Scanner                                     │
│ ⚠ No provider "li…   │     barcodeScanner · Default: Sunmi Scanner · 1 of 1    │
│ Service              │ (⬡) Demo                                                │
│ ▢ Connections        │     demo · Default: [Demo] Alpha (uppercase) · 2 of 2   │
│ ▢ Broadcast events   │ (⬡) Magnetic Card Reader                                │
│ ▢ Server settings    │     magneticCardReader · Default: MSR605X… · 2 of 2     │
│ Hardware             │ (⬡) Printer                                             │
│ ▢ Plugins            │     printer · Default: Sunmi Printer · 3 of 5           │
│▐▢ Interfaces        ▌│ (⬡) Scale                                               │
│ Access               │     scale · Default: Dymo M10 Postal Scale · 1 of 1     │
│ ▢ Tokens             │                                                         │
└──────────────────────┴─────────────────────────────────────────────────────────┘
```

### 5. Co przenieść do propozycji głównej

- **Podsumowanie stanu w każdym wierszu nawigacyjnym** („Off · 3 events selected", „4 active · 1 with full access") — w głównej mają to tylko trzy wiersze Summary na Overview; warto to samo dać wierszom Settings i Connections.
- **Sekcja „This device" na jednym poziomie z resztą** — w głównej uprawnienia Androida są za ikoną zębatki; jeśli testy pokażą, że serwisanci jej nie znajdują, przenieść Device setup na Overview jako stałą kartę.
- Krótki opis pod tytułem ekranu („Contracts that several plugins can implement…") — tani sposób na wyjaśnienie pojęć plugin/interface/provider.

---

## S2 — „Devices": sprzęt jako obiekt główny

### 1. Teza

Użytkownik myśli „drukarka nie drukuje", nie „provider interfejsu printer jest unavailable" — więc ekranem głównym jest siatka urządzeń, a pluginy i interfejsy są szczegółem urządzenia.

### 2. Ocena

**Wygrywa, gdy** panel ma służyć serwisantom i właścicielom, a nie tylko deweloperom: odpowiedź na zadanie nr 3 („dlaczego X nie działa") jest na ekranie głównym, a wybór domyślnego providera staje się pytaniem „którą drukarką drukować" — zrozumiałym bez słownika HAL. Dobrze skaluje się na FLEX 3 (siatka + panel boczny).

**Wady i ryzyka:**
- **Backend nie ma pojęcia „urządzenie".** Kafle wyprowadzam heurystyką: jeden kafel na interfejs (jego nazwa i providerzy) plus sekcja „Other hardware" dla pluginów, które nie implementują żadnego interfejsu. To działa dla 6 interfejsów z 10.1, ale plugin implementujący dwa interfejsy pojawi się w dwóch kaflach, a realne pluginy Sunmi (Cash Drawer, LCD, Customer Screen) trafią do „Other", jeśli nie mają interfejsu — siatka może wyjść w połowie „inna".
- Ikona kafla wymaga mapy `interfaceId → ikona` utrzymywanej w aplikacji (fallback `memory`).
- Deweloper szukający konkretnego `pluginId` musi wiedzieć, pod którym urządzeniem jest plugin; potrzebny pełny spis pluginów jako widok dodatkowy.
- Kafel „Printer: Ready" mówi o routingu, nie o papierze w drukarce — ryzyko, że użytkownik odczyta go jako stan fizyczny.

**Backend:** żaden do samej siatki (dane z `getAllInterfaceImplementors`, `getPluginInfo`). Opcjonalnie pole kategorii/ikony w deskryptorze interfejsu, żeby nie utrzymywać mapy w UI.

**Koszt: M.** Nowy ekran główny, nowy widok szczegółów urządzenia i warstwa mapowania; Access i Connections bez zmian.

### 3. IA

Trzy destynacje zamiast czterech: **Devices** (ikona `devices_other`, zawiera status serwisu jako pasek u góry), **Connections**, **Access**; Settings w app barze. Overview znika — jego rolę przejmuje nagłówek Devices. Spis wszystkich pluginów: akcja „All plugins" w app barze Devices (lista z 6.3).

| Zadanie | S2 | Główna |
|---|---|---|
| Czy działa / adres | 0 (pasek statusu) / 1 (Connections) | 0 / 0 |
| Dlaczego drukarka nie działa | 0–1 (stan na kaflu; tap = przyczyna) | 2 |
| Domyślny provider | 2 (kafel → strzałka) | 3 |
| Unieważnij token | 4 | 4 |
| Uprawnienia Androida | 2–3 | 2–3 |
| Dokumentacja metody pluginu | 3–4 (kafel → provider → Methods → metoda) | 3 |

### 4. Makiety

#### [`S2-01-devices-phone-light.png`](img/spikes/S2-01-devices-phone-light.png)

```
Scaffold(topBar = TopAppBar("Devices" + DevBadge, actions = [IconButton(list, cd "All plugins"), IconButton(settings)]),
         bottomBar = NavigationBar(Devices ▣ | Connections | Access))
└ LazyVerticalGrid(columns = Adaptive(minSize 160dp), contentPadding 16dp, spacing 12dp)
   ├ item(span = full): ServiceStrip — Surface(color successContainer, shape large)
   │     Row(Icon check_circle, Text "Running · 127.0.0.1:8400" (mono dla adresu), TextButton("Stop"))
   ├ item(span = full): SectionHeader "Devices"
   ├ DeviceTile × 6
   ├ item(span = full): SectionHeader "Other hardware"
   └ ListItem × n (pluginy bez interfejsu, jak 6.3)
```

`DeviceTile` = `OutlinedCard(onClick)`, wysokość min 132dp, padding 16dp:
- `Icon` 32dp w kółku 48dp `secondaryContainer` (`print`, `barcode_scanner`, `credit_card`, `scale`, `lightbulb`, `science`);
- `Text` nazwa (`titleMedium`): „Printer";
- `Text` (`bodySmall`, `onSurfaceVariant`): „Sunmi Printer" (domyślny provider) + „+2 more" gdy gotowych jest więcej;
- `StatusLabel` na dole: Ok „Ready" | Error „No provider" | Neutral „Not connected".
- semantyka scalona: „Printer, ready, default Sunmi Printer, 3 of 5 providers".

Dane kafli (z 10.1): Printer — Sunmi Printer, +2 more, Ready · Barcode Scanner — Sunmi Scanner, Ready · Magnetic Card Reader — MSR605X Card Reader/Writer, +1 more, Ready, dodatkowo `StatusLabel(Warning, keyboard, "Filter off")` · Scale — Dymo M10 Postal Scale, Ready · Light — „Sunmi Status Light not connected", **No provider** · Demo — [Demo] Alpha (uppercase), +1 more, Ready. Other hardware: Sunmi Device Info, Sunmi: SS2222 USB Scanner, Sunmi Kiosk Mode [Experimental], Sunmi Network Config [Experimental · off], Sunmi NFC [Not supported]. Kafle z problemem sortowane na początek (Light pierwszy).

```
┌──────────────────────────────┐
│ Devices [DEV]           ☰  ⚙ │
├──────────────────────────────┤
│ ╭──────────────────────────╮ │
│ │ ✔ Running · 127.0.0.1:   │ │
│ │   8400             Stop  │ │
│ ╰──────────────────────────╯ │
│ Devices                      │
│ ┌────────────┐┌────────────┐ │
│ │ (💡)       ││ (🖨)       │ │
│ │ Light      ││ Printer    │ │
│ │ Sunmi Stat…││ Sunmi Prin…│ │
│ │ not connec…││ +2 more    │ │
│ │[⛔No provid]││ [✔ Ready]  │ │
│ └────────────┘└────────────┘ │
│ ┌────────────┐┌────────────┐ │
│ │ (▥)        ││ (▭)        │ │
│ │ Barcode    ││ Magnetic   │ │
│ │ Scanner    ││ Card Reader│ │
│ │ Sunmi Scan…││ MSR605X… +1│ │
│ │ [✔ Ready]  ││[✔Ready][⌨⚠]│ │
│ └────────────┘└────────────┘ │
│ ┌────────────┐┌────────────┐ │
│ │ Scale      ││ Demo       │ │
├──────────────────────────────┤
│  ▣Devices   ▢Connect  ▢Access│
└──────────────────────────────┘
```

#### [`S2-02-devices-supporting-pane-flex3-light.png`](img/spikes/S2-02-devices-supporting-pane-flex3-light.png)

Wzorzec **supporting pane** (`SupportingPaneScaffold`): siatka zostaje widoczna, a wybrane urządzenie otwiera się w panelu bocznym 480dp. Stan: wybrany kafel Printer.

```
Row
├ NavigationRail(Devices ▣, Connections, Access; header: kafel marki + DevBadge)
├ Column(weight 1f): TopAppBar("Devices", actions); LazyVerticalGrid(Adaptive(200dp)) — ServiceStrip, 6 kafli (4 w rzędzie), Other hardware (2 kolumny ListItem)
│     wybrany kafel: OutlinedCard(border = 2dp primary, containerColor = secondaryContainer)
└ Surface(width 480dp, color surfaceContainerLow) — DevicePane
     ├ Row: Icon print 40dp · Column("Printer" headlineSmall, mono "printer · v1") · IconButton(close)
     ├ StatusLabel(Ok, "Ready") · Text "3 of 5 providers ready"
     ├ SectionHeader "Used for printing"       ← zamiast „Order"
     ├ Text(bodySmall) "Apps print on the first one that is on and connected."
     ├ ProviderRow × 4 (jak 6.6, strzałki w Row): Sunmi Printer [★ Default] on · Bluetooth ESC/POS Printer on · USB ESC/POS Printer off · Legacy Serial Printer on [Not connected]
     ├ SectionHeader "Not supported on this device" → Sunmi Label Printer [Not supported]
     └ ListItem(leading code, "API reference", supporting "5 methods · escpos, tspl, zpl, image, cut", trailing chevron_right)   → pełny Interface detail (6.6, zakładka Methods)
```

```
┌────┬───────────────────────────────────────────────────────┬───────────────────────────────┐
│[H] │ Devices [DEV]                                    ☰  ⚙ │ 🖨 Printer                  ✕ │
│DEV │ ╭ ✔ Running · 127.0.0.1:8400                  Stop ╮  │    printer · v1               │
│    │ Devices                                               │ [✔ Ready] 3 of 5 providers…   │
│ ▣  │ ┌──────────┐┏━━━━━━━━━━┓┌──────────┐┌──────────┐      │ Used for printing             │
│Devi│ │ Light    │┃ Printer  ┃│ Barcode  ││ Magnetic │      │ Apps print on the first one…  │
│    │ │ Sunmi St…│┃ Sunmi Pr…┃│ Scanner  ││ Card Rea…│      │ ↑ ↓ [★ Default]               │
│ ▢  │ │[⛔No pro]│┃ [✔Ready] ┃│ [✔Ready] ││ [✔Ready] │      │     Sunmi Printer       (●━)  │
│Conn│ └──────────┘┗━━━━━━━━━━┛└──────────┘└──────────┘      │     Built-in · Ready          │
│    │ ┌──────────┐┌──────────┐                              │ ↑ ↓ Bluetooth ESC/POS…  (●━)  │
│ ▢  │ │ Scale    ││ Demo     │                              │ ↑ ↓ USB ESC/POS Printer (━○)  │
│Acce│ │ [✔Ready] ││ [✔Ready] │                              │ ↑ ↓ Legacy Serial…      (●━)  │
│    │ └──────────┘└──────────┘                              │     [⏻ Not connected]         │
│    │ Other hardware                                        │ Not supported on this device  │
│    │ (▢) Sunmi Device Info      (▢) Sunmi: SS2222 USB…     │     Sunmi Label Printer       │
│    │ (▢) Sunmi Kiosk Mode [Exp] (▢) Sunmi Network… [Exp·off│ ‹› API reference            › │
└────┴───────────────────────────────────────────────────────┴───────────────────────────────┘
```

### 5. Co przenieść do propozycji głównej

- **Nazwy i ikony urządzeń zamiast surowych `interfaceId`** na liście Interfaces i w dialogu zgody (mapa ikon już jest potrzebna w `PermissionList`, 6.10) — bez kosztu.
- **Język zadaniowy w ekranie providerów**: „Used for printing — apps print on the first one that is on and connected" zamiast „Order / Calls to printer.* go to…". Wersję techniczną zostawić jako drugie zdanie.
- **Interfejsy z problemem na Overview jako kafle** zamiast jednego wiersza „No provider for light" — jeśli właściciel chce bardziej „sprzętowego" Overview, siatka 6 kafli może zastąpić wiersz „Interfaces" w SummaryCard.
- Supporting pane (zamiast list-detail) dla interfejsów na FLEX 3 — siatka zostaje w kontekście.

---

## S3 — „Control room": jeden ekran dla dużego terminala

### 1. Teza

Na ekranie 1506×847dp wszystko, co potrzebne w 90% wizyt, mieści się naraz: status, sprawy do załatwienia, sprzęt, dostęp i połączenia jako siatka kart M3, bez nawigacji — tap w kartę otwiera szczegóły.

### 2. Ocena

**Wygrywa, gdy** terminal stoi w serwisie albo na ladzie i ktoś ma jednym spojrzeniem ocenić, czy wszystko jest w porządku: zero tapnięć dla sześciu z dwunastu top tasks w wersji „sprawdź", jeden tap dla najczęstszych akcji (przełączniki transportów i revoke są na kartach).

**Wady i ryzyka:**
- **Nie skaluje się w dół.** Na telefonie ten sam układ to jedna długa kolumna kart (makieta S3-02) — gorsza od propozycji głównej, bo wszystko jest na jednym przewijanym ekranie bez skrótów. Wymaga więc drugiego układu dla compact, czyli de facto dwóch aplikacji.
- **Nie skaluje się w górę z danymi.** Karty mają stałą pojemność (6 interfejsów, 4 tokeny, 7 transportów mieszczą się; 17 pluginów już nie — karta Hardware pokazuje interfejsy i tylko liczniki pluginów). Realny flavour sunmi ma więcej pluginów i dłuższe nazwy; każda karta potrzebuje reguły „+N more".
- Gęstość: cele dotykowe na kartach (Switch, Revoke) blisko siebie — ryzyko pomyłek w rękawiczkach; revoke i tak wymaga dialogu.
- Brak nawigacji = brak miejsca na rzeczy rzadkie (Server settings, Device key, About) — lądują w menu `more_vert`, czyli nawigacja wraca tylnymi drzwiami.
- Na 1280×800 siatka 3×2 jest ciasna (karty ~390×330dp); komfortowo dopiero od ~1400dp.

**Backend:** żaden dla kart z makiety. Karta „Recent activity" (ostatnie prośby i wywołania) wymagałaby bufora zdarzeń — (B), w makiecie jej nie ma.

**Koszt: M** jako dodatkowy układ nad propozycją główną (dashboard tylko dla szerokości ≥ 1200dp, reszta bez zmian); **L** jako samodzielna aplikacja (drugi układ dla telefonu od zera).

### 3. IA

Brak destynacji. Jeden ekran `Dashboard`; szczegóły (plugin, interfejs, token, broadcast events, server settings) otwierają się jako pełnoekranowe ekrany drugiego poziomu z 6.x propozycji głównej albo — dla tokenu i interfejsu — w `ModalBottomSheet`/panelu bocznym. Rzadkie rzeczy: `more_vert` → Device key, Server settings, About, Open web demo.

| Zadanie | S3 (flex3) | Główna |
|---|---|---|
| Czy działa / adres | 0 / 0 | 0 / 0 |
| Dlaczego plugin nie działa | 0 (licznik i interfejs z problemem) + 1–2 do przyczyny | 2 |
| Domyślny provider | 2 (wiersz interfejsu → strzałka) | 3 |
| Unieważnij token | 2 (Revoke na karcie → potwierdź) | 4 |
| Uprawnienia Androida | 1 (przycisk na karcie Attention) | 2–3 |
| Włącz/wyłącz transport | 1 | 2 |
| Eventy broadcast | 2 | 2 |
| Device key | 2 (menu → Device key) | 2 |

### 4. Makiety

#### [`S3-01-control-room-flex3-light.png`](img/spikes/S3-01-control-room-flex3-light.png)

```
Scaffold(topBar = TopAppBar(title = Row(kafel marki 32dp, "HAL Service", DevBadge),
                            actions = [StatusLabel(Ok, "Running"), OutlinedButton("Stop"), IconButton(more_vert)]))
└ Row(padding 24dp, spacedBy 16dp)  — 3 kolumny równej szerokości (~470dp), każda Column(spacedBy 16dp)
   ├ Kolumna 1
   │   ├ Card(filled, successContainer) "Service"
   │   │     "Running" headlineSmall · "Listening on 127.0.0.1:8400"
   │   │     CopyableRow("WebSocket", "ws://127.0.0.1:8400/ws") · CopyableRow("HTTP API", "http://127.0.0.1:8400/api")
   │   └ OutlinedCard "Needs attention · 2"
   │         ListItem(warning, "Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", trailing FilledTonalButton("Turn on"))
   │         ListItem(warning, "No provider for \"light\"", "Apps calling light.* will fail.", trailing chevron_right)
   ├ Kolumna 2
   │   └ OutlinedCard "Hardware" (trailing w nagłówku: TextButton("All 17 plugins"))
   │         Row StatusLabel × 4: Ok "11 active" · Warning "2 experimental" · Neutral "2 not connected" · Error "2 not supported"
   │         HorizontalDivider
   │         ListItem × 6 (dwuliniowe, gęste): leading ikona urządzenia; headline "Printer"; supporting "Sunmi Printer · 3 of 5 ready"; trailing chevron_right
   │             Light: supporting "0 of 1 ready", trailing StatusLabel(Error, "No provider")
   └ Kolumna 3
       ├ OutlinedCard "Access · 4 tokens" (nagłówek: TextButton("Sign-in settings"))
       │     ListItem × 4: leading ikona typu; headline nazwa; supporting "3 permissions · 21 h" | "Full access · never expires" | "Service methods only · 1 h" | "8 permissions · 23 days";
       │                   trailing IconButton(key_off, cd "Revoke access for …")
       └ OutlinedCard "Connections"
             FlowRow wierszy kompaktowych (2 kolumny): "AIDL" ✔ · "WebSocket" ✔ · "HTTP REST" ✔ · "Android Intent" Switch(on) · "WebSocket events" Switch(on) · "Android Broadcast" Switch(off) + TextButton("3 events")
```

Każda karta ma `SectionHeader` jako tytuł i jest przewijana wewnętrznie tylko w ostateczności; nadmiar = wiersz „+N more" prowadzący do pełnej listy. Wysokość ekranu 847dp − app bar 64 − paddingi 48 = ~735dp na kolumnę; kolumna 2 (nagłówek + chipy + 6 × 64dp) ≈ 520dp — mieści się.

```
┌──────────────────────────────────────────────────────────────────────────────────────────────┐
│ [H] HAL Service [DEV]                                              [✔ Running]  [■ Stop]   ⋮ │
├──────────────────────────────┬───────────────────────────────┬───────────────────────────────┤
│ ┌ Service ─────────────────┐ │ ┌ Hardware ── All 17 plugins ┐ │ ┌ Access · 4 tokens ───────┐ │
│ │ Running                  │ │ │[✔11 active][⚠2 experim.]  │ │ │ 🌐 pos-frontend        ⚿̸ │ │
│ │ Listening on             │ │ │[⏻2 not conn][⛔2 not supp]│ │ │    3 permissions · 21 h   │ │
│ │ 127.0.0.1:8400           │ │ │───────────────────────────│ │ │ 🤖 Acme Cashier        ⚿̸ │ │
│ │ WEBSOCKET                │ │ │ 💡 Light    [⛔No provider]│ │ │    Full access · never…   │ │
│ │ ws://127.0.0.1:8400/ws ⧉ │ │ │    0 of 1 ready           │ │ │ 🌐 dev-portal-test     ⚿̸ │ │
│ │ HTTP API                 │ │ │ ▥ Barcode Scanner       › │ │ │    Service methods only…  │ │
│ │ http://127.0.0.1:8400… ⧉ │ │ │    Sunmi Scanner · 1 of 1 │ │ │ ▤ label-printer-bridge ⚿̸ │ │
│ └──────────────────────────┘ │ │ ⚗ Demo                  › │ │ │    8 permissions · 23 d   │ │
│ ┌ Needs attention · 2 ─────┐ │ │    [Demo] Alpha… · 2 of 2 │ │ └───────────────────────────┘ │
│ │ ⚠ Keyboard filter is off │ │ │ ▭ Magnetic Card Reader  › │ │ ┌ Connections ─────────────┐ │
│ │   MSR605X… and 1 more    │ │ │    MSR605X… · 2 of 2      │ │ │ AIDL ✔        WebSocket ✔ │ │
│ │              [Turn on]   │ │ │ 🖨 Printer               › │ │ │ HTTP REST ✔   Intent (●━) │ │
│ │ ⚠ No provider for "light"│ │ │    Sunmi Printer · 3 of 5 │ │ │ WS events (●━)            │ │
│ │   Apps calling light.* › │ │ │ ⚖ Scale                 › │ │ │ Broadcast (━○)  3 events  │ │
│ └──────────────────────────┘ │ │    Dymo M10… · 1 of 1     │ │ └───────────────────────────┘ │
│                              │ └───────────────────────────┘ │                               │
└──────────────────────────────┴───────────────────────────────┴───────────────────────────────┘
```

#### [`S3-02-control-room-phone-light.png`](img/spikes/S3-02-control-room-phone-light.png)

Ten sam ekran na telefonie — pokazuje słabość podejścia. Te same karty w jednej kolumnie (`LazyColumn`, padding 16dp, odstęp 12dp), w kolejności: Service → Needs attention → Hardware → Access → Connections. App bar: „HAL Service" + DevBadge, akcja `more_vert`; „Stop" wraca do karty Service. Viewport makiety kończy się w połowie karty Hardware; Access i Connections są 2 ekrany niżej.

```
┌──────────────────────────────┐
│ HAL Service [DEV]          ⋮ │
├──────────────────────────────┤
│┌ Service ──────────────────┐ │
││ ✔ Running          [Stop] │ │
││ Listening on 127.0.0.1:…  │ │
││ ws://127.0.0.1:8400/ws  ⧉ │ │
││ http://127.0.0.1:8400/… ⧉ │ │
│└───────────────────────────┘ │
│┌ Needs attention · 2 ──────┐ │
││ ⚠ Keyboard filter is off  │ │
││   MSR605X… and 1 more     │ │
││                [Turn on]  │ │
││ ⚠ No provider for "light"›│ │
│└───────────────────────────┘ │
│┌ Hardware ─ All 17 plugins ┐ │
││[✔11 active][⚠2 experim.]  │ │
││[⏻2 not conn][⛔2 not sup] │ │
││ 💡 Light   [⛔No provider] │ │
││ ▥ Barcode Scanner       › │ │
││ ⚗ Demo                  › │ │
└──────────────────────────────┘
```

### 5. Co przenieść do propozycji głównej

- **Overview na szerokich ekranach jako siatka 3 kolumn** zamiast dzisiejszych 2: na FLEX 3 propozycja główna zostawia po ~190dp pustych marginesów; trzecia kolumna może pokazać interfejsy (z S2) albo tokeny. To najtańszy sposób, żeby zabrać z S3 „wszystko naraz" bez utraty nawigacji.
- **Akcje wprost na karcie attention** („Turn on", „Allow") zamiast samego chevronu — o jeden tap mniej dla uprawnień Androida. W głównej po rundzie 2 są same chevrony; warto przywrócić przycisk tam, gdzie akcja jest jednoznaczna i prowadzi do ustawień systemu.
- **Status i Stop w app barze na expanded** — widoczne z każdej destynacji, nie tylko z Overview.
- Liczniki stanu pluginów jako rząd `StatusLabel` (zamiast zdania „11 active · 2 experimental · …").

---

## Porównanie

Skala: ●●● dobrze, ●●○ średnio, ●○○ słabo. Oceny to osąd projektowy recenzenta, bez testów z użytkownikami.

| Kryterium | Główna (4 destynacje) | S1 Settings | S2 Devices | S3 Control room |
|---|---|---|---|---|
| Szybkość top tasks | ●●○ status 0 tapnięć, reszta 2–4 | ●●○ jak główna, bez skrótów między grupami | ●●● diagnoza sprzętu i provider o 1 tap bliżej | ●●● na flex3; ●○○ na telefonie |
| Uczenie się | ●●○ cztery pojęcia do poznania | ●●● wzorzec znany z systemu | ●●● język urządzeń; ●●○ dla dewelopera szukającego `pluginId` | ●●○ wszystko widać, ale gęsto |
| Dopasowanie do POS / FLEX 3 | ●●● rail + list-detail | ●●○ dwa panele, dużo pustego | ●●● siatka + supporting pane | ●●● dla ≥ 1400dp; ●●○ dla 1280 |
| Dopasowanie do telefonu | ●●● | ●●● | ●●● | ●○○ |
| Zgodność z M3 | ●●● | ●●● | ●●● (supporting pane, cards) | ●●○ dashboard bez nawigacji to wzorzec dopuszczalny, ale nie kanoniczny; gęste akcje na kartach |
| Koszt | bazowy | S (mniej niż główna) | M | M jako dodatek / L samodzielnie |
| Ryzyko backendowe | niskie | niskie | średnie — brak encji „urządzenie", heurystyka interfejs → kafel | niskie (bez karty aktywności) |

## Rekomendacja

**Zostać przy propozycji głównej i wzbogacić ją o trzy elementy ze spike'ów; żadnego spike'a nie wdrażać w całości.**

- S1 jest najtańszy i najłatwiejszy do nauczenia, ale oddaje to, co główna robi najlepiej: status i sprawy do załatwienia jako pierwszy ekran oraz przeskok między obszarami jednym tapnięciem. Nie widzę zadania, które S1 rozwiązuje wyraźnie lepiej.
- S2 ma najlepszą odpowiedź na „dlaczego X nie działa", ale opiera się na pojęciu, którego backend nie ma. Z fake danymi wygląda czysto; z realnym flavourem sunmi połowa sprzętu może wylądować w „Other hardware". Warto do niego wrócić, jeśli deskryptor interfejsu dostanie kategorię/ikonę i jeśli badania potwierdzą, że panelu używają nietechniczni serwisanci.
- S3 wygrywa tylko na jednym rozmiarze ekranu i wymaga osobnego układu dla telefonu.

Do propozycji głównej proponuję przenieść (w kolejności wartości do kosztu):
1. Z S3: Overview w 3 kolumnach na szerokości ≥ 1200dp, z trzecią kolumną interfejsów; status + Stop w app barze na expanded.
2. Z S2: nazwy i ikony urządzeń zamiast surowych `interfaceId` oraz język zadaniowy w ekranie providerów („Used for printing").
3. Z S1: podsumowanie stanu w każdym wierszu nawigacyjnym.

Decyzja dla właściciela: czy przywrócić przyciski akcji na karcie „Needs attention" (S3) — po rundzie 2 są tam same chevrony dla spójności; przyciski oszczędzają tap, ale mieszają dwa wzorce w jednej liście.

## Lista makiet

| Plik | Podejście | Co pokazuje |
|---|---|---|
| [`S1-01-settings-home-phone-light.png`](img/spikes/S1-01-settings-home-phone-light.png) | S1 | Lista główna ustawień z kartą statusu i podsumowaniami |
| [`S1-02-settings-two-pane-pos-light.png`](img/spikes/S1-02-settings-two-pane-pos-light.png) | S1 | Dwa panele: lista główna + Interfaces |
| [`S2-01-devices-phone-light.png`](img/spikes/S2-01-devices-phone-light.png) | S2 | Siatka urządzeń, pasek serwisu, 3 destynacje |
| [`S2-02-devices-supporting-pane-flex3-light.png`](img/spikes/S2-02-devices-supporting-pane-flex3-light.png) | S2 | Siatka + panel boczny Printer z kolejnością providerów |
| [`S3-01-control-room-flex3-light.png`](img/spikes/S3-01-control-room-flex3-light.png) | S3 | Jeden ekran, 3 kolumny kart |
| [`S3-02-control-room-phone-light.png`](img/spikes/S3-02-control-room-phone-light.png) | S3 | Ten sam ekran na telefonie (słabość podejścia) |
