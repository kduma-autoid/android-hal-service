# HAL Service — dwie koncepcje v2

> Dwie koncepcje v2 przygotowane wspólnie z modelem projektowym (Claude Fable) na podstawie feedbacku właściciela: zakładki zostają, długa lista z S1 jako ekran startowy odpada, a w „Needs attention” są same strzałki (wiersz to link do miejsca, gdzie problem się naprawia). Obie wdrażają trzy rekomendacje z [alternatyw](alternatywy.md). Wróć do [README](README.md).

| | A „Main v2” (rekomendowana) | B „Devices” |
|---|---|---|
| Overview, FLEX 3 | <img src="img/v2/V2A-02-overview-flex3-light.png" width="380"> | <img src="img/v2/V2B-02-overview-flex3-light.png" width="380"> |
| Hardware, FLEX 3 | <img src="img/v2/V2A-03-hardware-interfaces-flex3-light.png" width="380"> | <img src="img/v2/V2B-03-hardware-devices-flex3-light.png" width="380"> |
| Overview, telefon | <img src="img/v2/V2A-01-overview-phone-light.png" width="220"> | <img src="img/v2/V2B-01-overview-phone-light.png" width="220"> |
| Providerzy, telefon | <img src="img/v2/V2A-04-interface-providers-phone-light.png" width="220"> | <img src="img/v2/V2B-04-device-providers-phone-light.png" width="220"> |
| Ciemny motyw | <img src="img/v2/V2A-05-overview-flex3-dark.png" width="380"> | <img src="img/v2/V2B-05-hardware-devices-phone-dark.png" width="220"> |


Obie koncepcje to ewolucja propozycji głównej ([`specyfikacja.md`](specyfikacja.md)): 4 destynacje w `NavigationBar`/`NavigationRail`, zakładki wewnątrz destynacji, karta „Needs attention" z samymi chevronami. Obie wdrażają trzy rekomendacje ze spike'ów ([`alternatywy.md`](alternatywy.md)); różnią się tym, **jak daleko** je doprowadzają.

Ustalenia właściciela przyjęte jako wiążące:
- zakładki zostają; jedna długa lista jako ekran startowy (S1) odrzucona;
- w „Needs attention" nie ma przycisków akcji — cały wiersz jest linkiem do miejsca, w którym problem się naprawia, z chevronem.

Wspólne dla A i B: motyw (5.1), komponenty (5.7), fake dane z 10.1 po rundzie 2 (17 pluginów: 11 active, 2 experimental, 2 not connected, 2 not supported; 6 interfejsów; 4 tokeny, 1 z pełnym dostępem; 7 transportów, 6 włączonych; filtr klawiatury Off; overlay i powiadomienia przyznane), dialog zgody, powiadomienia, onboarding, Connections, Access. Rozmiary: `phone` 411×891dp, `flex3` 1506×847dp. Makiety: [`img/v2/`](img/v2/).

## 0. Elementy wspólne obu koncepcji

### 0.1 „Needs attention" — wiersz jako link

`ListItem(leadingContent = Icon(warning, tint = warning), headlineContent, supportingContent, trailingContent = Icon(chevron_right))`, cały wiersz `clickable(onClickLabel = "Open <target>")`. Bez `TextButton`, bez `FilledTonalButton`.

| Wiersz (headline / supporting) | Cel nawigacji | Co widać po wejściu |
|---|---|---|
| Notifications are off / You won't see access requests. | Settings → Device setup | wiersz Notifications z przyciskiem „Allow" |
| Can't show requests over other apps / Access requests will arrive as notifications instead. | Settings → Device setup | wiersz Show over other apps z „Allow" |
| Keyboard filter is off / MSR605X Card Reader/Writer and 1 more may type into other apps. | Settings → Device setup | wiersz Keyboard filter z „Turn on" |
| Light has no working provider / Sunmi Status Light is not connected. Apps calling light.* will fail. | **A:** Hardware → Interfaces → Light → Providers · **B:** Hardware → Devices → Light | lista providerów z przyczyną |
| Service is reachable from the network / Any device on this network can connect. | Connections → Server settings (DEV) | checkbox „Allow connections from the network" |

Po wejściu z linku docelowy wiersz jest przewinięty do widoku i jednorazowo podświetlony (`secondaryContainer`, wygaszenie po 2 s) — użytkownik widzi, o który element chodziło. Akcja systemowa (prośba o uprawnienie, ustawienia Androida) jest dopiero na ekranie docelowym, więc „Needs attention" nigdy samo nie otwiera ustawień systemu.

Zmiana względem propozycji głównej: wiersz o interfejsie używa nazwy urządzenia („Light"), nie `"light"`, i podaje przyczynę (który provider i dlaczego).

### 0.2 Nazwy i ikony urządzeń (z S2)

Mapa w aplikacji `interfaceId → ikona`: `printer` → `print`, `barcodeScanner` → `barcode_scanner`, `magneticCardReader` → `credit_card`, `scale` → `scale`, `light` → `lightbulb`, `demo` → `science`; nieznany → `schema`. Nazwa: z deskryptora definera („[Interface] Printer" → „Printer"); brak → `interfaceId`. Surowe id zostaje jako tekst mono w drugiej linii.

### 0.3 Status i Stop w app barze na szerokich ekranach (z S3)

Od szerokości 840dp `TopAppBar.actions` każdej destynacji głównej: `StatusLabel(Ok, "Running")` · `OutlinedButton("Stop")` · `IconButton(settings)`. Stany: Stopped → `StatusLabel(Neutral, "Stopped")` + `Button("Start service")`; Starting → `StatusLabel(Neutral, "Starting…")` + przycisk disabled. Na compact app bar bez zmian (status jest w karcie na Overview) — na 411dp tytuł, DEV, etykieta i przycisk się nie mieszczą.

---

## Koncepcja A — „Main v2": minimalna, bezpieczna

### Teza

Struktura i ekrany propozycji głównej zostają; rekomendacje wchodzą jako dopracowanie treści i jeden nowy układ Overview dla ≥ 1200dp. Żadnego nowego pojęcia w IA i żadnej nowej warstwy danych.

### Zmiany względem propozycji głównej (diff per ekran)

| Ekran | Zmiana |
|---|---|
| Overview compact | Attention wg 0.1. SummaryCard: wiersz Interfaces z listą problemów w supporting; reszta bez zmian. |
| Overview ≥ 1200dp | **3 kolumny** zamiast 2: Connect + Summary · Needs attention · Interfaces (lista urządzeń). Status i Stop w app barze (0.3), więc StatusCard znika z treści. 840–1199dp: 2 kolumny jak dotąd. |
| Hardware | Zakładki **Plugins \| Interfaces** bez zmian nazw; etykiety z licznikami: „Plugins 17", „Interfaces 6". Lista Interfaces: ikona urządzenia w kółku zamiast `schema` (0.2). |
| Interface detail → Providers | Język zadaniowy, szablon ogólny (niżej); ikona urządzenia w nagłówku. |
| Connections | Bez zmian układu; wiersz „HTTP REST" dostaje stan („Running · Always on") — każdy wiersz ma podsumowanie. |
| Settings | Każdy wiersz ma stan w supporting także wtedy, gdy wszystko jest w porządku („Allowed", „On · used by 3 plugins"). |
| Access | Etykiety zakładek z licznikiem: „Tokens 4", „Sign-in". |
| Nawigacja | Bez zmian: kropka `Badge` na Overview, gdy attention niepuste. Rail bez liczników. |

**Gdzie dokładnie działa „S1: podsumowanie stanu w wierszach"** (A): (1) trzy wiersze SummaryCard na Overview; (2) wszystkie wiersze Connections; (3) wiersze Settings → Device setup; (4) wiersz „Server settings" („Port 8400 · Local only"); (5) liczniki w etykietach zakładek. Nie w railu i nie w `NavigationBar` — tam zostaje tylko kropka.

**Język zadaniowy (A) — szablon bez tabeli czasowników.** „Used for printing" ze spike'a wymaga osobnego tekstu na każdy interfejs; dla interfejsów spoza mapy nie da się go wygenerować. A używa jednego szablonu z nazwą urządzenia:
- nagłówek sekcji: „Preferred order"
- opis: „Apps that use **Printer** get the first one that is on and connected. Move one up to prefer it."
- drugie zdanie techniczne (`bodySmall`): „Calls to `printer.*` without `@pluginId` go to the default."
- etykieta domyślnego: „Default" (bez zmian); sekcja niewspieranych: „Not supported on this device".

### Koszt i ryzyko

Koszt: mały — jeden dodatkowy układ Overview, mapa ikon (i tak potrzebna w dialogu zgody), teksty. Ryzyko: niskie. Trzecia kolumna Overview powiela treść zakładki Interfaces (6 wierszy), co jest zamierzone, ale przy 15+ interfejsach wymaga reguły „+N more".

### Makiety A

#### [`V2A-01-overview-phone-light.png`](img/v2/V2A-01-overview-phone-light.png)

```
Scaffold(TopAppBar("HAL Service" + DevBadge, actions = [settings]), bottomBar = NavigationBar(Overview ▣• | Hardware | Connections | Access))
└ LazyColumn(16dp, spacedBy 12dp)
   ├ StatusCard(successContainer): check_circle · "Running" · "Listening on 127.0.0.1:8400" · OutlinedButton("Stop")
   ├ OutlinedCard — SectionHeader "Needs attention"
   │    ListItem(warning, "Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", chevron_right)
   │    ListItem(warning, "Light has no working provider", "Sunmi Status Light is not connected. Apps calling light.* will fail.", chevron_right)
   ├ OutlinedCard — SectionHeader "Connect": CopyableRow("WebSocket", "ws://127.0.0.1:8400/ws") · CopyableRow("HTTP API", "http://127.0.0.1:8400/api")
   └ OutlinedCard — SummaryCard
        ListItem(memory, "Plugins", "11 active · 2 experimental · 2 not connected · 2 not supported", chevron_right)
        ListItem(schema, "Interfaces", "5 of 6 ready · Light has no provider", chevron_right)
        ListItem(key, "Access", "4 tokens · 1 with full access", chevron_right)
        ListItem(lan, "Connections", "6 of 7 transports on · Broadcast off", chevron_right)
```

```
┌──────────────────────────────┐
│ HAL Service [DEV]         ⚙  │
├──────────────────────────────┤
│┌────────────────────────────┐│
││ ✔ Running                  ││
││   Listening on             ││
││   127.0.0.1:8400   [■ Stop]││
│└────────────────────────────┘│
│┌ Needs attention ───────────┐│
││ ⚠ Keyboard filter is off › ││
││   MSR605X… and 1 more may… ││
││ ⚠ Light has no working   › ││
││   provider                 ││
││   Sunmi Status Light is…   ││
│└────────────────────────────┘│
│┌ Connect ───────────────────┐│
││ ws://127.0.0.1:8400/ws   ⧉ ││
││ http://127.0.0.1:8400/api⧉ ││
│└────────────────────────────┘│
│┌────────────────────────────┐│
││ ▢ Plugins                › ││
││   11 active · 2 experimen… ││
││ ▢ Interfaces             › ││
││   5 of 6 ready · Light ha… ││
││ ▢ Access                 › ││
├──────────────────────────────┤
│ ▣Overview ▢Hardw ▢Conn ▢Acc  │
└──────────────────────────────┘
```

#### [`V2A-02-overview-flex3-light.png`](img/v2/V2A-02-overview-flex3-light.png) (oraz [`V2A-05-overview-flex3-dark.png`](img/v2/V2A-05-overview-flex3-dark.png) — ten sam stan, motyw ciemny)

```
Row
├ NavigationRail(header: kafel marki + DevBadge; Overview ▣• | Hardware | Connections | Access)
└ Scaffold(TopAppBar("HAL Service", actions = [StatusLabel(Ok,"Running"), OutlinedButton("Stop"), settings]))
   └ Row(padding 24dp, spacedBy 16dp, widthIn(max = 1320dp), wyśrodkowane) — 3 × Column(weight 1f, spacedBy 16dp)
      ├ Kolumna 1
      │   ├ OutlinedCard "Connect": Text "Listening on 127.0.0.1:8400" · CopyableRow WebSocket · CopyableRow HTTP API
      │   └ OutlinedCard (Summary): Plugins · Access · Connections (te same teksty co V2A-01; bez wiersza Interfaces — jest kolumna 3)
      ├ Kolumna 2
      │   └ OutlinedCard "Needs attention": 2 wiersze jak V2A-01
      └ Kolumna 3
          └ OutlinedCard "Interfaces" (nagłówek: TextButton("See all") → Hardware/Interfaces)
               ListItem × 6 (leading ikona urządzenia w kółku 40dp; headline nazwa; supporting; trailing chevron_right | StatusLabel):
                 Light — "Sunmi Status Light · not connected" — StatusLabel(Error, "No provider")
                 Barcode Scanner — "Sunmi Scanner · 1 of 1 ready"
                 Demo — "[Demo] Alpha (uppercase) · 2 of 2 ready"
                 Magnetic Card Reader — "MSR605X Card Reader/Writer · 2 of 2 ready"
                 Printer — "Sunmi Printer · 3 of 5 ready"
                 Scale — "Dymo M10 Postal Scale · 1 of 1 ready"
```

Szerokość treści: 1506 − 80 (rail) − 48 = 1378dp → ograniczona do 1320dp, kolumny po ~429dp. Gdy attention puste, kolumna 2 pokazuje `EmptyState(check_circle, "Nothing needs attention")` — w układzie 3-kolumnowym pusta kolumna wyglądałaby jak błąd (na compact karta po prostu znika).

```
┌────┬─────────────────────────────────────────────────────────────────────────────────────────┐
│[H] │ HAL Service                                             [✔ Running]  [■ Stop]        ⚙ │
│DEV ├────────────────────────────┬────────────────────────────┬──────────────────────────────┤
│    │ ┌ Connect ───────────────┐ │ ┌ Needs attention ───────┐ │ ┌ Interfaces ───── See all ┐ │
│ ▣• │ │ Listening on           │ │ │ ⚠ Keyboard filter is   │ │ │ (💡) Light  [⛔No provid]│ │
│Over│ │ 127.0.0.1:8400         │ │ │   off                › │ │ │      Sunmi Status Light… │ │
│    │ │ WEBSOCKET              │ │ │   MSR605X… and 1 more  │ │ │ (▥) Barcode Scanner    › │ │
│ ▢  │ │ ws://127.0.0.1:8400… ⧉ │ │ │   may type into other… │ │ │      Sunmi Scanner · 1/1 │ │
│Hard│ │ HTTP API               │ │ │ ⚠ Light has no working │ │ │ (⚗) Demo               › │ │
│    │ │ http://127.0.0.1:84… ⧉ │ │ │   provider           › │ │ │ (▭) Magnetic Card Rea… › │ │
│ ▢  │ └────────────────────────┘ │ │   Sunmi Status Light   │ │ │      MSR605X… · 2 of 2   │ │
│Conn│ ┌────────────────────────┐ │ │   is not connected…    │ │ │ (🖨) Printer            › │ │
│    │ │ ▢ Plugins            › │ │ └────────────────────────┘ │ │      Sunmi Printer · 3/5 │ │
│ ▢  │ │   11 active · 2 exper… │ │                            │ │ (⚖) Scale              › │ │
│Acce│ │ ▢ Access             › │ │                            │ │      Dymo M10… · 1 of 1  │ │
│    │ │ ▢ Connections        › │ │                            │ └──────────────────────────┘ │
└────┴────────────────────────────┴────────────────────────────┴──────────────────────────────┘
```

#### [`V2A-03-hardware-interfaces-flex3-light.png`](img/v2/V2A-03-hardware-interfaces-flex3-light.png)

List-detail: zakładka Interfaces, wybrany Printer, zakładka Providers.

```
Row
├ NavigationRail(Hardware ▣)
├ Column(width 360dp)
│   ├ TopAppBar("Hardware" + DevBadge)                  — akcje statusu są po prawej stronie całego okna (nad panelem szczegółów)
│   ├ PrimaryTabRow: "Plugins 17" | "Interfaces 6" ▣
│   └ LazyColumn: 6 × ListItem (ikona urządzenia; nazwa; mono id; "Default: Sunmi Printer · 3 of 5 ready"); Light pierwszy z StatusLabel(Error,"No provider"); Printer zaznaczony (secondaryContainer)
├ VerticalDivider
└ Column(padding 24dp, widthIn(max = 840dp))
    ├ Row: Icon(print) w kółku 48dp · Column("Printer" headlineSmall, mono "printer · v1 · escpos, tspl, zpl, image, cut") · Spacer · [StatusLabel Running, Stop, settings w app barze okna]
    ├ Text "Defined by" + TextButton(mono "interface.printer")
    ├ SecondaryTabRow: "Providers 5" ▣ | "Methods 5"
    ├ Text(bodyMedium) "Apps that use Printer get the first one that is on and connected. Move one up to prefer it."
    ├ Text(bodySmall, onSurfaceVariant) "Calls to printer.* without @pluginId go to the default."
    ├ SectionHeader "Preferred order"
    ├ ProviderRow × 4 (strzałki w Row): Sunmi Printer [★ Default] on, "Built-in · Ready" · Bluetooth ESC/POS Printer on, "External · Ready" · USB ESC/POS Printer off, "External · Ready" · Legacy Serial Printer on, "Built-in" + StatusLabel(Neutral,"Not connected")
    ├ SectionHeader "Not supported on this device"
    └ ListItem("Sunmi Label Printer", mono "sunmi.label", trailing StatusLabel(Error,"Not supported"))
```

```
┌────┬──────────────────────┬──────────────────────────────────────────────────────────────────┐
│[H] │ Hardware [DEV]       │                                    [✔ Running]  [■ Stop]       ⚙ │
│DEV │ Plugins 17 Interf. 6 │ (🖨) Printer                                                      │
│    │            ━━━━━━━━━ │      printer · v1 · escpos, tspl, zpl, image, cut                │
│ ▢  │ (💡) Light [⛔No pro]│ Defined by interface.printer                                     │
│Over│      light           │ Providers 5      Methods 5                                       │
│    │ (▥) Barcode Scanner  │ ━━━━━━━━━━━                                                      │
│ ▣  │ (⚗) Demo             │ Apps that use Printer get the first one that is on and           │
│Hard│ (▭) Magnetic Card R… │ connected. Move one up to prefer it.                             │
│    │▐(🖨) Printer        ▌│ Calls to printer.* without @pluginId go to the default.          │
│ ▢  │      printer         │ Preferred order                                                  │
│Conn│      Default: Sunmi… │ ↑ ↓  [★ Default] Sunmi Printer                             (●━)  │
│    │ (⚖) Scale            │      sunmi.printer · Built-in · Ready                            │
│ ▢  │                      │ ↑ ↓  Bluetooth ESC/POS Printer                             (●━)  │
│Acce│                      │ ↑ ↓  USB ESC/POS Printer                                   (━○)  │
│    │                      │ ↑ ↓  Legacy Serial Printer   [⏻ Not connected]             (●━)  │
└────┴──────────────────────┴──────────────────────────────────────────────────────────────────┘
```

#### [`V2A-04-interface-providers-phone-light.png`](img/v2/V2A-04-interface-providers-phone-light.png)

```
Scaffold(TopAppBar(arrow_back, title = Row(Icon(print) 24dp, "Printer")))
├ Header: mono "printer" + "v1 · escpos, tspl, zpl, image, cut"; "Defined by" + TextButton("interface.printer")
├ SecondaryTabRow: "Providers 5" ▣ | "Methods 5"
└ LazyColumn
   ├ Text "Apps that use Printer get the first one that is on and connected. Move one up to prefer it."
   ├ Text(bodySmall) "Calls to printer.* without @pluginId go to the default."
   ├ SectionHeader "Preferred order"
   ├ ProviderRow × 4 — strzałki w Column (48dp), dane jak V2A-03
   ├ SectionHeader "Not supported on this device"
   └ Sunmi Label Printer [Not supported]
```

```
┌──────────────────────────────┐
│ ← 🖨 Printer                 │
│ printer · v1 · escpos, tspl… │
│ Defined by interface.printer │
│ Providers 5     Methods 5    │
│ ━━━━━━━━━━━                  │
│ Apps that use Printer get    │
│ the first one that is on and │
│ connected. Move one up to    │
│ prefer it.                   │
│ Calls to printer.* without…  │
│ Preferred order              │
│ ↑ [★ Default]                │
│ ↓ Sunmi Printer        (●━)  │
│   sunmi.printer              │
│   Built-in · Ready           │
│ ↑ Bluetooth ESC/POS    (●━)  │
│ ↓ Printer                    │
│   bt.printer · External ·…   │
│ ↑ USB ESC/POS Printer  (━○)  │
│ ↓ usb.printer · External ·…  │
│ ↑ Legacy Serial Printer(●━)  │
│ ↓ [⏻ Not connected]          │
│ Not supported on this device │
│   Sunmi Label Printer        │
└──────────────────────────────┘
```

---

## Koncepcja B — „Devices": odważniejsza

### Teza

Zakładki zostają, ale w Hardware pierwszą zakładką jest **Devices** — siatka kafli urządzeń (interfejsy jako urządzenia) z panelem bocznym na szerokich ekranach — zamiast listy interfejsów. Overview na FLEX 3 staje się „control roomem" z kaflami urządzeń, a nawigacja niesie liczniki problemów.

### Zmiany względem propozycji głównej (diff per ekran)

| Ekran | Zmiana |
|---|---|
| Hardware | Zakładki **Devices \| Plugins** (Devices pierwsza i domyślna). Devices = `LazyVerticalGrid` kafli + sekcja „Other hardware". Lista Interfaces **znika** jako osobny widok. |
| Device detail (dawniej Interface detail) | Compact: pełny ekran z zakładkami „Providers \| API". Expanded: **supporting pane** 480dp obok siatki (siatka zostaje widoczna) zamiast list-detail. Język zadaniowy z czasownikiem per urządzenie (niżej). |
| Plugins | Bez zmian (lista z 6.3); list-detail na expanded zostaje. Zakładka Interfaces w Plugin detail linkuje do Device detail. |
| Overview compact | Pod kartą attention sekcja **Devices** — siatka 2×3 kafli kompaktowych (wszystkie urządzenia); SummaryCard bez wiersza Interfaces. |
| Overview ≥ 1200dp | 3 kolumny: Connect + Summary · Needs attention + Access (tokeny) · Devices (kafle 2 kolumny). Status i Stop w app barze. |
| Nawigacja | **Liczniki na destynacjach**: `Badge` z liczbą na Overview (liczba pozycji attention), kropka na destynacji, do której prowadzi co najmniej jeden link (Hardware przy problemie z urządzeniem, Connections przy LAN). |
| Connections, Settings, Access | Jak w A (podsumowania w wierszach, liczniki w zakładkach). |

**Gdzie działa „S1: podsumowanie stanu"** (B): wszystko z A plus (6) kafle urządzeń (stan na kaflu) i (7) plakietki w `NavigationBar`/`NavigationRail`.

**Język zadaniowy (B) — tabela czasowników z fallbackiem.** `printer` → „Used for printing"; `barcodeScanner` → „Used for scanning"; `magneticCardReader` → „Used for reading cards"; `scale` → „Used for weighing"; `light` → „Used for the status light"; nieznany interfejs → szablon z A („Preferred order"). Opis: „Apps print on the first one that is on and connected." (zdanie per urządzenie, fallback jak w A).

### Koszt i ryzyko

Koszt: średni — nowy ekran Devices, kafel, supporting pane, warstwa mapowania interfejs → urządzenie, tabela tekstów, logika plakietek.

**Ryzyko główne: backend nie ma encji „urządzenie".** Kafel = interfejs; plugin bez interfejsu trafia do „Other hardware". Z fake danych wychodzi 6 kafli i 5 pozycji „Other". Na realnym FLEX 3 (wg `device/INDEX.md`) interfejsów jest 5 (barcodeScanner 4/4, light 1/2, magneticCardReader 1/2, printer 1/1, scale 0/1), a Cash Drawer, LCD, Customer Screen, NFC i Printer Manager nie mają interfejsu — więc szuflada kasowa i ekran klienta, czyli sprzęt, który użytkownik uzna za „urządzenia", wylądują w „Other hardware" jako zwykłe wiersze pluginów. Zakładka nazwana „Devices" obiecuje więcej, niż dane dają. Łagodzenie: (1) sekcja nazywa się „Other hardware" i ma tę samą wagę wizualną; (2) pole `category`/`icon` w deskryptorze pluginu i interfejsu (zmiana kontraktu — poza UI) pozwoliłoby zrobić kafle także z pluginów. Bez (2) B jest uczciwe tylko dla sprzętu z interfejsem.

Pozostałe ryzyka:
- Deweloper traci listę interfejsów z `interfaceId` na pierwszym planie; id jest na kaflu drugą linią i w szczegółach.
- Plugin implementujący dwa interfejsy pojawia się pod dwoma kaflami.
- Kafel „Ready" opisuje routing, nie stan fizyczny (papier, kabel) — może być odczytany jako obietnica.
- Tabela czasowników to dodatkowe stringi do tłumaczenia i utrzymania przy każdym nowym interfejsie.
- Plakietki liczbowe w nawigacji wymagają jednej definicji „problemu" dla całej aplikacji; inaczej liczby na Overview i w railu się rozjadą.

Właściciel lubi zakładki — B je zachowuje, ale zmienia znaczenie pierwszej zakładki Hardware i dokłada trzeci wzorzec układu (supporting pane obok list-detail w Plugins i Tokens). To jedyne miejsce, w którym B jest mniej spójne od A.

### Makiety B

`DeviceTile` = `OutlinedCard(onClick)`, min 132dp wysokości, padding 16dp: ikona 32dp w kółku 48dp `secondaryContainer`; nazwa `titleMedium`; `bodySmall` — domyślny provider + „+N more"; na dole `StatusLabel`. Wariant kompaktowy (Overview): wysokość 88dp, ikona 24dp i nazwa w jednym rzędzie, pod spodem `StatusLabel`.

Dane kafli: **Light** — „Sunmi Status Light · not connected" — Error „No provider" · **Printer** — „Sunmi Printer +2 more" — Ok „Ready" · **Barcode Scanner** — „Sunmi Scanner" — Ready · **Magnetic Card Reader** — „MSR605X Card Reader/Writer +1 more" — Ready + Warning „Filter off" · **Scale** — „Dymo M10 Postal Scale" — Ready · **Demo** — „[Demo] Alpha (uppercase) +1 more" — Ready. Kafle z problemem pierwsze. Other hardware: Sunmi Device Info · Sunmi: SS2222 USB Scanner [Filter off] · Sunmi Kiosk Mode [Experimental] · Sunmi Network Config [Experimental · off] · Sunmi NFC [Not supported].

#### [`V2B-01-overview-phone-light.png`](img/v2/V2B-01-overview-phone-light.png)

```
Scaffold(TopAppBar("HAL Service" + DevBadge, [settings]),
         bottomBar = NavigationBar(Overview ▣ Badge("2") | Hardware Badge() | Connections | Access))
└ LazyColumn
   ├ StatusCard (jak A)
   ├ OutlinedCard "Needs attention" — 2 wiersze z 0.1 (cel wiersza Light: Hardware → Devices → Light)
   ├ SectionHeader "Devices" + TextButton("See all")
   ├ Grid 2 kolumny × 3 — DeviceTile kompaktowy × 6
   ├ OutlinedCard "Connect" — 2 × CopyableRow
   └ OutlinedCard Summary: Plugins · Access · Connections
```

```
┌──────────────────────────────┐
│ HAL Service [DEV]         ⚙  │
├──────────────────────────────┤
│┌────────────────────────────┐│
││ ✔ Running          [■ Stop]││
││   Listening on 127.0.0.1:… ││
│└────────────────────────────┘│
│┌ Needs attention ───────────┐│
││ ⚠ Keyboard filter is off › ││
││ ⚠ Light has no working   › ││
││   provider                 ││
│└────────────────────────────┘│
│ Devices              See all │
│┌─────────────┐┌─────────────┐│
││ 💡 Light    ││ 🖨 Printer  ││
││[⛔No provid]││ [✔ Ready]   ││
│└─────────────┘└─────────────┘│
│┌─────────────┐┌─────────────┐│
││ ▥ Barcode   ││ ▭ Magnetic  ││
││   Scanner   ││   Card Rea… ││
││ [✔ Ready]   ││ [✔ Ready]   ││
│└─────────────┘└─────────────┘│
│┌─────────────┐┌─────────────┐│
││ ⚖ Scale     ││ ⚗ Demo      ││
├──────────────────────────────┤
│ ▣²Overview ▢•Hardw ▢Conn ▢Acc│
└──────────────────────────────┘
```

#### [`V2B-02-overview-flex3-light.png`](img/v2/V2B-02-overview-flex3-light.png)

```
Row
├ NavigationRail(Overview ▣ Badge("2") | Hardware Badge() | Connections | Access)
└ Scaffold(TopAppBar("HAL Service", [StatusLabel Running, Stop, settings]))
   └ Row(3 × Column, max 1320dp)
      ├ Kolumna 1: OutlinedCard "Connect" (jak A) · OutlinedCard Summary (Plugins, Connections)
      ├ Kolumna 2: OutlinedCard "Needs attention" (2 wiersze) ·
      │            OutlinedCard "Access · 4 tokens" (nagłówek TextButton("See all")):
      │               ListItem × 4 (ikona typu; nazwa; "3 permissions · expires in 21 h" | "Full access · never expires" | "Service methods only · expires in 1 h" | "8 permissions · expires in 23 days"; chevron_right)
      └ Kolumna 3: SectionHeader "Devices" + TextButton("See all") · Grid 2 kolumny × 3 — DeviceTile pełny × 6
```

Tokeny na Overview są tylko linkami do Token detail (chevron) — revoke zostaje w szczegółach, zgodnie z zasadą „bez akcji na Overview".

```
┌────┬─────────────────────────────────────────────────────────────────────────────────────────┐
│[H] │ HAL Service                                             [✔ Running]  [■ Stop]        ⚙ │
│DEV ├────────────────────────────┬────────────────────────────┬──────────────────────────────┤
│    │ ┌ Connect ───────────────┐ │ ┌ Needs attention ───────┐ │ Devices              See all │
│ ▣² │ │ Listening on           │ │ │ ⚠ Keyboard filter is   │ │ ┌────────────┐┌────────────┐ │
│Over│ │ 127.0.0.1:8400         │ │ │   off                › │ │ │ (💡)       ││ (🖨)       │ │
│    │ │ ws://127.0.0.1:8400… ⧉ │ │ │ ⚠ Light has no working │ │ │ Light      ││ Printer    │ │
│ ▢• │ │ http://127.0.0.1:84… ⧉ │ │ │   provider           › │ │ │ Sunmi Stat…││ Sunmi Prin…│ │
│Hard│ └────────────────────────┘ │ └────────────────────────┘ │ │[⛔No provid]││ [✔ Ready]  │ │
│    │ ┌────────────────────────┐ │ ┌ Access · 4 tokens ─────┐ │ └────────────┘└────────────┘ │
│ ▢  │ │ ▢ Plugins            › │ │ │ 🌐 pos-frontend      › │ │ ┌────────────┐┌────────────┐ │
│Conn│ │   11 active · 2 exper… │ │ │    3 permissions · 21h │ │ │ Barcode    ││ Magnetic   │ │
│    │ │ ▢ Connections        › │ │ │ 🤖 Acme Cashier      › │ │ │ Scanner    ││ Card Reader│ │
│ ▢  │ │   6 of 7 transports on │ │ │    Full access · never │ │ │ [✔ Ready]  ││[✔Rdy][⌨⚠]  │ │
│Acce│ └────────────────────────┘ │ │ 🌐 dev-portal-test   › │ │ └────────────┘└────────────┘ │
│    │                            │ │ ▤ label-printer-brid › │ │ ┌ Scale ─────┐┌ Demo ──────┐ │
└────┴────────────────────────────┴────────────────────────────┴──────────────────────────────┘
```

#### [`V2B-03-hardware-devices-flex3-light.png`](img/v2/V2B-03-hardware-devices-flex3-light.png)

```
Row
├ NavigationRail(Hardware ▣ Badge())
├ Column(weight 1f)
│   ├ TopAppBar("Hardware" + DevBadge, [StatusLabel Running, Stop, settings])
│   ├ PrimaryTabRow: "Devices 6" ▣ | "Plugins 17"
│   └ LazyVerticalGrid(Adaptive(200dp), padding 24dp, spacing 16dp)
│        6 × DeviceTile (Printer zaznaczony: border 2dp primary, containerColor secondaryContainer)
│        item(full span): SectionHeader "Other hardware"
│        5 × ListItem w 2 kolumnach
└ Surface(width 480dp, color surfaceContainerLow) — supporting pane
     ├ Row: Icon(print) 40dp · Column("Printer", mono "printer · v1") · IconButton(close, cd "Close")
     ├ StatusLabel(Ok,"Ready") · "3 of 5 providers ready"
     ├ SecondaryTabRow: "Providers 5" ▣ | "API 5"
     ├ SectionHeader "Used for printing"
     ├ Text(bodySmall) "Apps print on the first one that is on and connected."
     ├ ProviderRow × 4 (strzałki w Row; dane jak V2A-03)
     ├ SectionHeader "Not supported on this device" → Sunmi Label Printer [Not supported]
     └ Text(bodySmall, onSurfaceVariant) "Defined by interface.printer"
```

```
┌────┬───────────────────────────────────────────────────────┬───────────────────────────────┐
│[H] │ Hardware [DEV]              [✔ Running] [■ Stop]    ⚙ │ 🖨 Printer                  ✕ │
│DEV │ Devices 6     Plugins 17                              │    printer · v1               │
│    │ ━━━━━━━━━                                             │ [✔ Ready] 3 of 5 providers…   │
│ ▢² │ ┌──────────┐┏━━━━━━━━━━┓┌──────────┐┌──────────┐      │ Providers 5     API 5         │
│Over│ │ Light    │┃ Printer  ┃│ Barcode  ││ Magnetic │      │ ━━━━━━━━━━━                   │
│    │ │ Sunmi St…│┃ Sunmi Pr…┃│ Scanner  ││ Card Rea…│      │ Used for printing             │
│ ▣• │ │[⛔No pro]│┃ [✔Ready] ┃│ [✔Ready] ││ [✔Ready] │      │ Apps print on the first one…  │
│Hard│ └──────────┘┗━━━━━━━━━━┛└──────────┘└──────────┘      │ ↑ ↓ [★ Default]               │
│    │ ┌──────────┐┌──────────┐                              │     Sunmi Printer       (●━)  │
│ ▢  │ │ Scale    ││ Demo     │                              │ ↑ ↓ Bluetooth ESC/POS…  (●━)  │
│Conn│ │ [✔Ready] ││ [✔Ready] │                              │ ↑ ↓ USB ESC/POS Printer (━○)  │
│    │ └──────────┘└──────────┘                              │ ↑ ↓ Legacy Serial…      (●━)  │
│ ▢  │ Other hardware                                        │     [⏻ Not connected]         │
│Acce│ (▢) Sunmi Device Info      (▢) Sunmi: SS2222 [⌨⚠]     │ Not supported on this device  │
│    │ (▢) Sunmi Kiosk Mode [Exp] (▢) Sunmi Network [Exp·off]│     Sunmi Label Printer       │
└────┴───────────────────────────────────────────────────────┴───────────────────────────────┘
```

#### [`V2B-04-device-providers-phone-light.png`](img/v2/V2B-04-device-providers-phone-light.png)

```
Scaffold(TopAppBar(arrow_back, title = Row(Icon(print), "Printer")))
├ Header: mono "printer · v1" · StatusLabel(Ok,"Ready") · "3 of 5 providers ready"
├ SecondaryTabRow: "Providers 5" ▣ | "API 5"
└ LazyColumn
   ├ SectionHeader "Used for printing"
   ├ Text "Apps print on the first one that is on and connected. Move one up to prefer it."
   ├ ProviderRow × 4 (strzałki w Column)
   ├ SectionHeader "Not supported on this device" → Sunmi Label Printer
   └ Text(bodySmall) "Defined by interface.printer · escpos, tspl, zpl, image, cut"
```

```
┌──────────────────────────────┐
│ ← 🖨 Printer                 │
│ printer · v1                 │
│ [✔ Ready] 3 of 5 providers…  │
│ Providers 5      API 5       │
│ ━━━━━━━━━━━                  │
│ Used for printing            │
│ Apps print on the first one  │
│ that is on and connected.    │
│ Move one up to prefer it.    │
│ ↑ [★ Default]                │
│ ↓ Sunmi Printer        (●━)  │
│   sunmi.printer              │
│   Built-in · Ready           │
│ ↑ Bluetooth ESC/POS    (●━)  │
│ ↓ Printer                    │
│ ↑ USB ESC/POS Printer  (━○)  │
│ ↓ usb.printer                │
│ ↑ Legacy Serial Printer(●━)  │
│ ↓ [⏻ Not connected]          │
│ Not supported on this device │
│   Sunmi Label Printer        │
│ Defined by interface.printer │
└──────────────────────────────┘
```

#### [`V2B-05-hardware-devices-phone-dark.png`](img/v2/V2B-05-hardware-devices-phone-dark.png)

Hardware → Devices na telefonie, motyw ciemny: `TopAppBar("Hardware" + DevBadge, [settings])`, `PrimaryTabRow("Devices 6" ▣ | "Plugins 17")`, `LazyVerticalGrid(Adaptive(160dp))` — 6 pełnych kafli (2 kolumny), `SectionHeader "Other hardware"`, 5 × `ListItem`; `NavigationBar` z plakietkami jak V2B-01.

---

## Porównanie A i B

| | A — Main v2 | B — Devices |
|---|---|---|
| Co się zmienia w IA | nic; treść i jeden układ szeroki | pierwsza zakładka Hardware zmienia znaczenie; dochodzi supporting pane i plakietki |
| Diagnoza „dlaczego X nie działa" | 1 tap z Overview (wiersz attention) lub lista Interfaces | stan na kaflu, na Overview i w Hardware |
| Zgodność z danymi backendu | pełna — pokazuje interfejsy jako interfejsy | częściowa — „urządzenie" to heurystyka; realny sprzęt bez interfejsu trafia do „Other hardware" |
| Deweloper (id, kontrakt) | bez zmian | id i kontrakt o poziom głębiej |
| Serwisant | lepiej niż dziś dzięki nazwom i ikonom | najlepiej, o ile sprzęt ma interfejs |
| Spójność wzorców | list-detail wszędzie | list-detail (Plugins, Tokens) + supporting pane (Devices) |
| Koszt względem propozycji głównej | mały | średni |
| Ryzyko | niskie | średnie; zależne od kontraktu pluginów |

## Rekomendacja

**Koncepcja A.** Daje większość korzyści — nazwy i ikony urządzeń, język zadaniowy, pełne wykorzystanie FLEX 3, status zawsze widoczny — bez wprowadzania pojęcia, którego dane nie potwierdzają. Zachowuje zakładki w znaczeniu, które właściciel zaakceptował.

B ma lepszą odpowiedź na pytanie serwisanta, ale na realnym flavourze sunmi szuflada kasowa, ekran klienta i LCD nie byłyby kaflami, tylko wierszami w „Other hardware". Do B warto wrócić, gdy deskryptor pluginu/interfejsu dostanie kategorię lub ikonę; wtedy przejście z A do B to wymiana zakładki Interfaces na Devices, bez przebudowy reszty.

Z B można wziąć do A od razu, bez ryzyka: tabelę czasowników („Used for printing") jako nadpisanie szablonu dla znanych interfejsów — to tylko stringi z fallbackiem. Decyzja właściciela.

## Edycje [`specyfikacja.md`](specyfikacja.md), jeśli właściciel wybierze A (do zrobienia później)

1. **Streszczenie, pkt 2 i 6** — dopisać 3-kolumnowy Overview od 1200dp i status + Stop w app barze od 840dp.
2. **3 Założenia** — nowy wiersz: decyzja właściciela „Needs attention = same chevrony, wiersz jest linkiem"; zakładki zostają.
3. **4.4 Przepływy** — zadanie 6 i 7: Overview → wiersz → Settings/Device setup → akcja (o jeden krok więcej niż w pierwotnym opisie z „Fix").
4. **5.4 tabela klas okna** — wiersz ≥ 1200dp: Overview 3 kolumny, max 1320dp; 840–1199dp: 2 kolumny.
5. **5.5 Ikony** — dodać mapę `interfaceId → ikona` (0.2) i regułę fallbacku.
6. **6 wstęp („Wspólne dla destynacji głównych")** — akcje app baru na expanded wg 0.3.
7. **6.1 Overview** — attention: tabela celów z 0.1, podświetlenie wiersza docelowego, nowy tekst dla interfejsu bez providera; SummaryCard: 4 wiersze z nowymi tekstami; nowe drzewo i wireframe dla ≥ 1200dp; stan pusty attention w układzie 3-kolumnowym; StatusCard tylko na compact/medium.
8. **6.2 Connections** — wiersz HTTP REST ze stanem.
9. **6.3 / 6.5** — etykiety zakładek z licznikami; lista Interfaces z ikonami urządzeń.
10. **6.6 Interface detail** — ikona w nagłówku; teksty „Preferred order" i dwa zdania opisu zamiast „Order" / „Calls to printer.* go to…"; ewentualnie tabela czasowników.
11. **6.7** — etykieta zakładki „Tokens 4".
12. **6.9 Settings** — stan w supporting każdego wiersza także w stanie poprawnym.
13. **6.15 Stringi** — `providers_hint` → nowy szablon z nazwą urządzenia; nowe klucze attention; `providers_order_title`.
14. **10.2 / 10.3** — podmienić opisy makiet `01`, `03`, `13`, `14`, `27`; dodać rendery `flex3` Overview w 3 kolumnach; usunąć „Fix" z opisów.
15. **Runda 2, poz. 16 listy poprawek** — już zgodna (chevrony); bez zmian.

## Lista makiet

| Plik | Co pokazuje |
|---|---|
| [`V2A-01-overview-phone-light.png`](img/v2/V2A-01-overview-phone-light.png) | Overview: attention z chevronami, Summary z 4 wierszami |
| [`V2A-02-overview-flex3-light.png`](img/v2/V2A-02-overview-flex3-light.png) | Overview w 3 kolumnach, status i Stop w app barze, kolumna Interfaces z ikonami |
| [`V2A-03-hardware-interfaces-flex3-light.png`](img/v2/V2A-03-hardware-interfaces-flex3-light.png) | Hardware list-detail: Interfaces + Printer / Providers |
| [`V2A-04-interface-providers-phone-light.png`](img/v2/V2A-04-interface-providers-phone-light.png) | Providers z językiem zadaniowym (szablon) i ikoną |
| [`V2A-05-overview-flex3-dark.png`](img/v2/V2A-05-overview-flex3-dark.png) | jak 02, motyw ciemny |
| [`V2B-01-overview-phone-light.png`](img/v2/V2B-01-overview-phone-light.png) | Overview z kaflami urządzeń i plakietkami w nawigacji |
| [`V2B-02-overview-flex3-light.png`](img/v2/V2B-02-overview-flex3-light.png) | Overview „control room": Connect/Summary · Attention/Access · kafle |
| [`V2B-03-hardware-devices-flex3-light.png`](img/v2/V2B-03-hardware-devices-flex3-light.png) | Hardware → Devices: siatka + supporting pane Printer |
| [`V2B-04-device-providers-phone-light.png`](img/v2/V2B-04-device-providers-phone-light.png) | Device detail: „Used for printing" |
| [`V2B-05-hardware-devices-phone-dark.png`](img/v2/V2B-05-hardware-devices-phone-dark.png) | Hardware → Devices na telefonie, motyw ciemny |
