# HAL Service — kolejne propozycje (po koncepcji A)

> Kolejne propozycje usprawnień po wyborze koncepcji A, przygotowane wspólnie z modelem projektowym (Claude Fable), wraz z decyzjami właściciela (kolumna „Decyzja”) i kolejnością wdrożenia. Nie zmieniają przyjętej struktury. Wróć do [README](README.md).

| Raport diagnostyczny | „Stopped unexpectedly” | Dialog zgody po polsku | Kafel Quick Settings (ilustracja) |
|---|---|---|---|
| <img src="img/improvements/I-01-diagnostics-report-phone-light.png" width="200"> | <img src="img/improvements/I-02-overview-stopped-unexpectedly-phone-light.png" width="200"> | <img src="img/improvements/I-03-grant-request-pl-phone-light.png" width="200"> | <img src="img/improvements/I-05-quick-settings-tile-phone-dark.png" width="200"> |

| Widżet mały, 4 stany (ilustracja) | Widżet średni, ciemny (ilustracja) |
|---|---|
| <img src="img/improvements/I-06-widget-small-states-phone-light.png" width="240"> | <img src="img/improvements/I-08-widget-medium-phone-dark.png" width="240"> |

<img src="img/improvements/I-07-widget-medium-flex3-light.png" width="640"><br>Widżet średni na ekranie głównym FLEX 3 (ilustracja)

<img src="img/improvements/I-04-device-setup-restricted-flex3-light.png" width="640"><br>Zablokowane ustawienia (kiosk), FLEX 3

Dwanaście propozycji wykraczających poza [`specyfikacja.md`](specyfikacja.md) w wersji z rundy 5. Żadna nie zmienia przyjętej struktury (4 destynacje, zakładki, „Needs attention" z chevronami). Dowody pochodzą z kodu (`HalService.kt`, `BootReceiver.kt`, `PluginRegistry.kt`, `AndroidManifest.xml`, `res/`), z briefu i ze zrzutów FLEX 3 ([`img/device/`](img/device/INDEX.md)). Fake dane jak w 10.1 propozycji głównej.

Priorytety: **P1** — warto zrobić razem z migracją, **P2** — w kolejnym wydaniu, **P3** — gdy będzie czas. Koszt: S / M / L. „Backend" = zmiana poza warstwą UI (serwis, rejestr, kontrakt pluginów).

## Przegląd

| # | Propozycja | Priorytet | Koszt | Backend | Decyzja |
|---|---|---|---|---|---|
| 1 | Raport diagnostyczny do skopiowania / udostępnienia | P1 | S | nie | PRZYJĘTE |
| 2 | „Zatrzymany nieoczekiwanie" — rozróżnienie przyczyn zatrzymania | P1 | S–M | mały (zapis przyczyny) | PRZYJĘTE |
| 3 | Polski w dialogu zgody i powiadomieniach + język per aplikacja | P1 | S | nie | PRZYJĘTE |
| 4 | Tryb kiosk / ustawienia zablokowane — stan „nie da się otworzyć" | P1 | S | nie | PRZYJĘTE (runda 7) |
| 5 | Gęstość dotykowa na terminalach (rękawiczki) | P2 | S | nie | PRZYJĘTE |
| 6 | Fokus klawiatury / D-pad i skaner „piszący" w polach | P2 | S | nie | PRZYJĘTE |
| 7 | Stan aplikacji-pluginów (bundle): wykryty, łączenie, błąd | P2 | M | średni | PRZYJĘTE |
| 8 | Powierzchnie systemowe: kafel Quick Settings i skróty aplikacji | P2 | S | mały (odbiornik `MY_PACKAGE_REPLACED`, stan z #2) | PRZYJĘTE |
| 9 | „Copy as…" — gotowe fragmenty kodu z adresu i przykładów | P3 | S | nie | OPCJONALNE (P3) |
| 10 | Drugi ekran (customer display) — dialog zawsze na ekranie operatora | P2 | S (weryfikacja) | nie | PRZYJĘTE |
| 11 | Historia próśb o dostęp (w tym nieodebrane) | P2 | M | tak | PRZYJĘTE |
| 12 | „Test" urządzenia z panelu (strona testowa, błysk diody) | P3 | L | tak | ODŁOŻONE |
| 13 | Widżet ekranu głównego (Jetpack Glance) — dodany w rundzie 6 | P2 | M | mały (wspólny z #2) | PRZYJĘTE |

Numeracja jak w tym pliku; w wiadomości koordynatora pozycje 9–11 miały inną kolejność (ekran operatora = tu #10, historia próśb = tu #11, „Copy as…" = tu #9) — decyzje przypisałem po treści.

---

## 1. Raport diagnostyczny — P1, S, bez backendu

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Podoba mi się."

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

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Tak."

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

**Decyzja właściciela (runda 6): PRZYJĘTE — więcej języków niż PL.** „Dialog zgody mógłby być przetłumaczony na kilka języków, w tym polski."

**Problem.** Jedyną osobą, która widzi HAL codziennie, jest operator przy dialogu zgody (brief §2, persona 3), a wszystkie teksty są po angielsku: `res/` ma tylko `values` i `values-night`, brak `values-pl`; `strings.xml` ma 7 wpisów. Operator ma 60 sekund na decyzję w obcym języku.

**Propozycja.** (a) `values-pl` w pierwszej kolejności dla dialogu zgody, obu powiadomień i onboardingu (ok. 30 stringów); panel może zostać po angielsku. (b) `res/xml/locales_config.xml` + `android:localeConfig`, żeby na Androidzie 13+ język aplikacji dało się ustawić niezależnie od języka systemu (terminale bywają skonfigurowane po angielsku). (c) Nazwy urządzeń w `PermissionList` z tej samej mapy co ikony (5.5) — tłumaczalne; surowe `printer.print` zostaje w mono.

**Wzorzec.** Android per-app language preferences; M3 nie zmienia układu — polskie etykiety są dłuższe, więc pionowy stos przycisków (już przyjęty) jest konieczny.

**Zestaw języków (runda 6).** Dialog zgody, powiadomienia, kafel i widżet: **EN** (źródło i fallback), **PL**, **DE**, **ES**, **FR**, **PT** (wariant brazylijski jako `values-pt`). Uzasadnienie: polski — rynek właściciela; niemiecki, hiszpański, francuski i portugalski pokrywają największe rynki handlu detalicznego Europy Zachodniej oraz Amerykę Łacińską, gdzie terminale Android POS są powszechne. To moja ocena bez danych sprzedażowych — właściciel powinien dopasować listę do faktycznych wdrożeń. Kandydat na siódmy: chiński uproszczony (`zh-rCN`, rynek macierzysty Sunmi) — tylko jeśli są tam klienci. Panel administracyjny zostaje po angielsku.

**Mechanizm.**
- Zasoby: `res/values/` (EN) + `values-pl`, `values-de`, `values-es`, `values-fr`, `values-pt`; liczebniki przez `plurals` (polski ma trzy formy: „1 sekundę / 2 sekundy / 5 sekund" — dlatego odliczanie używa skrótu „s").
- Fallback: brak tłumaczenia stringu lub nieobsługiwany język systemu → Android sam bierze `values/` (EN); nie robimy własnej logiki.
- Język per aplikacja: `res/xml/locales_config.xml` z listą powyżej + `android:localeConfig` w manifeście → na Androidzie 13+ użytkownik wybiera język HAL w ustawieniach systemu („App languages"), a aplikacja może go ustawić przez `LocaleManager.setApplicationLocales()`; na starszych — `AppCompatDelegate.setApplicationLocales()` (wymaga zależności appcompat i `autoStoreLocales`) albo po prostu język systemu. Wiersz w Settings: „Language for access requests" → otwiera systemowy ekran języka aplikacji (13+).
- Okno overlay tworzone z kontekstu serwisu musi używać kontekstu z bieżącą konfiguracją języka (`createConfigurationContext`) — inaczej dialog może zostać w starym języku do restartu serwisu. Do sprawdzenia na urządzeniu.
- Dynamiczne treści z deskryptorów (nazwy metod, opisy) pozostają po angielsku; nazwy urządzeń w `PermissionList` pochodzą z mapy w aplikacji, więc są tłumaczone.

**Robocze tłumaczenia — do weryfikacji przez native speakerów** (szczególnie DE/ES/FR/PT; pisane przeze mnie, nie sprawdzone):

| Klucz | EN | PL | DE | ES | FR | PT |
|---|---|---|---|---|---|---|
| `grant_title` | Allow %1$s to use hardware? | Zezwolić aplikacji %1$s na korzystanie ze sprzętu? | %1$s die Nutzung der Hardware erlauben? | ¿Permitir que %1$s use el hardware? | Autoriser %1$s à utiliser le matériel ? | Permitir que %1$s use o hardware? |
| `grant_list_label` | It will be able to use: | Aplikacja będzie mogła używać: | Die App kann dann verwenden: | Podrá usar: | L'application pourra utiliser : | Poderá usar: |
| `grant_allow_today` | Allow for today | Zezwól tylko na dziś | Nur heute erlauben | Permitir solo hoy | Autoriser pour aujourd'hui | Permitir só hoje |
| `grant_allow_always` | Always allow | Zawsze zezwalaj | Immer erlauben | Permitir siempre | Toujours autoriser | Permitir sempre |
| `grant_deny` | Don't allow | Nie zezwalaj | Nicht erlauben | No permitir | Ne pas autoriser | Não permitir |
| `grant_countdown` | Denies automatically in %d s | Automatyczna odmowa za %d s | Wird in %d s automatisch abgelehnt | Se denegará automáticamente en %d s | Refus automatique dans %d s | Será negado automaticamente em %d s |
| `grant_full_title` | Full access requested | Prośba o pełny dostęp | Vollzugriff angefordert | Se solicita acceso completo | Accès complet demandé | Acesso total solicitado |
| `grant_unknown_title` | Unknown app | Nieznana aplikacja | Unbekannte App | Aplicación desconocida | Application inconnue | App desconhecido |
| `notif_service_title` | HAL Service is running | HAL Service działa | HAL Service läuft | HAL Service está en ejecución | HAL Service est en cours d'exécution | HAL Service está em execução |
| `notif_grant_title` | %1$s wants to use hardware | %1$s chce korzystać ze sprzętu | %1$s möchte die Hardware nutzen | %1$s quiere usar el hardware | %1$s souhaite utiliser le matériel | %1$s quer usar o hardware |
| `notif_grant_text` | Tap to review. Denies automatically in 60 s. | Dotknij, aby sprawdzić. Automatyczna odmowa za 60 s. | Zum Prüfen tippen. Wird in 60 s automatisch abgelehnt. | Toca para revisar. Se denegará automáticamente en 60 s. | Appuyez pour vérifier. Refus automatique dans 60 s. | Toque para rever. Será negado automaticamente em 60 s. |
| `state_crashed` (kafel i widżet; krótka forma zamiast „Stopped unexpectedly") | Crashed | Awaria | Abgestürzt | Fallo | Plantage | Falhou |
| `notif_action_review` / `tile_tap_to_start` | Review / Tap to start | Sprawdź / Dotknij, aby uruchomić | Prüfen / Zum Starten tippen | Revisar / Toca para iniciar | Vérifier / Appuyez pour démarrer | Rever / Toque para iniciar |

**Długość „Crashed · Tap to start"** (podtytuł kafla; w widżecie 2×1 te dwa człony są w osobnych liniach): EN 22 znaki, ES „Fallo · Toca para iniciar" 25, PT „Falhou · Toque para iniciar" 27, PL „Awaria · Dotknij, aby uruchomić" 31, FR „Plantage · Appuyez pour démarrer" 32, DE „Abgestürzt · Zum Starten tippen" 31. W kaflu system ucina podtytuł wielokropkiem, więc człon stanu jest pierwszy — ucięcie zjada wezwanie do działania, nie informację. W widżecie 2×1 druga linia ma ok. 104dp (ok. 17–18 znaków przy 12sp): „Tap to start" i „Toca para iniciar" mieszczą się; „Zum Starten tippen" (18), „Toque para iniciar" (18), „Appuyez pour démarrer" (21) i „Dotknij, aby uruchomić" (22) są na granicy lub ponad — dlatego druga linia ma `maxLines = 2`, a skrót awaryjny to samo „Start" / „Starten" / „Démarrer" / „Iniciar" / „Uruchom" (`widget_start_short`), używany, gdy tekst się nie mieści. Do sprawdzenia makietą w DE i FR.

Makieta `I-03` zostaje w wersji polskiej; dodatkowa kontrola długości: wariant niemiecki (najdłuższe etykiety) przy `fontScale` 1,3.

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

**Decyzja właściciela (runda 7): PRZYJĘTE.** „Jeśli nie jest kosztowne, możemy to też zrobić." Koszt S; wchodzi do przyrostu 1.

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

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Możemy."

**Problem.** Brief §2: terminale obsługiwane szybko, czasem w rękawiczkach. Makiety `pos`/`flex3` używają tych samych rozmiarów co telefon: wiersze list 56–72dp, przyciski 40dp wysokości, strzałki kolejności 48dp obok siebie, na FLEX 3 przy gęstości 204 dpi fizycznie mniejsze niż na telefonie. Najbardziej narażone: trzy przyciski dialogu zgody (odstęp 8dp) i strzałki ↑/↓ przy Switchu.

**Propozycja.** Jedna wartość `LocalHalDensity` (`Standard` / `Comfortable`), domyślnie `Comfortable` we flavourze `sunmi` i przy szerokości ≥ 840dp z ekranem dotykowym: przyciski dialogu zgody 56dp z odstępem 12dp; `IconButton` kolejności 56dp; minimalna wysokość wiersza 72dp; odstęp między Switchem a strzałkami ≥ 24dp. Bez przełącznika w UI (ewentualnie w Settings jako „Larger touch targets", jeśli właściciel chce).

**Wzorzec.** M3 minimum 48dp to dolna granica, nie cel; M3 dopuszcza większe cele na urządzeniach publicznych/kioskowych.

**Korzyść.** Mniej pomyłek w najdroższych miejscach: zgoda i kolejność providerów.

---

## 6. Fokus klawiatury, D-pad i skaner „piszący" — P2, S, bez backendu

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Możemy."

**Problem.** Terminale mają klawiatury i skanery działające jak klawiatura (stąd filtr klawiatury). Dwa skutki dla panelu: (a) brak zaprojektowanej kolejności i widoczności fokusu — brief §7 pyt. 7 zostało bez odpowiedzi poza „domyślne zachowanie komponentów"; (b) przy wyłączonym filtrze zeskanowany kod wpisze się w aktywne pole — po rundzie 2 mamy pola „Filter methods" i „Port", a skaner kończy kod Enterem, który może aktywować przycisk w fokusie, w tym „Always allow" w dialogu zgody.

**Propozycja.** (1) Dialog zgody: fokus początkowy na tytule, **żaden przycisk nie ma fokusu domyślnego**, a Enter/Space z klawiatury sprzętowej działa dopiero po jawnym przejściu fokusem (Tab / D-pad) — do tego już przyjęte 800 ms blokady. (2) Kolejność fokusu w list-detail: rail → lista → panel szczegółów; `focusGroup()` na panelach, żeby D-pad nie skakał między nimi. (3) Wyraźny wskaźnik fokusu (M3 focus ring 3dp `secondary`) na kaflach, wierszach i strzałkach. (4) Pola tekstowe nie dostają fokusu automatycznie przy wejściu na ekran.

**Wzorzec.** Android keyboard navigation; M3 focus indicators (WCAG 2.4.7).

**Korzyść.** Zamyka realną ścieżkę przypadkowej zgody: skan kodu w chwili, gdy wyskakuje dialog.

**Do weryfikacji.** Czy okno overlay dostaje zdarzenia klawiszy ze skanera na docelowych urządzeniach — test na FLEX 3 z SS2222 w trybie klawiatury.

---

## 7. Stan aplikacji-pluginów (bundle) — P2, M, średni backend

**Decyzja właściciela (runda 6): PRZYJĘTE.** „To się faktycznie przyda."

**Problem.** Pluginy zewnętrzne to osobne aplikacje wykrywane przez intent i podpinane przez `bindService` (`PluginRegistry.kt` 470–530, reakcja na `PACKAGE_ADDED/REMOVED`). UI pokazuje tylko te, które się zarejestrowały. Jeśli bundle jest zainstalowany, ale bind się nie udał albo wersja kontraktu się nie zgadza, plugin po prostu nie istnieje na liście — a to częsty powód pytania „zainstalowałem i nic". Brief §4.1 wymienia to jako brak.

**Propozycja.** W Hardware → Plugins sekcja „Plugin apps" (pod listą) z jednym wierszem na wykryty pakiet: nazwa aplikacji, pakiet, wersja i stan — „Connected · 1 plugin", „Connecting…", „Couldn't connect" (z przyczyną), „Not compatible with this version". Wiersz prowadzi do systemowego ekranu „App info" pakietu. Filtr `Issues` obejmuje pakiety z błędem, a „Needs attention" dostaje wiersz „Dymo plugin app couldn't connect" → Hardware → Plugins.

**Wzorzec.** M3 Lists + `StatusLabel`; nawigacja do `ACTION_APPLICATION_DETAILS_SETTINGS`.

**Backend.** Rejestr musi wystawić listę wykrytych pakietów i stan/ostatni błąd bindowania (dziś tylko logi).

**Korzyść.** Diagnoza instalacji pluginu bez `logcat`.

---

## 8. Powierzchnie systemowe: kafel Quick Settings i skróty — P2, S, bez backendu

**Decyzja właściciela (runda 6): PRZYJĘTE — kafel ma przede wszystkim pokazać zatrzymany serwis i uruchomić go jednym tapnięciem.** „Kafel, który pokazuje, że serwis nie działa, i uruchamia go po tapnięciu (np. po aktualizacji), byłby dobry."

**Problem.** Żeby sprawdzić, czy serwis działa, albo go zatrzymać, trzeba otworzyć aplikację lub rozwinąć powiadomienie. Manifest nie deklaruje `TileService` ani skrótów (`grep` po `AndroidManifest.xml`: brak `shortcuts`, `TileService`, `appwidget`).

**Propozycja (zaktualizowana w rundzie 6 — główne zadanie kafla: pokazać, że serwis nie działa, i uruchomić go jednym tapnięciem).** (a) `TileService` (API 24+, czyli cały zakres `minSdk`), kafel „HAL Service":

| Stan serwisu | Stan kafla | Podtytuł | Tap |
|---|---|---|---|
| Zatrzymany (przez użytkownika, system, po aktualizacji aplikacji) | `STATE_INACTIVE` | „Tap to start" | **uruchamia serwis bez otwierania aplikacji** (`startForegroundService`), kafel przechodzi w „Starting…" |
| Zatrzymany nieoczekiwanie (#2) | `STATE_INACTIVE` | „Crashed · Tap to start" | jak wyżej |
| Uruchamianie | `STATE_UNAVAILABLE` | „Starting…" | — |
| Działa | `STATE_ACTIVE` | „Running · 8400" | **otwiera Overview** (zwija panel) |

**Decyzja: tap przy działającym serwisie otwiera aplikację, nie zatrzymuje.** Kafel włącz/wyłącz sugerowałby przełącznik, ale zatrzymanie odcina sprzęt wszystkim aplikacjom na działającym terminalu i w panelu wymaga potwierdzenia — przypadkowe dotknięcie w szufladzie nie może tego robić. Zatrzymanie zostaje w aplikacji i w akcji powiadomienia. Długie przytrzymanie = Overview (standard systemu).

**Po aktualizacji aplikacji** proces jest ubijany i `START_STICKY` nie wznawia serwisu, a `BootReceiver` reaguje tylko na `BOOT_COMPLETED`. **Autostart po aktualizacji — decyzja właściciela (runda 7): PRZYJĘTE** („Dobry pomysł."). Odbiornik `ACTION_MY_PACKAGE_REPLACED` startuje serwis tak jak `BootReceiver` po restarcie i odświeża kafel oraz widżety — wtedy „Tap to start" jest zabezpieczeniem, a nie jedyną drogą. Mały backend; wdrażane razem z #2. Kafel odświeża się przez `TileService.requestListeningState()` wywoływane przy każdej zmianie stanu serwisu oraz w `onStartListening()` (odczyt stanu z prefs z #2), więc pokazuje prawdę także wtedy, gdy proces został ubity.

Do weryfikacji na urządzeniach: start usługi pierwszoplanowej z `TileService.onClick()` na Androidzie 12+ (ograniczenia startu FGS z tła) — jeśli system odmówi, fallback: `startActivityAndCollapse()` do przezroczystej Activity, która startuje serwis i się zamyka. (b) Skróty statyczne ikony launchera: „Tokens", „Device setup", „Diagnostics report". Widżet ekranu głównego: patrz #13 (pierwotnie go odrzuciłem — błędnie; właściciel potwierdził, że na ekranie głównym terminali można dodawać widżety).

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
   │     [HAL Service — NIEAKTYWNY (stan główny makiety): tło #2A2A2E, ikona ic_hal_mark 24dp, Text "HAL Service" (titleSmall), Text "Tap to start" (bodySmall)]
   │     [Flashlight — nieaktywny]
   ├ Text(labelMedium, onSurfaceVariant) "Illustration — not an app screen"
   └ pod spodem, po odstępie 24dp, dwa warianty obok siebie z podpisami:
        "Running" — tło primary (#BAC3FF), "HAL Service", "Running · 8400"
        "After a crash" — tło #2A2A2E, "HAL Service", "Crashed · Tap to start"
```

```
┌──────────────────────────────┐
│ 9:15   Mon, 30 Nov           │
│ ╭────────────╮╭────────────╮ │
│ │ ▼ Internet ││ ᛒ Bluetooth│ │
│ ╰────────────╯╰────────────╯ │
│ ╭────────────╮╭────────────╮ │
│ │ [H] HAL    ││ ☼ Flashlig…│ │
│ │ Service    ││            │ │
│ │ Tap to sta…││            │ │
│ ╰────────────╯╰────────────╯ │
│ Illustration — not an app    │
│ screen                       │
│ Running        After a crash │
│ ╭━━━━━━━━━━━━╮╭────────────╮ │
│ ┃ [H] HAL    ┃│ [H] HAL    │ │
│ ┃ Service    ┃│ Service    │ │
│ ┃ Running·84…┃│ Crashed · …│ │
│ ╰━━━━━━━━━━━━╯╰────────────╯ │
└──────────────────────────────┘
```

---

## 9. „Copy as…" — P3, S, bez backendu

**Decyzja właściciela (runda 6): OPCJONALNE (P3) — tylko jeśli tanie.** „Niezbyt potrzebne; jeśli proste, można dodać."

**Problem.** Deweloper kopiuje adres i przykładowy JSON osobno, potem składa wywołanie ręcznie. Panel jest „żywą dokumentacją" (brief §2, persona 1), ale przykłady nie są od razu wykonywalne.

**Propozycja.** W rozwiniętej `MethodCard` obok kopiowania parametrów menu `more_vert` → „Copy as curl" / „Copy as JavaScript" — fragment złożony z bieżącego adresu, nazwy metody i przykładowych parametrów, z `<token>` jako placeholderem (nigdy z prawdziwym tokenem). To samo na Overview przy adresach: „Copy connect snippet".

**Wzorzec.** M3 `DropdownMenu` przy `IconButton`.

**Korzyść.** Pierwsze wywołanie w minutę. Zastępuje część wartości „testera metod" bez backendu.

**Uwaga.** Dokładny kształt żądania (`POST /api/execute`, nagłówek autoryzacji) trzeba wziąć z `docs/spec` — nie zweryfikowałem go w kodzie.

---

## 10. Drugi ekran (customer display) — P2, S (weryfikacja), bez backendu

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Możemy."

**Problem.** Część terminali Sunmi ma ekran klienta; na FLEX 3 jest plugin „Sunmi: Customer Screen" (`sunmi.screen`, `device/04-plugins.png`). Dialog zgody jest oknem systemowym tworzonym z kontekstu serwisu — nie sprawdziłem, na którym wyświetlaczu ląduje i co się dzieje, gdy aplikacja kliencka ma `Presentation` na drugim ekranie. Dialog z nazwą aplikacji i przyciskami zgody nie może pojawić się po stronie klienta sklepu.

**Propozycja.** Jawnie tworzyć okno overlay i Activity zgody na `Display.DEFAULT_DISPLAY` (`createDisplayContext`, `ActivityOptions.setLaunchDisplayId`) i dodać test na urządzeniu z drugim ekranem. W UI nic się nie zmienia.

**Korzyść.** Zamyka ryzyko bezpieczeństwa, którego makiety nie pokażą.

---

## 11. Historia próśb o dostęp — P2, M, backend

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Dodajmy."

**Problem.** Prośba, na którą nikt nie odpowiedział, znika po 60 s bez śladu (`GRANT_DIALOG_TIMEOUT_MS`); to samo przy braku overlay i powiadomień. Integrator widzi po stronie klienta tylko `timeout` i nie wie, czy dialog w ogóle się pokazał. Tokeny pokazują wyłącznie zgody udzielone.

**Propozycja.** Access → trzecia zakładka „Requests": ostatnie 50 próśb z wynikiem (`Allowed for today`, `Always allowed`, `Denied`, `Timed out`, `Not shown — no permission to display`), klient, czas, żądane uprawnienia. „Needs attention" dostaje wiersz „2 requests were not shown" → Access → Requests.

**Backend.** Tabela w Room i zapis w miejscu, gdzie rozstrzyga się `CompletableDeferred`; polityka retencji.

**Korzyść.** Wyjaśnia najczęstszy problem integracyjny („moja aplikacja dostaje timeout").

---

## 12. „Test" urządzenia z panelu — P3, L, backend

**Decyzja właściciela (runda 6): ODŁOŻONE — testy pokrywa na razie web demo.** „Później; na razie testy pokrywa web demo."

**Problem.** Stan „Ready" opisuje routing, nie to, czy sprzęt faktycznie działa; pomoc przy filtrze klawiatury sama mówi „test with the device to confirm". Panel jest tylko do odczytu (brief §4.2).

**Propozycja.** Przy providerze akcja „Test": drukarka — strona testowa, dioda — błysk, skaner — „Scan a code now" z podglądem odczytu; wynik w `Snackbar`/karcie. Wymaga wewnętrznej ścieżki wywołania z pominięciem tokenu, opisu „bezpiecznej metody testowej" w kontrakcie interfejsu i decyzji, czy dostępne w buildzie stable.

**Korzyść.** Domyka diagnozę sprzętu bez aplikacji klienckiej. Największa wartość dla serwisanta, ale też największy koszt i ryzyko (metody z efektem fizycznym).

---

## 13. Widżet ekranu głównego — P2, M, mały backend (wspólny z #2)

**Decyzja właściciela (runda 6): PRZYJĘTE.** „Mylisz się co do widżetów. Na ekranie głównym terminali normalnie można je dodawać. Skoro robimy Quick Settings, dodajmy też widżety."

**Korekta.** W poprzedniej wersji odrzuciłem widżet, zakładając, że terminale w kiosku nie mają pulpitu. To było założenie bez dowodu; na zrzutach z FLEX 3 widać systemowy taskbar z ikonami aplikacji (np. `device/04-plugins.png`), a właściciel potwierdził, że ekran główny terminali przyjmuje widżety.

**Problem.** Stan serwisu widać dziś tylko w aplikacji i w powiadomieniu. Na terminalu, którego ekran główny jest stale widoczny między transakcjami, zatrzymany serwis powinien być widoczny bez żadnej akcji.

**Propozycja.** Jeden widżet w Jetpack Glance (`GlanceAppWidget`), **trzy układy** wybierane rozmiarem: 1×1 (dodany w rundzie 7 na prośbę właściciela), 2×1 i średni.

**Technika i wytyczne Androida dla widżetów:**
- `SizeMode.Responsive(setOf(TINY = DpSize(40.dp, 40.dp), SMALL = DpSize(110.dp, 40.dp), MEDIUM = DpSize(250.dp, 110.dp)))` — układ dobierany do faktycznego rozmiaru; użytkownik może zmieniać rozmiar (`resizeMode="horizontal|vertical"`).
- `appwidget-provider`: `targetCellWidth/Height` 2×1 (domyślny), `minWidth 110dp`, `minHeight 40dp`, `minResizeWidth 40dp` (pozwala zwęzić do 1×1), `maxResizeWidth 360dp`, `maxResizeHeight 180dp`, `widgetCategory="home_screen"`, `description`, **`previewLayout`** (statyczny XML z przykładowym stanem „Running" do pickera na Androidzie 12+) i `previewImage` dla starszych.
- Kształt: tło `GlanceModifier.background(GlanceTheme.colors.widgetBackground).cornerRadius(android.R.dimen.system_app_widget_background_radius)` (Android 12+; starsze — 16dp), padding 12–16dp, wewnętrzne elementy z mniejszym promieniem (`system_app_widget_inner_radius`).
- Kolory: `GlanceTheme(colors = ColorProviders(light = HalLightScheme, dark = HalDarkScheme))` — **stały schemat marki, bez dynamic color**, z tych samych powodów co w aplikacji; widżet przełącza jasny/ciemny z systemem. Statusy: te same role co `StatusLabel` (ikona + tekst + kontener tonalny).
- Typografia Glance: `TextStyle` 14sp/12sp; adres w `FontFamily.Monospace`.
- Cele dotyku ≥ 48dp; cały mały widżet jest jednym celem.
- `contentDescription` na ikonach statusu; tekst stanu zawsze obecny (nie sam kolor).

**Stany i treść:**

| Stan | Mały (ok. 2×1) | Średni (ok. 4×2 / 3×2) |
|---|---|---|
| Running | ikona `check_circle` + „HAL Service" / „Running" | nagłówek: znak marki + „HAL Service" + etykieta „Running"; `127.0.0.1:8400` (mono); przycisk „Open" |
| Running + needs attention | jak wyżej + „· 2 to check" i ikona `warning` zamiast `check_circle` | jak Running + wiersz `warning` „2 things need attention" |
| Stopped | ikona `stop_circle` + „Stopped" / **„Tap to start"** | etykieta „Stopped", „Apps can't reach hardware.", przycisk filled „Start service" |
| Stopped unexpectedly (#2) | ikona `error`, kontener `errorContainer`, linia 1 „Crashed" / linia 2 „Tap to start" (krótka forma uzgodniona w rundzie 7) | kontener `errorContainer`, „Stopped unexpectedly · 08:52", przycisk „Start service" |
| Starting | „Starting…" (bez akcji) | „Starting…" + `LinearProgressIndicator` |

**Układ 1×1 (runda 7).** Sama ikona: kafel marki 40dp (gradient, znak H) z **plakietką stanu** 18dp w prawym dolnym rogu, z białą obwódką 2dp. Stan rozróżnia **kształt i symbol plakietki**, kolor jest dodatkiem:

| Stan | Kształt plakietki | Symbol | Kolor | Etykieta (gdy jest miejsce) | Tap |
|---|---|---|---|---|---|
| Running | koło | ✓ (`check`) | `success` | „Running" | otwiera Overview |
| Needs attention | trójkąt | ! | `warning` | „Check" | otwiera Overview |
| Stopped | kwadrat zaokrąglony | ▶ (`play_arrow`) | `surfaceContainerHighest` / `onSurface` | „Start" | **uruchamia serwis** |
| Crashed | ośmiokąt | ✕ (`close`) | `error` | „Crashed" | **uruchamia serwis** |
| Starting | koło | … (trzy kropki) | neutralny | „Starting" | — |

W stanie Stopped/Crashed kafel marki jest dodatkowo wyszarzony (desaturacja, alfa 60%) — trzeci, niezależny sygnał. Symbol ▶ w stanie Stopped mówi, co zrobi dotknięcie. Etykieta: launchery zwykle nie podpisują widżetów, więc etykietę rysuje sam widżet pod ikoną (`labelSmall` 11sp, jedna linia) tylko wtedy, gdy przydzielona wysokość ≥ 64dp; inaczej jest sama ikona z plakietką, a tekst stanu trafia do `contentDescription` („HAL Service, stopped. Tap to start."). Zachowanie tapnięcia identyczne z kaflem Quick Settings.

**Co robi tap:**

| Element | Running | Stopped / Stopped unexpectedly |
|---|---|---|
| 1×1 i 2×1 (cały widżet) | otwiera Overview | **uruchamia serwis** bez otwierania aplikacji |
| Średni: tło / nagłówek | otwiera Overview | otwiera Overview |
| Średni: wiersz „N things need attention" | otwiera Overview (karta Needs attention) | — |
| Średni: przycisk | „Open" → Overview | „Start service" → uruchamia serwis |
| Średni: adres | otwiera Overview (kopiowanie z widżetu nie jest możliwe bez Activity) | — |

Zatrzymania z widżetu nie ma — z tych samych powodów co w kaflu (wymaga potwierdzenia). Dlatego przy działającym serwisie przycisk to „Open", nie „Stop". Koordynator sugerował „Start/Stop" w średnim widżecie; proponuję tylko Start — jeśli właściciel chce Stop, powinien otwierać aplikację z dialogiem potwierdzenia, a nie zatrzymywać wprost.

**Odświeżanie — push, nie polling.** Serwis wywołuje `HalWidget().updateAll(context)` przy każdej zmianie: start, stop, błąd startu, zmiana portu/hosta, zmiana liczby pozycji attention (uprawnienia, filtr klawiatury, provider). `updatePeriodMillis="0"`. Stan czytany z tego samego źródła co kafel: prefs z #2 (`stoppedBy`, `stoppedAt`) + `isServiceRunning`.

**Luka, o której trzeba wiedzieć:** gdy proces zostanie ubity bez `onDestroy` (crash natywny, „Force stop", aktualizacja aplikacji), nikt nie wyśle aktualizacji i widżet zostanie na „Running". Zabezpieczenia: (1) odbiornik `MY_PACKAGE_REPLACED` (z #8) odświeża widżet i startuje serwis; (2) przy starcie procesu aplikacji — porównanie zapisanego stanu z faktycznym i `updateAll`; (3) zapasowo `WorkManager` co 15–30 min sprawdzający, czy serwis żyje (heartbeat w prefs), który przestawia widżet na „Stopped unexpectedly". Po „Force stop" system i tak blokuje odbiorniki i workery aż do ręcznego uruchomienia — tego stanu widżet nie pokaże poprawnie; to ograniczenie platformy.

**Force stop — analiza (runda 7).** Pytanie właściciela: czy da się coś zrobić, czy trzeba to zaakceptować. Odpowiedź w trzech częściach; elementy oznaczone „do spike'a" to moje rozumienie platformy, nie fakty sprawdzone na urządzeniu.

*Co się dzieje.* „Force stop" przenosi pakiet w stan *stopped*: system ubija procesy, usuwa alarmy i zadania, nie dostarcza broadcastów (w tym `BOOT_COMPLETED` i `updatePeriodMillis`/`onUpdate` widżetu) i — według mojej wiedzy — anuluje `PendingIntent`-y aplikacji. Stan mija dopiero po jawnym uruchomieniu aplikacji przez użytkownika. Ostatnie `RemoteViews` zostają w launcherze, więc widżet dalej pokazuje „Running".

*Tropy koordynatora:*
- **(a) Wskaźnik nieświeżości bez naszego procesu — wykonalne, z ograniczeniami.** `Chronometer` jest dozwolony w `RemoteViews` i tyka w procesie launchera, więc liczy także po ubiciu aplikacji. W Glance da się go osadzić przez `AndroidRemoteViews` (do spike'a: czy `setChronometer` z bazą i formatem działa w tym opakowaniu i czy `SizeMode.Responsive` tego nie psuje). Serwis, póki żyje, co 5 min przestawia bazę (`updateAll` — tanio, bo i tak jest usługą pierwszoplanową). Ograniczenia: `Chronometer` pokazuje tylko rosnący czas w formacie `MM:SS`/`H:MM:SS` z otaczającym tekstem („Checked %s ago"); **nie potrafi** sam zmienić koloru, ukryć się, gdy stan jest świeży, ani przełączyć widżetu na „Stopped" po przekroczeniu progu. Użytkownik musi sam zinterpretować „Checked 47:12 ago". Mieści się tylko w układzie średnim; w 2×1 jako sama liczba, w 1×1 wcale.
- **(b) Tap po force stop — raczej nie zadziała.** Jeśli system anuluje `PendingIntent`-y przy force stop, dotknięcie widżetu nic nie zrobi aż do ręcznego uruchomienia aplikacji. Na Androidzie 15+ — według mojej wiedzy — system sam wyszarza widżety zatrzymanej aplikacji, a dotknięcie uruchamia aplikację; to rozwiązałoby problem bez naszego udziału na nowych urządzeniach. Oba punkty do spike'a (Android 13 na FLEX 3 i emulator 15).
- **(c)** `onUpdate`/`updatePeriodMillis`/WorkManager nie uruchomią się w stanie *stopped* — potwierdzam, nic tu nie pomoże.
- **(d)** Przy następnym uruchomieniu aplikacji `updateAll` + start serwisu natychmiast naprawiają stan — do zrobienia zawsze (`Application.onCreate`).

*Wniosek.*
- **Da się załagodzić** wszystko poza force stop: awaria serwisu, ubicie przez system, aktualizacja aplikacji, restart urządzenia — proces może wtedy wstać sam (`START_STICKY`, `MY_PACKAGE_REPLACED`, `BOOT_COMPLETED`, heartbeat w WorkManagerze) i poprawić widżet oraz kafel.
- **Trzeba zaakceptować**: po force stop na Androidzie < 15 widżet 1×1 i 2×1 pokaże nieaktualne „Running", a dotknięcie może nie działać, dopóki ktoś nie otworzy aplikacji. To świadoma akcja z ustawień systemu (nie zdarza się samoistnie), a po niej i tak nie działa nic — także powiadomienie znika, co jest widocznym sygnałem.
- **Częściowa łagoda**: w układzie średnim linia „Checked mm:ss ago" na `Chronometer` — pokazuje wiek informacji; wdrażać tylko, jeśli spike potwierdzi (a). Kafel Quick Settings jest pod tym względem lepszy od widżetu: system odpytuje `onStartListening()` przy otwarciu panelu… o ile pakiet nie jest w stanie *stopped* (do spike'a).
- **Do spike'a**: (1) czy `PendingIntent` widżetu przeżywa force stop na Androidzie 13; (2) zachowanie widżetu po force stop na Androidzie 15; (3) `Chronometer` przez `AndroidRemoteViews` w Glance; (4) czy kafel odświeża się po force stop.

**Backend.** Mały: wywołania `updateAll` w `HalService`, prefs z #2, heartbeat. Do weryfikacji na urządzeniach: start usługi pierwszoplanowej z kliknięcia widżetu (`actionStartService(isForegroundService = true)`) na Androidzie 12+; fallback jak w kaflu — przezroczysta Activity.

**Korzyść.** Zatrzymany serwis widać na ekranie głównym terminala i da się go wznowić jednym dotknięciem, bez otwierania panelu.

### Makiety — **ilustracje**

Wszystkie trzy to statyczne composable'e Compose imitujące widżet Glance na tle launchera — nie są renderem Glance ani ekranem aplikacji; każda ma podpis „Illustration — not an app screen" (`labelMedium`, w rogu). Tło launchera: gradient neutralny (light `#E9EBF2 → #D5D9E6`, dark `#1B1C22 → #101116`), ikony aplikacji jako kółka 56dp w kolorach `surfaceContainerHigh` z podpisami „Phone", „Browser", „Acme Cashier", „Settings". Widżet: `Surface(shape = RoundedCornerShape(28.dp), color = surfaceContainerLow)`.

#### [`I-06-widget-small-states-phone-light.png`](img/improvements/I-06-widget-small-states-phone-light.png)

Cztery wiersze — po jednym na stan; w każdym po lewej podpis stanu, potem widżet **1×1** (72×72dp) i obok **2×1** (180×72dp). Nazwa pliku bez zmian (re-render).

```
Column(padding 24dp, spacedBy 20dp)
├ Row(nagłówki kolumn, labelMedium): "" · "1×1" · "2×1"
├ StateRow("Running")
│     Tiny:  Box(72dp, shape 20dp, surfaceContainerLow) { BrandTile(40dp) + Badge(circle, success, check) ; Text "Running" (11sp) }
│     Small: Row(padding 12dp) { Box(40dp, circle, successContainer){Icon(check_circle)} ; Column{ "HAL Service" (14sp) ; "Running" (12sp) } }
├ StateRow("Needs attention")
│     Tiny:  BrandTile + Badge(triangle, warning, "!") ; "Check"
│     Small: Box(circle, warningContainer){Icon(warning)} ; "HAL Service" ; "Running · 2 to check"
├ StateRow("Stopped")
│     Tiny:  BrandTile(desaturated, alpha 0.6) + Badge(rounded square, surfaceContainerHighest, play_arrow) ; "Start"
│     Small: Box(circle, surfaceContainerHighest){Icon(stop_circle)} ; "Stopped" ; Text "Tap to start" (12sp, primary)
└ StateRow("Crashed")
      Tiny:  BrandTile(desaturated) + Badge(octagon, error, close) ; "Crashed"
      Small(color = errorContainer): Box(circle, error){Icon(error, onError)} ; "Crashed" ; Text "Tap to start" (12sp, onErrorContainer)
```

W stanach Stopped i Crashed pierwsza linia 2×1 to nazwa stanu (zamiast „HAL Service" — markę niesie tło i kontekst), druga to wezwanie „Tap to start"; dzięki temu oba człony mieszczą się bez ucinania.

```
┌──────────────────────────────┐
│              1×1    2×1      │
│ Running     ╭───╮ ╭─────────╮│
│             │[H]│ │(✔) HAL  ││
│             │ ●✓│ │ Service ││
│             ╰───╯ │ Running ││
│                   ╰─────────╯│
│ Needs       ╭───╮ ╭─────────╮│
│ attention   │[H]│ │(⚠) HAL  ││
│             │ ▲!│ │ Running ││
│             ╰───╯ │ · 2 to… ││
│                   ╰─────────╯│
│ Stopped     ╭───╮ ╭─────────╮│
│             │[h]│ │(■) Stop-││
│             │ ■▶│ │ ped     ││
│             ╰───╯ │ Tap to… ││
│                   ╰─────────╯│
│ Crashed     ╭───╮ ╭━━━━━━━━━╮│
│             │[h]│ ┃(⛔) Cra-┃│
│             │ ⬣✕│ ┃ shed    ┃│
│             ╰───╯ ┃ Tap to… ┃│
│                   ╰━━━━━━━━━╯│
│ Illustration — not an app s… │
└──────────────────────────────┘
```

#### [`I-07-widget-medium-flex3-light.png`](img/improvements/I-07-widget-medium-flex3-light.png)

Ekran główny terminala 1506×847dp: rząd 4 ikon aplikacji u góry po lewej, średni widżet (360×160dp) pod nimi; stan Running + needs attention (dane z 10.1: `127.0.0.1:8400`, 2 pozycje attention).

```
Box(launcher background)
├ Row(padding 48dp, spacedBy 40dp): AppIcon × 4 ("Phone", "Browser", "Acme Cashier", "Settings")
└ MediumWidget(offset 48dp/200dp, size 360×160dp): Column(padding 16dp, spacedBy 8dp)
     ├ Row: kafel marki 24dp · Text "HAL Service" (14sp, medium) · Spacer · StatusLabel(Ok, "Running")
     ├ Text mono "127.0.0.1:8400" (16sp)
     ├ Row(clickable): Icon(warning, tint warning) 20dp · Text "2 things need attention" (14sp) · Icon(chevron_right)
     └ Row(end): FilledTonalButton("Open")
```

```
┌──────────────────────────────────────────────────────────────────────────────────────────────┐
│   (●)        (●)        (●)           (●)                                                    │
│  Phone     Browser   Acme Cashier   Settings                                                 │
│                                                                                              │
│   ╭──────────────────────────────────────╮                                                   │
│   │ [H] HAL Service          [✔ Running] │                                                   │
│   │ 127.0.0.1:8400                       │                                                   │
│   │ ⚠ 2 things need attention          › │                                                   │
│   │                             [ Open ] │                                                   │
│   ╰──────────────────────────────────────╯                                                   │
│                                                                                              │
│                                                          Illustration — not an app screen    │
└──────────────────────────────────────────────────────────────────────────────────────────────┘
```

#### [`I-08-widget-medium-phone-dark.png`](img/improvements/I-08-widget-medium-phone-dark.png)

Ekran główny telefonu, motyw ciemny: rząd 4 ikon, pod nim średni widżet na pełną szerokość siatki (363×160dp), stan **Stopped unexpectedly**; pod spodem drugi egzemplarz w stanie **Stopped** (dla porównania tonu).

```
Column(padding 24dp, spacedBy 24dp)
├ Row: AppIcon × 4
├ MediumWidget(color = errorContainer dark #93000A): Column(padding 16dp, spacedBy 8dp)
│     Row: kafel marki 24dp · "HAL Service" · Spacer · StatusLabel(Error, "Stopped")
│     Text "Stopped unexpectedly · 08:52" (16sp, onErrorContainer)
│     Text "Apps can't reach hardware." (12sp)
│     Row(end): Button("Start service", icon play_arrow)
└ MediumWidget(color = surfaceContainerLow):
      Row: kafel marki · "HAL Service" · Spacer · StatusLabel(Neutral, "Stopped")
      Text "Apps can't reach hardware." (14sp)
      Row(end): Button("Start service", icon play_arrow)
```

```
┌──────────────────────────────┐
│  (●)    (●)    (●)    (●)    │
│ ╭──────────────────────────╮ │
│ │ [H] HAL Service [⛔Stoppd]│ │
│ │ Stopped unexpectedly ·   │ │
│ │ 08:52                    │ │
│ │ Apps can't reach hardware│ │
│ │        [▶ Start service] │ │
│ ╰──────────────────────────╯ │
│ ╭──────────────────────────╮ │
│ │ [H] HAL Service [■Stoppd]│ │
│ │ Apps can't reach hardware│ │
│ │        [▶ Start service] │ │
│ ╰──────────────────────────╯ │
│ Illustration — not an app s… │
└──────────────────────────────┘
```

---

## Czego nie proponuję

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
| [`I-05-quick-settings-tile-phone-dark.png`](img/improvements/I-05-quick-settings-tile-phone-dark.png) | 8 | **ilustracja** imitująca panel systemowy; stan główny „Tap to start" |
| [`I-06-widget-small-states-phone-light.png`](img/improvements/I-06-widget-small-states-phone-light.png) | 13 | **ilustracja**: widżety 1×1 i 2×1 obok siebie w 4 stanach (re-render w rundzie 7) |
| [`I-07-widget-medium-flex3-light.png`](img/improvements/I-07-widget-medium-flex3-light.png) | 13 | **ilustracja**: średni widżet na ekranie głównym terminala |
| [`I-08-widget-medium-phone-dark.png`](img/improvements/I-08-widget-medium-phone-dark.png) | 13 | **ilustracja**: średni widżet, Stopped unexpectedly i Stopped |

## Top 3

1. **Raport diagnostyczny (1)** — najtańsza rzecz o największym wpływie na wsparcie; bez backendu.
2. **Polski w dialogu zgody i powiadomieniach (3)** — dotyczy jedynego ekranu, który widzi operator, i bezpośrednio wpływa na jakość decyzji o dostępie.
3. **„Zatrzymany nieoczekiwanie" + stan „Restricted" (2 i 4)** — obie zamykają sytuacje, w których dzisiejsza specyfikacja mówi użytkownikowi nieprawdę („Stopped" po awarii) albo zostawia go bez wyjścia (zablokowane ustawienia).

## Kolejność wdrożenia (pozycje przyjęte w rundzie 6)

Zależności: #2 (zapis przyczyny zatrzymania) jest źródłem stanu dla kafla (#8) i widżetu (#13); tłumaczenia (#3) obejmują teksty kafla i widżetu, więc ich stringi muszą istnieć przed tłumaczeniem; #7 i #11 wymagają zmian w rejestrze i bazie, więc idą osobno; #1 korzysta z danych #7, ale działa i bez nich.

**Przyrost 0 — spike techniczny** (sekcja „Spike techniczny przed wdrożeniem" niżej): weryfikacja założeń na FLEX 3, telefonie i emulatorach; po nim korekta tego planu. Decyzja właściciela (runda 7): „Przy planowaniu wdrożenia trzeba będzie zrobić spike i dopasować plany do tego, jak rzeczy faktycznie działają."

**Przyrost 1 — razem z migracją dialogu zgody i Overview (bez backendu lub z minimalnym):**
1. #2 Stopped unexpectedly — prefs `stoppedBy`/`stoppedAt`, karta na Overview, odbiornik `MY_PACKAGE_REPLACED` (autostart po aktualizacji — przyjęty w rundzie 7).
2. #6 Fokus klawiatury / skaner + Enter — część implementacji dialogu zgody.
3. #10 Dialog na ekranie operatora — część implementacji okna overlay; test na urządzeniu z drugim ekranem.
4. #5 Gęstość dotykowa — parametr motywu, najtaniej wprowadzić od początku.
5. #3 Języki — infrastruktura (`locales_config`, wszystkie stringi w zasobach) + EN i PL; pozostałe języki po weryfikacji tłumaczeń.
5a. #4 Stan „Restricted" w Device setup (przyjęty w rundzie 7) — razem z ekranem Settings.

**Przyrost 2 — powierzchnie systemowe i wsparcie:**
6. #8 Kafel Quick Settings + skróty — po #2.
7. #13 Widżet (Glance) — po #2; 1×1 i 2×1 najpierw, średni potem; linia „Checked … ago" tylko jeśli spike potwierdzi `Chronometer`.
8. #1 Raport diagnostyczny.
9. #3 cd. — DE, ES, FR, PT po przeglądzie native speakerów, już z tekstami kafla i widżetu.

**Przyrost 3 — wymagające backendu:**
10. #7 Stan aplikacji-pluginów — rejestr wystawia wykryte pakiety i błąd bindowania; raport (#1) dostaje sekcję `pluginApps`.
11. #11 Historia próśb o dostęp — tabela Room, zakładka „Requests", wiersz w Needs attention.

Poza kolejką: #9 (opcjonalne, przy okazji ekranu Methods, jeśli kształt żądania z `docs/spec` jest prosty), #12 (odłożone).

## Spike techniczny przed wdrożeniem (przyrost 0)

Wszystkie założenia z [`specyfikacja.md`](specyfikacja.md) (P), [`koncepcje-v2.md`](koncepcje-v2.md) (V) i tego pliku (I), których nie sprawdziłem na urządzeniu ani w kodzie. Urządzenia: **FLEX 3** (Sunmi, Android 13), **telefon** (dowolny Android 14–15), **emulator** (API 24/26 dla dolnej granicy, API 35 dla nowych ograniczeń). Każdy eksperyment to osobna, jednorazowa gałąź lub aplikacja testowa — nie kod produkcyjny.

| # | Założenie (źródło) | Minimalny eksperyment | Urządzenie | Jeśli fałszywe | Blokuje |
|---|---|---|---|---|---|
| 1 | `ComposeView` działa w oknie `TYPE_APPLICATION_OVERLAY` z własnymi ownerami lifecycle/saved-state (P 7.3) | Serwis dodaje do `WindowManager` `ComposeView` z przyciskiem i licznikiem; obrót, tryb nocny, 10× pokaż/ukryj | FLEX 3, emulator API 24 i 35 | Plan B: `AlertDialog` z motywem M3 i `setView(ComposeView)`; plan C: layout w Views | Dialog zgody (etap 1 migracji) |
| 2 | Okno overlay pokazuje się w trybie kiosk / lock task; Activity z powiadomienia też (P 7.3) | Włączyć lock task dla innej aplikacji, wywołać prośbę o dostęp obiema ścieżkami | FLEX 3 | Tylko jedna ścieżka działa → zmiana kolejności fallbacku; żadna → prośby w kiosku wymagają service key | Dialog zgody |
| 3 | Kontekst serwisu zna bieżący tryb nocny i język; `createConfigurationContext` wystarcza (P 7.3, I #3) | Zmienić motyw i język systemu przy działającym serwisie, pokazać overlay | FLEX 3, telefon | Odczyt `uiMode`/locale z `Resources.getSystem()` przy każdym pokazaniu albo restart serwisu po zmianie konfiguracji | Dialog zgody, #3 |
| 4 | Okno overlay dostaje zdarzenia klawiszy ze skanera-klawiatury; Enter może aktywować przycisk w fokusie (I #6) | Overlay z trzema przyciskami, skan kodu SS2222 w trybie klawiatury, log `dispatchKeyEvent` | FLEX 3 + SS2222 | Jeśli klawisze nie docierają — ryzyka nie ma, #6 ogranicza się do panelu; jeśli docierają — brak fokusu domyślnego jest obowiązkowy | #6 |
| 5 | `filterTouchesWhenObscured` nie blokuje dotyku we własnym oknie overlay, a blokuje przy obcej nakładce (P 7.3) | Overlay + druga aplikacja z nakładką (np. bąbelek czatu) | telefon | Zrezygnować z flagi, zostawić samo opóźnienie 800 ms | Dialog zgody |
| 6 | Dialog zgody da się wymusić na `DEFAULT_DISPLAY`, gdy podłączony jest ekran klienta (I #10) | Urządzenie z drugim ekranem i aplikacją z `Presentation`; wywołać overlay i Activity | terminal Sunmi z ekranem klienta. **Stan na 2026-11-30:** na FLEX 3 Android widział tylko jeden ekran (`displayId 0`), bo drugi ekran nie był podłączony. Po podłączeniu ekran klienta jest widoczny jako zwykły `Display` Androida (mimo sterowania przez SDK), więc test wymaga podłączenia drugiego ekranu w ramach spike'a | `createDisplayContext` + `setLaunchDisplayId`; jeśli się nie da — ostrzeżenie w dokumentacji wdrożeniowej | #10 |
| 7 | Taskbar Sunmi zgłasza się jako inset (`navigationBars` / `tappableElement` / `safeDrawing`) (P 5.4) | Ekran Compose edge-to-edge wypisujący wartości wszystkich typów insetów | FLEX 3 | Stały dolny odstęp 64dp we flavourze `sunmi` | Cały nowy UI na terminalach |
| 8 | Biblioteki adaptacyjne M3 (`NavigationSuiteScaffold`, `ListDetailPaneScaffold`) działają na `minSdk 24` i dobierają rail / dwa panele przy 1280dp i 1506dp (P 6, V) | Szkielet z 4 destynacjami i list-detail; sprawdzić klasę okna i układ | FLEX 3, emulator API 24, tablet 1280×800 | Próg i układ ustawiane ręcznie (`BoxWithConstraints`), jak w makietach | Szkielet nawigacji (etap 2) |
| 9 | Polling statyków `HalService` co 1 s przy widocznym UI jest tani i wystarcza do reaktywności (P 8) | Profil CPU/baterii przez 10 min na Overview; czas reakcji UI na start/stop | FLEX 3 | Wcześniejsze przejście na `StateFlow` w serwisie (etap 7 → etap 2) | Warstwa stanu |
| 10 | `activity-alias` o starej nazwie komponentu zachowuje skróty launchera po zmianie Activity (P 9) | Przypiąć ikonę, zaktualizować build z aliasem, sprawdzić skrót | FLEX 3, telefon | Zostawić klasę `DashboardActivity` jako trampolinę | Przełączenie na nowy UI (etap 6) |
| 11 | Powiadomienie o prośbie: odliczanie chronometrem, `setTimeoutAfter`, akcja „Don't allow" przez receiver, heads-up (P 7.1) | Wysłać takie powiadomienie, zmierzyć zachowanie po 60 s i po akcji | FLEX 3, emulator API 24 | Bez chronometru (statyczny tekst) lub bez akcji Deny | Powiadomienia (etap 1) |
| 12 | Akcja „Stop" z powiadomienia i start z odbiornika `MY_PACKAGE_REPLACED` są dozwolone (start/stop FGS z tła) (P 7.1, I #8) | Zaktualizować APK przez `adb install -r`; sprawdzić, czy receiver startuje serwis | FLEX 3, emulator API 35 | Po aktualizacji tylko powiadomienie „Tap to start" / kafel | #8 (autostart), #2 |
| 13 | `START_STICKY` faktycznie wznawia serwis po ubiciu procesu na Sunmi (agresywne zarządzanie pamięcią?) (I #2) | `adb shell am kill` / `kill -9` procesu; czas do restartu, stan prefs | FLEX 3 | Heartbeat w WorkManagerze staje się głównym mechanizmem wykrywania; komunikat „Stopped unexpectedly" częstszy | #2, #13 |
| 14 | Start usługi pierwszoplanowej z `TileService.onClick()` na Androidzie 12+ (I #8) | Kafel testowy wywołujący `startForegroundService` przy ubitym procesie | FLEX 3, emulator API 35 | Fallback: `startActivityAndCollapse()` do przezroczystej Activity startującej serwis | #8 |
| 15 | Panel Quick Settings i edycja kafli są dostępne na terminalach Sunmi; kafel odświeża się po force stop (I #8, #13) | Dodać kafel na FLEX 3; force stop; otworzyć panel | FLEX 3 | Kafel tylko dla telefonów; na terminalach liczy się widżet | #8 |
| 16 | Start usługi pierwszoplanowej z kliknięcia widżetu Glance (`actionStartService(isForegroundService = true)`) na Androidzie 12+ (I #13) | Widżet testowy z jednym przyciskiem przy ubitym procesie | FLEX 3, emulator API 35 | Fallback jak w #14 (przezroczysta Activity) | #13 |
| 17 | `PendingIntent` widżetu po force stop: przeżywa czy jest anulowany (Android 13); zachowanie widżetu po force stop na Androidzie 15 (I #13) | Force stop z ustawień, dotknąć widżetu; powtórzyć na API 35 | FLEX 3, emulator API 35 | Akceptujemy martwy widżet do ręcznego uruchomienia aplikacji; ewentualnie wskaźnik z #18 | #13 (zakres łagodzenia) |
| 18 | `Chronometer` przez `AndroidRemoteViews` w Glance, z bazą odświeżaną co 5 min, liczy dalej po ubiciu procesu (I #13) | Widżet Glance z `AndroidRemoteViews(Chronometer)`; ubić proces, obserwować 15 min | telefon, FLEX 3 | Bez linii „Checked … ago"; ewentualnie widżet w `RemoteViews` zamiast Glance | #13 (średni układ) |
| 19 | Launcher FLEX 3 przyjmuje widżety 1×1, 2×1 i 4×2 oraz pozwala zmieniać rozmiar; rozmiar komórki (I #13) | Dodać widżet testowy z `SizeMode.Responsive`, odczytać przydzielone rozmiary | FLEX 3 | Dopasować progi rozmiarów; jeśli 1×1 niedostępne — tylko 2×1 i średni | #13 |
| 20 | Wykrycie „ustawienia zablokowane": `ActivityNotFoundException` lub powrót bez zmiany stanu w kiosku/MDM (I #4) | Wywołać trzy intencje ustawień w lock task i pod profilem zarządzanym | FLEX 3 | Stan „Restricted" tylko po wyjątku; bez heurystyki „dwie próby" | #4 |
| 21 | Komendy `appops set … SYSTEM_ALERT_WINDOW allow`, `pm grant … POST_NOTIFICATIONS` i włączenie usługi dostępności przez `settings put secure` działają na Sunmi (I #4) | Wykonać przez `adb` na czystym urządzeniu, sprawdzić stan w aplikacji | FLEX 3 | Instrukcja w arkuszu wskazuje tylko administratora/MDM, bez komend | #4 (treść pomocy) |
| 22 | Język per aplikacja na Androidzie < 13 (`AppCompatDelegate.setApplicationLocales`) działa z `ComponentActivity` i z oknem overlay serwisu (I #3) | Ustawić język aplikacji inny niż systemowy na API 26–32; pokazać Activity i overlay | emulator API 26, 31 | Na < 13 wyłącznie język systemu; wybór języka tylko na 13+ | #3 (zakres) |
| 23 | Schowek z `EXTRA_IS_SENSITIVE` i `FLAG_SECURE` przy odsłoniętym device key zachowują się zgodnie z oczekiwaniem (P 6.8) | Skopiować klucz, sprawdzić podgląd schowka i zrzut ekranu | telefon API 33+, FLEX 3 | Bez `FLAG_SECURE`; tylko maskowanie | Access → Sign-in |
| 24 | Rejestr pluginów może wystawić listę wykrytych pakietów i ostatni błąd bindowania bez przebudowy (I #7) | Analiza `PluginRegistry.discoverExternal` + prototyp pola stanu | kod, telefon z jednym bundlem | #7 rośnie z M do L albo ogranicza się do „zainstalowany, ale brak pluginu" | #7 |
| 25 | Kształt żądania HTTP dla „Copy as curl/JS" jest prosty i stały (I #9) | Porównać `docs/spec` z działającym serwerem (`curl` na `/api/execute`) | telefon lub emulator | #9 odpada (było opcjonalne) | #9 |

Kolejność w spike'u: najpierw 1, 2, 7, 8 (blokują etapy 1–2 migracji), potem 12–19 (kafel i widżet), na końcu reszta. Wynik spike'a: tabela „potwierdzone / obalone / plan zastępczy" i poprawiona kolejność wdrożenia.

## Wyniki spike'a

Weryfikacja na urządzeniach Sunmi (FLEX 3, L3, CPad / OrderPAD 3) w trakcie wdrożenia w PR #29, w dniach 2026-12-01..07. Numeracja jak w tabeli spike'a powyżej; sprawdzono tylko pozycje wymienione tutaj, pozostałe pozostają niezweryfikowane. Gdy urządzenie nie jest wskazane, test wykonano na urządzeniach Sunmi bez rozróżnienia modelu.

| # | Założenie | Status | Urządzenie | Data | Uwagi |
|---|---|---|---|---|---|
| 1 | `ComposeView` w oknie overlay | potwierdzone | Sunmi (zrzut na FLEX 3) | 2026-12-01..07 | Dialog zgody w Compose działa w oknie `TYPE_APPLICATION_OVERLAY`, scrim 50%. |
| 4 | Enter ze skanera-klawiatury zatwierdza przycisk w fokusie (bramka Enter) | potwierdzone symulacją | Sunmi | 2026-12-01..07 | Zdarzenia Enter wysłane przez adb. **Test z prawdziwym skanerem jeszcze nie wykonany.** |
| 6 | Dialog zgody na właściwym ekranie przy ekranie klienta | potwierdzone | Sunmi | 2026-12-01..07 | Dialog zostaje na ekranie operatora. |
| 7 | Taskbar Sunmi zgłasza się jako inset | potwierdzone | FLEX 3 | 2026-12-01..07 | Raportuje `navigationBars` / `tappableElement`. Zasłanianie treści było naszym błędem (brak paddingu), poprawionym. |
| 12 | Restart serwisu po `MY_PACKAGE_REPLACED` | potwierdzone | Sunmi | 2026-12-01..07 | Działa po poprawce regresji. |
| 13 | `START_STICKY` po ubiciu procesu | potwierdzone | Sunmi | 2026-12-01..07 | Serwis wstaje ponownie po ok. 2 s. |
| 14 | Kafel QS może uruchomić FGS bezpośrednio z `onClick` | potwierdzone | Sunmi | 2026-12-01..07 | Fallback z `startActivityAndCollapse` niepotrzebny. |
| 16 | Start serwisu z widżetu Glance | potwierdzone | Sunmi | 2026-12-01..07 | Przez trampolinę (natychmiastowy stan „Uruchamianie…”). |
| 21 | Komendy `appops` działają na Sunmi | potwierdzone | Sunmi | 2026-12-01..07 | Dotyczy `appops`. |

Inne ustalenia z testów:

- Na FLEX 3 wiersz siatki widżetów ma ok. 133 dp; widżet 4×2 jest na tym launcherze niemożliwy (dotyczy założenia 19).
- Limit 10 elementów potomnych kontenera w RemoteViews został osiągnięty w widżecie i naprawiony.
- Na CPad systemowa usługa NFC (`nfc_pn72xx`) zawiesza się po starcie HAL. Problem istniał wcześniej i wymaga osobnego badania.
- Uprawnienia do urządzeń USB są per urządzenie, przyznawane w runtime i należą do pluginów, nie do aplikacji. Powstaje osobne zgłoszenie.
