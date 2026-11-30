# HAL Service — kolejne propozycje (po koncepcji A)

> Kolejne propozycje usprawnień po wyborze koncepcji A, przygotowane wspólnie z modelem projektowym (Claude Fable). Nie zmieniają przyjętej struktury. Wróć do [README](README.md).

| Raport diagnostyczny | „Stopped unexpectedly” | Dialog zgody po polsku | Kafel Quick Settings (ilustracja) |
|---|---|---|---|
| <img src="img/improvements/I-01-diagnostics-report-phone-light.png" width="200"> | <img src="img/improvements/I-02-overview-stopped-unexpectedly-phone-light.png" width="200"> | <img src="img/improvements/I-03-grant-request-pl-phone-light.png" width="200"> | <img src="img/improvements/I-05-quick-settings-tile-phone-dark.png" width="200"> |

<img src="img/improvements/I-04-device-setup-restricted-flex3-light.png" width="640"><br>Zablokowane ustawienia (kiosk), FLEX 3


Dwanaście propozycji wykraczających poza [`specyfikacja.md`](specyfikacja.md) w wersji z rundy 5. Żadna nie zmienia przyjętej struktury (4 destynacje, zakładki, „Needs attention" z chevronami). Dowody pochodzą z kodu (`HalService.kt`, `BootReceiver.kt`, `PluginRegistry.kt`, `AndroidManifest.xml`, `res/`), z briefu i ze zrzutów FLEX 3 ([`img/device/`](img/device/INDEX.md)). Fake dane jak w 10.1 propozycji głównej.

Priorytety: **P1** — warto zrobić razem z migracją, **P2** — w kolejnym wydaniu, **P3** — gdy będzie czas. Koszt: S / M / L. „Backend" = zmiana poza warstwą UI (serwis, rejestr, kontrakt pluginów).

## Przegląd

| # | Propozycja | Priorytet | Koszt | Backend |
|---|---|---|---|---|
| 1 | Raport diagnostyczny do skopiowania / udostępnienia | P1 | S | nie |
| 2 | „Zatrzymany nieoczekiwanie" — rozróżnienie przyczyn zatrzymania | P1 | S–M | mały (zapis przyczyny) |
| 3 | Polski w dialogu zgody i powiadomieniach + język per aplikacja | P1 | S | nie |
| 4 | Tryb kiosk / ustawienia zablokowane — stan „nie da się otworzyć" | P1 | S | nie |
| 5 | Gęstość dotykowa na terminalach (rękawiczki) | P2 | S | nie |
| 6 | Fokus klawiatury / D-pad i skaner „piszący" w polach | P2 | S | nie |
| 7 | Stan aplikacji-pluginów (bundle): wykryty, łączenie, błąd | P2 | M | średni |
| 8 | Powierzchnie systemowe: kafel Quick Settings i skróty aplikacji | P2 | S | nie |
| 9 | „Copy as…" — gotowe fragmenty kodu z adresu i przykładów | P3 | S | nie |
| 10 | Drugi ekran (customer display) — dialog zawsze na ekranie operatora | P2 | S (weryfikacja) | nie |
| 11 | Historia próśb o dostęp (w tym nieodebrane) | P2 | M | tak |
| 12 | „Test" urządzenia z panelu (strona testowa, błysk diody) | P3 | L | tak |

---

## 1. Raport diagnostyczny — P1, S, bez backendu

**Problem.** Gdy coś nie działa na terminalu u klienta, serwisant nie ma jak przekazać stanu: informacje są rozrzucone po pięciu ekranach, a błędy są połykane (`HalService.kt`: `catch (_: Exception)` w wierszach 255, 294, 421, 426). Brief §4.1 wymienia brak „statusu rejestracji pluginów zewnętrznych/błędów łączenia".

**Propozycja.** Settings → About → „Diagnostics report": ekran z podglądem raportu i akcjami `Copy` oraz `Share` (Android Sharesheet, `ACTION_SEND`, `text/plain`). Raport to JSON składany z tego, co UI już czyta ze statyków: wersja i wariant, wersja Androida i model, stan serwisu i adres, uprawnienia Androida, filtr klawiatury, lista pluginów ze stanem, interfejsy z kolejnością providerów, transporty, liczba tokenów. **Bez sekretów**: bez device key, bez tokenów (tylko liczba i typy klientów), bez certyfikatów.

**Wzorzec.** M3: ekran drugiego poziomu z `CodeBlock`; Android Sharesheet.

**Korzyść.** Jedno tapnięcie zamiast serii zrzutów ekranu; ten sam format przyda się w zgłoszeniach błędów.

**Ryzyko.** Raport nie może ujawniać danych klientów — lista pól musi być jawna i stała (allowlista), nie „zrzut wszystkiego".

### Makieta [`I-01-diagnostics-report-phone-light.png`](img/improvements/I-01-diagnostics-report-phone-light.png)

```
Scaffold(topBar = TopAppBar(navigationIcon = arrow_back, title = "Diagnostics report"),
         bottomBar = Surface(tonalElevation 3dp) { Row(padding 16dp, spacedBy 8dp, end) {
              OutlinedButton("Copy", icon content_copy); Button("Share", icon share) } })
└ LazyColumn(padding 16dp, spacedBy 12dp)
   ├ Banner(Neutral, icon info, "No secrets included", "The report leaves out the device key, tokens and certificates.")
   ├ OutlinedCard — podsumowanie (ListItem gęste, bez ikon):
   │     overline "App"      headline "HAL Service 0.0.13 (16) · Generic · Development"
   │     overline "Device"   headline "Android 14 · sdk_gphone64"
   │     overline "Service"  headline "Running · 127.0.0.1:8400"
   │     overline "Hardware" headline "17 plugins · 4 with issues · 6 interfaces"
   └ CodeBlock("Report (JSON)", json, onCopy) — pretty-print, zawijany, pierwsze ~25 linii widoczne
```

Treść JSON w makiecie (początek):

```json
{
  "app": { "version": "0.0.13", "code": 16, "flavor": "genericDevelopment" },
  "device": { "android": 14, "model": "sdk_gphone64" },
  "service": { "state": "running", "host": "127.0.0.1", "port": 8400 },
  "setup": { "notifications": true, "overlay": true, "keyboardFilter": false },
  "plugins": [
    { "id": "sunmi.printer", "version": 3, "source": "built-in", "state": "active" },
    { "id": "legacy.printer", "version": 1, "source": "built-in", "state": "notConnected" },
    { "id": "sunmi.nfc", "version": 1, "source": "built-in", "state": "notSupported" }
  ],
  "interfaces": [
    { "id": "printer", "providers": ["sunmi.printer", "bt.printer", "usb.printer", "legacy.printer"], "default": "sunmi.printer" },
    { "id": "light", "providers": ["sunmi.statuslight"], "default": null }
  ],
  "tokens": { "count": 4, "fullAccess": 1 }
}
```

```
┌──────────────────────────────┐
│ ← Diagnostics report         │
├──────────────────────────────┤
│┌────────────────────────────┐│
││ ⓘ No secrets included      ││
││ The report leaves out the  ││
││ device key, tokens and…    ││
│└────────────────────────────┘│
│┌────────────────────────────┐│
││ APP                        ││
││ HAL Service 0.0.13 (16) ·… ││
││ DEVICE                     ││
││ Android 14 · sdk_gphone64  ││
││ SERVICE                    ││
││ Running · 127.0.0.1:8400   ││
││ HARDWARE                   ││
││ 17 plugins · 4 with issues…││
│└────────────────────────────┘│
│┌ Report (JSON) ───────────⧉┐│
││ {                          ││
││   "app": { "version":      ││
││     "0.0.13", "code": 16,… ││
││   "device": { "android":…  ││
├──────────────────────────────┤
│          [⧉ Copy] [↗ Share]  │
└──────────────────────────────┘
```

---

## 2. „Zatrzymany nieoczekiwanie" — P1, S–M, mały backend

**Problem.** UI zna tylko `isServiceRunning` (ustawiane w `onCreate`/`onDestroy`, `HalService.kt` 313 i 331). Serwis jest `START_STICKY` (326) i startuje po restarcie urządzenia (`BootReceiver`), ale panel nie odróżnia trzech sytuacji: użytkownik zatrzymał serwis, system go ubił i zaraz wznowi, serwis się wywrócił przy starcie. Propozycja główna pokazuje „Stopped" jako stan neutralny („to decyzja użytkownika") — co jest nieprawdą, gdy serwis padł sam.

**Propozycja.** Zapisywać przyczynę ostatniego zatrzymania i czas (`SharedPreferences`: `stoppedBy = user | system | error`, `stoppedAt`, opcjonalnie `lastError`). `user` ustawia akcja Stop; `error` — blok `catch` przy starcie serwera; brak wpisu przy `isServiceRunning == false` = `system`. Overview pokazuje:
- `user` → jak dziś: neutralna karta „Stopped", „You stopped the service at 08:52."
- `system`/`error` → karta w tonie Error „Stopped unexpectedly", z czasem i (jeśli jest) komunikatem, przycisk „Start service", link „Diagnostics report" (propozycja 1).
- po restarcie urządzenia, zanim serwis wstanie → „Starting after restart…".

Zgodnie z decyzją o chevronach: w karcie statusu przycisk Start zostaje (to akcja główna ekranu, nie wiersz attention); „Diagnostics report" jest wierszem-linkiem z chevronem.

**Wzorzec.** M3 Cards + komunikat błędu „co / dlaczego / co dalej".

**Korzyść.** Odpowiedź na „dlaczego nie działa" przy zatrzymanym serwisie; serwisant wie, czy ktoś go wyłączył.

**Backend.** Mały: trzy zapisy do prefs w `HalService` i akcji Stop.

### Makieta [`I-02-overview-stopped-unexpectedly-phone-light.png`](img/improvements/I-02-overview-stopped-unexpectedly-phone-light.png)

```
Scaffold(TopAppBar("HAL Service" + DevBadge, [settings]), bottomBar = NavigationBar(Overview ▣•))
└ LazyColumn(16dp, spacedBy 12dp)
   ├ Card(filled, containerColor = errorContainer)
   │     Row: Icon(error) 40dp · Column(
   │        Text "Stopped unexpectedly" (headlineSmall),
   │        Text "Today at 08:52. Apps can't reach hardware." (bodyMedium),
   │        Text mono "Address already in use: 127.0.0.1:8400" (bodySmall))       ← lastError, max 2 linie
   │     Row(end): Button("Start service", icon play_arrow)
   ├ OutlinedCard
   │     ListItem(leading description, "Diagnostics report", supporting "Copy or share the device state for support.", trailing chevron_right)
   └ OutlinedCard — SectionHeader "Needs attention"
         ListItem(warning, "Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", chevron_right)
```

Wiersz „Light has no working provider" nie występuje — przy zatrzymanym serwisie rejestry są `null`; zostają tylko pozycje niezależne od serwisu. Karty Connect i Summary ukryte, jak w stanie Stopped.

```
┌──────────────────────────────┐
│ HAL Service [DEV]         ⚙  │
├──────────────────────────────┤
│┌────────────────────────────┐│
││ ⛔ Stopped unexpectedly     ││
││    Today at 08:52. Apps    ││
││    can't reach hardware.   ││
││    Address already in use: ││
││    127.0.0.1:8400          ││
││          [▶ Start service] ││
│└────────────────────────────┘│
│┌────────────────────────────┐│
││ ▤ Diagnostics report     › ││
││   Copy or share the device ││
││   state for support.       ││
│└────────────────────────────┘│
│┌ Needs attention ───────────┐│
││ ⚠ Keyboard filter is off › ││
││   MSR605X… and 1 more may… ││
│└────────────────────────────┘│
│                              │
├──────────────────────────────┤
│ ▣Overview ▢Hardw ▢Conn ▢Acc  │
└──────────────────────────────┘
```

---

## 3. Polski w dialogu zgody i powiadomieniach — P1, S, bez backendu

**Problem.** Jedyną osobą, która widzi HAL codziennie, jest operator przy dialogu zgody (brief §2, persona 3), a wszystkie teksty są po angielsku: `res/` ma tylko `values` i `values-night`, brak `values-pl`; `strings.xml` ma 7 wpisów. Operator ma 60 sekund na decyzję w obcym języku.

**Propozycja.** (a) `values-pl` w pierwszej kolejności dla dialogu zgody, obu powiadomień i onboardingu (ok. 30 stringów); panel może zostać po angielsku. (b) `res/xml/locales_config.xml` + `android:localeConfig`, żeby na Androidzie 13+ język aplikacji dało się ustawić niezależnie od języka systemu (terminale bywają skonfigurowane po angielsku). (c) Nazwy urządzeń w `PermissionList` z tej samej mapy co ikony (5.5) — tłumaczalne; surowe `printer.print` zostaje w mono.

**Wzorzec.** Android per-app language preferences; M3 nie zmienia układu — polskie etykiety są dłuższe, więc pionowy stos przycisków (już przyjęty) jest konieczny.

**Korzyść.** Zrozumiała decyzja dla osoby nietechnicznej; mniej przypadkowych „Always allow".

**Ryzyko.** Długość tekstów: „Zezwól tylko na dziś" mieści się w przycisku 48dp przy `fontScale` 1,3 na 360dp — do sprawdzenia makietą.

### Makieta [`I-03-grant-request-pl-phone-light.png`](img/improvements/I-03-grant-request-pl-phone-light.png)

Ten sam stan co `04-grant-request-app-phone-light` (Acme Cashier, 3 uprawnienia, 42 s), teksty polskie:

```
Box(scrim) → Surface(extraLarge, surfaceContainerHigh, widthIn(max 560dp), padding 24dp)
└ Column
   ├ LinearProgressIndicator(progress 42/60)
   ├ kółko tertiaryContainer z literą "A" (placeholder ikony aplikacji)
   ├ Text(headlineSmall, center): "Zezwolić aplikacji Acme Cashier na korzystanie ze sprzętu?"
   ├ Text mono (center): "com.acme.cashier"
   ├ Text(labelLarge): "Aplikacja będzie mogła używać:"
   ├ PermissionList:
   │     ListItem(print, "Drukarka", mono "printer.print")
   │     ListItem(barcode_scanner, "Skaner kodów", mono "barcodeScanner.read")
   │     ListItem(credit_card, "Czytnik kart magnetycznych", mono "magneticCardReader.read")
   ├ Text(bodySmall, onSurfaceVariant): "Automatyczna odmowa za 42 s"
   └ Column(spacedBy 8dp): FilledTonalButton("Zezwól tylko na dziś") · FilledTonalButton("Zawsze zezwalaj") · OutlinedButton("Nie zezwalaj")
```

Pozostałe stringi PL do `values-pl`: baner `*` — „Prośba o pełny dostęp" / „Ta aplikacja będzie mogła używać każdego urządzenia podłączonego do terminala."; nieznana aplikacja — „Nieznana aplikacja" / „HAL Service nie może potwierdzić, która aplikacja prosi o dostęp."; powiadomienia — „HAL Service działa" / „Acme Cashier chce korzystać ze sprzętu" / „Dotknij, aby sprawdzić. Automatyczna odmowa za 60 s."; akcje — „Sprawdź", „Nie zezwalaj".

```
┌────────────────────────────────┐
│▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░░░│
│              (A)               │
│   Zezwolić aplikacji Acme      │
│   Cashier na korzystanie ze    │
│           sprzętu?             │
│        com.acme.cashier        │
│ Aplikacja będzie mogła używać: │
│ 🖨 Drukarka                    │
│    printer.print               │
│ ▥ Skaner kodów                 │
│    barcodeScanner.read         │
│ ▭ Czytnik kart magnetycznych   │
│    magneticCardReader.read     │
│  Automatyczna odmowa za 42 s   │
│ ╭────────────────────────────╮ │
│ │    Zezwól tylko na dziś    │ │
│ ╰────────────────────────────╯ │
│ ╭────────────────────────────╮ │
│ │      Zawsze zezwalaj       │ │
│ ╰────────────────────────────╯ │
│ ╭────────────────────────────╮ │
│ │        Nie zezwalaj        │ │
│ ╰────────────────────────────╯ │
└────────────────────────────────┘
```

---

## 4. Tryb kiosk / zablokowane ustawienia — P1, S, bez backendu

**Problem.** Trzy kroki konfiguracji prowadzą do ustawień systemu (`ACTION_MANAGE_OVERLAY_PERMISSION`, ustawienia powiadomień, `ACTION_ACCESSIBILITY_SETTINGS`). Terminale Sunmi bywają w trybie kiosk / pod MDM (brief §2; flavour `sunmiDevelopment` ma pluginy TMS i kiosk), gdzie te ekrany są zablokowane albo intent kończy się `ActivityNotFoundException`. Dziś aplikacja wywołuje `startActivity` bez obsługi błędu (`PluginDetailActivity.kt` 398). Propozycja główna przewiduje tylko Snackbar „Couldn't open Android settings" — to informuje o porażce, ale nie mówi, co zrobić.

**Propozycja.** Wiersz Device setup, którego ustawień nie dało się otworzyć (wyjątek albo powrót bez zmiany stanu po dwóch próbach), przechodzi w stan „Restricted": `StatusLabel(Neutral, lock, "Restricted")`, przycisk znika, a pod spodem jest wyjaśnienie i wiersz-link „How to turn it on" → `ModalBottomSheet` z instrukcją dla administratora: nazwa uprawnienia, nazwa pakietu i komenda do skopiowania (`adb shell appops set <pkg> SYSTEM_ALERT_WINDOW allow`; `adb shell pm grant <pkg> android.permission.POST_NOTIFICATIONS`; dla dostępności — nazwa komponentu usługi). Odpowiedni wiersz „Needs attention" dostaje supporting „Restricted on this device" i nadal prowadzi do Device setup.

**Wzorzec.** M3 `ListItem` + `ModalBottomSheet` na treść pomocniczą; komunikat „co / dlaczego / co dalej".

**Korzyść.** Wdrożeniowiec na zablokowanym terminalu nie utknie w pętli „Allow → nic się nie dzieje".

**Uwaga.** Komendy `adb`/`appops` trzeba zweryfikować na docelowych urządzeniach; w makiecie są przykładem.

### Makieta [`I-04-device-setup-restricted-flex3-light.png`](img/improvements/I-04-device-setup-restricted-flex3-light.png)

Settings na szerokim ekranie (treść max 840dp, wyśrodkowana; rail ukryty jak w 6.9), bottom sheet otwarty dla „Show over other apps":

```
Scaffold(TopAppBar(arrow_back, "Settings", actions = [StatusLabel(Ok,"Running"), OutlinedButton("Stop")]))
└ Column(widthIn(max 840dp))
   ├ SectionHeader "Device setup"
   ├ ListItem(notifications, "Notifications", "Shows access requests and service status.", trailing StatusLabel(Ok, "Allowed"))
   ├ ListItem(layers, "Show over other apps",
   │          supporting "This device doesn't let apps open this setting. Access requests arrive as notifications until an administrator allows it.",
   │          trailing StatusLabel(Neutral, lock, "Restricted"))
   ├ ListItem(leading = Spacer(24dp), headline = "How to turn it on", trailing chevron_right)        ← wiersz-link, wcięty pod poprzedni
   ├ ListItem(keyboard, "Keyboard filter", "Stops scanners and card readers from typing into other apps. Used by 3 plugins.", trailing FilledTonalButton("Turn on"))
   └ SectionHeader "About" …
ModalBottomSheet (szerokość max 640dp, wyśrodkowany)
   ├ Text "Allow showing over other apps" (titleLarge)
   ├ Text "Ask the device administrator to grant this permission, or run this command from a computer:" (bodyMedium)
   ├ CodeBlock("Command", "adb shell appops set dev.duma.android.hal.service SYSTEM_ALERT_WINDOW allow", onCopy)
   ├ CopyableRow("Package", "dev.duma.android.hal.service")
   └ TextButton("Try opening settings again")
```

```
┌──────────────────────────────────────────────────────────────────────────────────────────────┐
│ ← Settings                                                          [✔ Running]  [■ Stop]    │
├──────────────────────────────────────────────────────────────────────────────────────────────┤
│              Device setup                                                                    │
│              🔔 Notifications                                             [✔ Allowed]        │
│                 Shows access requests and service status.                                    │
│              ▤ Show over other apps                                       [🔒 Restricted]    │
│                 This device doesn't let apps open this setting. Access requests arrive…      │
│                 How to turn it on                                                      ›     │
│         ╭──────────────────────────────────────────────────────────────────────╮             │
│         │                              ━━━━                                    │             │
│         │ Allow showing over other apps                                        │             │
│         │ Ask the device administrator to grant this permission, or run this   │             │
│         │ command from a computer:                                             │             │
│         │ ┌ Command ─────────────────────────────────────────────────────────⧉┐│             │
│         │ │ adb shell appops set dev.duma.android.hal.service                 ││             │
│         │ │   SYSTEM_ALERT_WINDOW allow                                       ││             │
│         │ └───────────────────────────────────────────────────────────────────┘│             │
│         │ PACKAGE   dev.duma.android.hal.service                              ⧉│             │
│         │ Try opening settings again                                           │             │
└─────────┴──────────────────────────────────────────────────────────────────────┴─────────────┘
```

---

## 5. Gęstość dotykowa na terminalach — P2, S, bez backendu

**Problem.** Brief §2: terminale obsługiwane szybko, czasem w rękawiczkach. Makiety `pos`/`flex3` używają tych samych rozmiarów co telefon: wiersze list 56–72dp, przyciski 40dp wysokości, strzałki kolejności 48dp obok siebie, na FLEX 3 przy gęstości 204 dpi fizycznie mniejsze niż na telefonie. Najbardziej narażone: trzy przyciski dialogu zgody (odstęp 8dp) i strzałki ↑/↓ przy Switchu.

**Propozycja.** Jedna wartość `LocalHalDensity` (`Standard` / `Comfortable`), domyślnie `Comfortable` we flavourze `sunmi` i przy szerokości ≥ 840dp z ekranem dotykowym: przyciski dialogu zgody 56dp z odstępem 12dp; `IconButton` kolejności 56dp; minimalna wysokość wiersza 72dp; odstęp między Switchem a strzałkami ≥ 24dp. Bez przełącznika w UI (ewentualnie w Settings jako „Larger touch targets", jeśli właściciel chce).

**Wzorzec.** M3 minimum 48dp to dolna granica, nie cel; M3 dopuszcza większe cele na urządzeniach publicznych/kioskowych.

**Korzyść.** Mniej pomyłek w najdroższych miejscach: zgoda i kolejność providerów.

---

## 6. Fokus klawiatury, D-pad i skaner „piszący" — P2, S, bez backendu

**Problem.** Terminale mają klawiatury i skanery działające jak klawiatura (stąd filtr klawiatury). Dwa skutki dla panelu: (a) brak zaprojektowanej kolejności i widoczności fokusu — brief §7 pyt. 7 zostało bez odpowiedzi poza „domyślne zachowanie komponentów"; (b) przy wyłączonym filtrze zeskanowany kod wpisze się w aktywne pole — po rundzie 2 mamy pola „Filter methods" i „Port", a skaner kończy kod Enterem, który może aktywować przycisk w fokusie, w tym „Always allow" w dialogu zgody.

**Propozycja.** (1) Dialog zgody: fokus początkowy na tytule, **żaden przycisk nie ma fokusu domyślnego**, a Enter/Space z klawiatury sprzętowej działa dopiero po jawnym przejściu fokusem (Tab / D-pad) — do tego już przyjęte 800 ms blokady. (2) Kolejność fokusu w list-detail: rail → lista → panel szczegółów; `focusGroup()` na panelach, żeby D-pad nie skakał między nimi. (3) Wyraźny wskaźnik fokusu (M3 focus ring 3dp `secondary`) na kaflach, wierszach i strzałkach. (4) Pola tekstowe nie dostają fokusu automatycznie przy wejściu na ekran.

**Wzorzec.** Android keyboard navigation; M3 focus indicators (WCAG 2.4.7).

**Korzyść.** Zamyka realną ścieżkę przypadkowej zgody: skan kodu w chwili, gdy wyskakuje dialog.

**Do weryfikacji.** Czy okno overlay dostaje zdarzenia klawiszy ze skanera na docelowych urządzeniach — test na FLEX 3 z SS2222 w trybie klawiatury.

---

## 7. Stan aplikacji-pluginów (bundle) — P2, M, średni backend

**Problem.** Pluginy zewnętrzne to osobne aplikacje wykrywane przez intent i podpinane przez `bindService` (`PluginRegistry.kt` 470–530, reakcja na `PACKAGE_ADDED/REMOVED`). UI pokazuje tylko te, które się zarejestrowały. Jeśli bundle jest zainstalowany, ale bind się nie udał albo wersja kontraktu się nie zgadza, plugin po prostu nie istnieje na liście — a to częsty powód pytania „zainstalowałem i nic". Brief §4.1 wymienia to jako brak.

**Propozycja.** W Hardware → Plugins sekcja „Plugin apps" (pod listą) z jednym wierszem na wykryty pakiet: nazwa aplikacji, pakiet, wersja i stan — „Connected · 1 plugin", „Connecting…", „Couldn't connect" (z przyczyną), „Not compatible with this version". Wiersz prowadzi do systemowego ekranu „App info" pakietu. Filtr `Issues` obejmuje pakiety z błędem, a „Needs attention" dostaje wiersz „Dymo plugin app couldn't connect" → Hardware → Plugins.

**Wzorzec.** M3 Lists + `StatusLabel`; nawigacja do `ACTION_APPLICATION_DETAILS_SETTINGS`.

**Backend.** Rejestr musi wystawić listę wykrytych pakietów i stan/ostatni błąd bindowania (dziś tylko logi).

**Korzyść.** Diagnoza instalacji pluginu bez `logcat`.

---

## 8. Powierzchnie systemowe: kafel Quick Settings i skróty — P2, S, bez backendu

**Problem.** Żeby sprawdzić, czy serwis działa, albo go zatrzymać, trzeba otworzyć aplikację lub rozwinąć powiadomienie. Manifest nie deklaruje `TileService` ani skrótów (`grep` po `AndroidManifest.xml`: brak `shortcuts`, `TileService`, `appwidget`).

**Propozycja.** (a) `TileService` (API 24+, czyli cały zakres `minSdk`): kafel „HAL Service" ze stanem aktywny/nieaktywny i podtytułem „Running · 8400" / „Stopped"; tap = start, a przy działającym serwisie otwarcie Overview (zatrzymanie wymaga potwierdzenia, więc nie z kafla); długie przytrzymanie = Overview. (b) Skróty statyczne ikony launchera: „Tokens", „Device setup", „Diagnostics report". Widżetu ekranu głównego nie proponuję — na terminalach w kiosku nie ma gdzie go położyć, a kafel i powiadomienie pokrywają potrzebę.

**Wzorzec.** Android Quick Settings tiles; App shortcuts.

**Korzyść.** Stan serwisu z dowolnego miejsca; szybkie wejście do unieważnienia tokenu.

**Ograniczenie.** W trybie kiosk panel szybkich ustawień bywa wyłączony — to udogodnienie dla telefonów i terminali deweloperskich.

### Makieta [`I-05-quick-settings-tile-phone-dark.png`](img/improvements/I-05-quick-settings-tile-phone-dark.png) — **ilustracja**

To nie jest ekran aplikacji: statyczny composable imitujący panel szybkich ustawień Androida 14 w ciemnym motywie, wyłącznie poglądowo. Wygląd rzeczywisty zależy od wersji systemu i nakładki producenta.

```
Box(fillMaxSize, background #000000)
└ Column(padding 16dp, spacedBy 12dp)
   ├ Text "9:15  Mon, 30 Nov" (titleMedium, biały)
   ├ Grid 2 kolumny × 2 — kafle systemowe: Surface(shape RoundedCornerShape(28dp), height 72dp)
   │     [Internet — aktywny, primaryContainer]   [Bluetooth — nieaktywny, #2A2A2E]
   │     [HAL Service — AKTYWNY: tło primary (#BAC3FF), ikona ic_hal_mark 24dp, Text "HAL Service" (titleSmall), Text "Running · 8400" (bodySmall)]
   │     [Flashlight — nieaktywny]
   ├ Text(labelMedium, onSurfaceVariant) "Illustration — not an app screen"
   └ pod spodem, po odstępie 24dp: ten sam kafel w stanie nieaktywnym: tło #2A2A2E, "HAL Service", "Stopped"
```

```
┌──────────────────────────────┐
│ 9:15   Mon, 30 Nov           │
│ ╭────────────╮╭────────────╮ │
│ │ ▼ Internet ││ ᛒ Bluetooth│ │
│ ╰────────────╯╰────────────╯ │
│ ╭━━━━━━━━━━━━╮╭────────────╮ │
│ ┃ [H] HAL    ┃│ ☼ Flashlig…│ │
│ ┃ Service    ┃│            │ │
│ ┃ Running·84…┃│            │ │
│ ╰━━━━━━━━━━━━╯╰────────────╯ │
│ Illustration — not an app    │
│ screen                       │
│ ╭────────────╮               │
│ │ [H] HAL    │               │
│ │ Service    │               │
│ │ Stopped    │               │
│ ╰────────────╯               │
└──────────────────────────────┘
```

---

## 9. „Copy as…" — P3, S, bez backendu

**Problem.** Deweloper kopiuje adres i przykładowy JSON osobno, potem składa wywołanie ręcznie. Panel jest „żywą dokumentacją" (brief §2, persona 1), ale przykłady nie są od razu wykonywalne.

**Propozycja.** W rozwiniętej `MethodCard` obok kopiowania parametrów menu `more_vert` → „Copy as curl" / „Copy as JavaScript" — fragment złożony z bieżącego adresu, nazwy metody i przykładowych parametrów, z `<token>` jako placeholderem (nigdy z prawdziwym tokenem). To samo na Overview przy adresach: „Copy connect snippet".

**Wzorzec.** M3 `DropdownMenu` przy `IconButton`.

**Korzyść.** Pierwsze wywołanie w minutę. Zastępuje część wartości „testera metod" bez backendu.

**Uwaga.** Dokładny kształt żądania (`POST /api/execute`, nagłówek autoryzacji) trzeba wziąć z `docs/spec` — nie zweryfikowałem go w kodzie.

---

## 10. Drugi ekran (customer display) — P2, S (weryfikacja), bez backendu

**Problem.** Część terminali Sunmi ma ekran klienta; na FLEX 3 jest plugin „Sunmi: Customer Screen" (`sunmi.screen`, `device/04-plugins.png`). Dialog zgody jest oknem systemowym tworzonym z kontekstu serwisu — nie sprawdziłem, na którym wyświetlaczu ląduje i co się dzieje, gdy aplikacja kliencka ma `Presentation` na drugim ekranie. Dialog z nazwą aplikacji i przyciskami zgody nie może pojawić się po stronie klienta sklepu.

**Propozycja.** Jawnie tworzyć okno overlay i Activity zgody na `Display.DEFAULT_DISPLAY` (`createDisplayContext`, `ActivityOptions.setLaunchDisplayId`) i dodać test na urządzeniu z drugim ekranem. W UI nic się nie zmienia.

**Korzyść.** Zamyka ryzyko bezpieczeństwa, którego makiety nie pokażą.

---

## 11. Historia próśb o dostęp — P2, M, backend

**Problem.** Prośba, na którą nikt nie odpowiedział, znika po 60 s bez śladu (`GRANT_DIALOG_TIMEOUT_MS`); to samo przy braku overlay i powiadomień. Integrator widzi po stronie klienta tylko `timeout` i nie wie, czy dialog w ogóle się pokazał. Tokeny pokazują wyłącznie zgody udzielone.

**Propozycja.** Access → trzecia zakładka „Requests": ostatnie 50 próśb z wynikiem (`Allowed for today`, `Always allowed`, `Denied`, `Timed out`, `Not shown — no permission to display`), klient, czas, żądane uprawnienia. „Needs attention" dostaje wiersz „2 requests were not shown" → Access → Requests.

**Backend.** Tabela w Room i zapis w miejscu, gdzie rozstrzyga się `CompletableDeferred`; polityka retencji.

**Korzyść.** Wyjaśnia najczęstszy problem integracyjny („moja aplikacja dostaje timeout").

---

## 12. „Test" urządzenia z panelu — P3, L, backend

**Problem.** Stan „Ready" opisuje routing, nie to, czy sprzęt faktycznie działa; pomoc przy filtrze klawiatury sama mówi „test with the device to confirm". Panel jest tylko do odczytu (brief §4.2).

**Propozycja.** Przy providerze akcja „Test": drukarka — strona testowa, dioda — błysk, skaner — „Scan a code now" z podglądem odczytu; wynik w `Snackbar`/karcie. Wymaga wewnętrznej ścieżki wywołania z pominięciem tokenu, opisu „bezpiecznej metody testowej" w kontrakcie interfejsu i decyzji, czy dostępne w buildzie stable.

**Korzyść.** Domyka diagnozę sprzętu bez aplikacji klienckiej. Największa wartość dla serwisanta, ale też największy koszt i ryzyko (metody z efektem fizycznym).

---

## Czego nie proponuję

- **Widżet ekranu głównego** — terminale w kiosku nie mają pulpitu; kafel i powiadomienie wystarczą.
- **Ustawienie motywu w aplikacji** — motyw systemowy wystarcza; dodatkowy przełącznik to koszt bez zgłoszonej potrzeby.
- **Osobny układ „tablet pionowo"** — klasa medium jest obsłużona (rail, jeden panel, max 840dp); bez dowodu, że ktoś używa terminala pionowo, nie warto dokładać makiet. Jedna kontrolna makieta 800×1280 przy okazji wystarczy.
- **Animacje i haptyka jako osobny temat** — domyślne przejścia Compose/M3 (predictive back, `animateItem` przy zmianie kolejności) są wystarczające; nie widzę problemu, który rozwiązywałyby dodatkowe.

## Lista makiet

| Plik | Propozycja | Uwagi |
|---|---|---|
| [`I-01-diagnostics-report-phone-light.png`](img/improvements/I-01-diagnostics-report-phone-light.png) | 1 | ekran aplikacji |
| [`I-02-overview-stopped-unexpectedly-phone-light.png`](img/improvements/I-02-overview-stopped-unexpectedly-phone-light.png) | 2 | ekran aplikacji |
| [`I-03-grant-request-pl-phone-light.png`](img/improvements/I-03-grant-request-pl-phone-light.png) | 3 | dialog na przyciemnionym tle, jak `04-…` |
| [`I-04-device-setup-restricted-flex3-light.png`](img/improvements/I-04-device-setup-restricted-flex3-light.png) | 4 | Settings 1506×847dp z otwartym bottom sheet |
| [`I-05-quick-settings-tile-phone-dark.png`](img/improvements/I-05-quick-settings-tile-phone-dark.png) | 8 | **ilustracja** imitująca panel systemowy |

## Top 3

1. **Raport diagnostyczny (1)** — najtańsza rzecz o największym wpływie na wsparcie; bez backendu.
2. **Polski w dialogu zgody i powiadomieniach (3)** — dotyczy jedynego ekranu, który widzi operator, i bezpośrednio wpływa na jakość decyzji o dostępie.
3. **„Zatrzymany nieoczekiwanie" + stan „Restricted" (2 i 4)** — obie zamykają sytuacje, w których dzisiejsza specyfikacja mówi użytkownikowi nieprawdę („Stopped" po awarii) albo zostawia go bez wyjścia (zablokowane ustawienia).
