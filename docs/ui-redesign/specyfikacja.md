# HAL Service (Android) — przegląd UI i propozycja redesignu w Material 3 / Jetpack Compose

> **Uwaga o dokumencie.** To pełna specyfikacja propozycji redesignu, przygotowana jako przegląd projektowy (product design) w systemie Material 3. Właściciel wybrał koncepcję A („Main v2”); zmiany z tej decyzji są w tekście oznaczone **[v2/A]**, a historia rund jest na końcu dokumentu. Zrzuty obecnego UI wyrenderowano w Robolectric/Roborazzi na fałszywych danych, zrzuty z urządzenia pochodzą z Sunmi FLEX 3, a makiety — z modułu Compose Material 3 renderowanego na JVM. Podsumowanie, galeria „przed i po” oraz plan wdrożenia: [README.md](README.md). Koncepcje v2: [koncepcje-v2.md](koncepcje-v2.md); alternatywne podejścia: [alternatywy.md](alternatywy.md). Odwołania do plików PNG są klikalnymi linkami do `img/`; nazwy skrócone (z „…”) lub niedołączone zostały jako zwykły kod.

> **Stan dokumentu (synchronizacja z wdrożeniem).** Projekt jest zaakceptowany i wdrożony (PR #29). Sekcje 4 i 6 opisują **stan po rundzie 9** zgodny z kodem (`service/hal-service/.../service/ui/**`, `surface/`, `auth/`); tam, gdzie wcześniejsze rundy mówiły inaczej, obowiązuje ten opis. Sekcje 2 i 3 (audyt i założenia) opisują UI sprzed redesignu i zostają jako zapis wyjściowy. Makiety, które pokazują układ sprzed rundy 9, mają w tabelach w sekcji 10 dopisek „(starsza wersja)”; aktualne ekrany: [`img/round9/`](img/round9/) i [`img/device-impl/`](img/device-impl/). Etykiety w nawiasach „PL:” to polskie stringi aplikacji (`values-pl`).


Źródła: brief produktu; zrzuty obecnego UI w [`img/current/`](img/current/INDEX.md) (94 pliki, 31 ekranów/stanów, phone light/dark oraz POS 1280×800dp) — przegląd obejmował każdy z 31 ekranów/stanów z indeksu w co najmniej jednym wariancie; uwagi o dark dla ekranów, których wariantu dark nie oglądano, wynikają z kodu (hardkodowane kolory), nie z oględzin. Kod przeczytany w całości: `PluginDetailActivity.kt`, `InterfaceDetailActivity.kt`; fragmentami: `DashboardActivity.kt`, `HalService.kt`; do tego `strings.xml`, manifest, `branding/README.md`. `GrantPermissionActivity.kt` i `GrantOverlayDialog.kt` opisane wg briefu i zrzutów, bez lektury kodu.

Konwencje: nazwy komponentów/API po angielsku (`ListItem`, `NavigationSuiteScaffold`), nazwy plików PNG bez ścieżki dotyczą zrzutów obecnego UI z [`img/current/`](img/current/INDEX.md) (pliki z przedrostkiem `device/` — z [`img/device/`](img/device/INDEX.md); makiety — z [`img/proposed/`](img/proposed/) i [`img/v2/`](img/v2/)). Priorytety: **P1** = blokuje zadanie / błąd dostępności lub bezpieczeństwa, **P2** = wyraźnie utrudnia, **P3** = kosmetyka/spójność. Heksy kolorów oznaczone „≈" są przybliżone i **muszą zostać wygenerowane narzędziem** (Material Theme Builder / `material-color-utilities`) — nie przepisywać ich na ślepo do produkcji.

---

## 1. Streszczenie — 10 najważniejszych zmian

1. **7 sekcji w szufladzie → 4 destynacje** (`Overview`, `Hardware`, `Connections`, `Access`) w `NavigationSuiteScaffold`: `NavigationBar` na compact, `NavigationRail` na medium/expanded. `Settings` jako akcja w top app barze. Szuflada modalna znika — przy 4 równorzędnych celach M3 zaleca navigation bar/rail, nie drawer.
2. **Overview odpowiada na „czy działa i co wymaga uwagi"**: jedna karta statusu z jednym przyciskiem zależnym od stanu (Start *albo* Stop), adresy z kopiowaniem, lista „Needs attention" (brak overlay, brak powiadomień, wyłączony filtr klawiatury, niepołączone aplikacje z pluginami i odrzucone kontrakty, wyłączony provider; **od rundy 9 tylko realne problemy**, brak sprzętu nie jest problemem). Po zatrzymaniu serwisu ekran to wyśrodkowany hero z przyciskiem „Start service” zamiast nieaktualnych adresów. **[v2/A]** Wiersze „Needs attention" to wyłącznie linki z chevronem (decyzja właściciela); od 1200dp Overview ma 3 kolumny, a od 840dp status i Stop są w app barze każdej destynacji.
3. **Dialog zgody zaprojektowany od nowa jako jeden komponent Compose** wspólny dla overlay i Activity: ikona i nazwa klienta, czytelna tożsamość (pakiet / origin / nieznany), uprawnienia pogrupowane, wyraźne ostrzeżenie dla `*`, pasek upływu czasu (`LinearProgressIndicator`) zamiast licznika w etykiecie przycisku, kolejność akcji „Allow for today → Always allow → Don't allow" (najwęższa zgoda pierwsza — zasada najmniejszych uprawnień; to świadome odejście od kolejności systemowego dialogu Androida, który zaczyna od szerszego zakresu), odmowa zawsze ostatnia, nigdy pośrodku.
4. **Statusy jako role semantyczne, nie hardkodowane kolory**: `ok / warning / error / neutral` = tonal container + ikona + tekst. Koniec z rozróżnianiem stanu samym kolorem i alfą 50%.
5. **Motyw M3 z seeda marki `#4C5CF5`** (light + dark z tego samego źródła), dynamic color wyłączony; znika fiolet/teal z szablonu Android Studio i jasny dialog overlay w ciemnym motywie.
6. **List-detail na szerokich ekranach** (`NavigableListDetailPaneScaffold`): na POS 1280×800 lista pluginów/interfejsów/tokenów po lewej, szczegóły po prawej; treść jednokolumnowa ma max-width 840dp. **[v2/A]** Interfejsy pokazywane nazwą i ikoną urządzenia; ekran providerów mówi językiem zadania („Apps that use Printer get the first one that is on and connected").
7. **Szczegóły pluginu i interfejsu w zakładkach** (`SecondaryTabRow`): to, co się konfiguruje (Overview / Providers), jest pierwsze; dokumentacja API to zwinięte, rozwijane karty metod z kopiowaniem JSON. Kolejność providerów przestaje być schowana pod pięcioma blokami kodu.
8. **Tokeny: jawna akcja Revoke** (przycisk w szczegółach + akcja dostępności), swipe pozostaje tylko jako skrót; dialog potwierdzenia mówi, co się stanie; `*` oznaczone jako „Full access".
9. **Onboarding uprawnień zamiast wyrzucania do ustawień systemowych**: ekran „Set up this device" z listą kroków (powiadomienia, overlay, filtr klawiatury) z wyjaśnieniem *po co*, do pominięcia, dostępny później w Settings.
10. **Powiadomienia**: monochromatyczny znak marki, `contentIntent` do aplikacji, akcja Stop; powiadomienie o prośbie z odliczaniem (chronometr), akcjami `Review` / `Deny` i `setTimeoutAfter`.

Dodatkowo: `Snackbar` zamiast `Toast`, wszystkie stringi w zasobach z `plurals` („1 methods" znika), edge-to-edge, device key domyślnie zamaskowany, oznaczenie DEV w UI.

---

## 2. Audyt obecnego UI

### 2.1 Problemy przekrojowe

| # | Problem | P | Zasada | Dowód |
|---|---|---|---|---|
| X1 | Motyw to Material 2 (`Theme.MaterialComponents`) z paletą szablonu (`#6200EE`, teal `#03DAC5`); zero związku z indygo marki. | P2 | M3 Color system: schemat z koloru źródłowego; spójność marki | każdy zrzut, np. [`01-dashboard-running-phone-light.png`](img/current/01-dashboard-running-phone-light.png) |
| X2 | Dark: toolbar `#BB86FC` z białym tytułem — kontrast ≈ 2,6:1. | P1 | WCAG 1.4.3 (4,5:1); M3: `onX` zawsze na `X` | [`01-dashboard-running-phone-dark.png`](img/current/01-dashboard-running-phone-dark.png), [`07-plugins-collapsed-phone-dark.png`](img/current/07-plugins-collapsed-phone-dark.png) |
| X3 | Statusy w zahardkodowanych kolorach: zielony `#2E7D32` na `#121212` ≈ 3,7:1, czerwony `#C62828` ≈ 3,3:1; liczniki „1 methods" w dark prawie niewidoczne (`Color.DKGRAY` ≈ 1,9:1). | P1 | WCAG 1.4.3; M3: role kolorów zamiast literałów | `01-…-phone-dark.png`, [`19-plugin-detail-unsupported-phone-dark.png`](img/current/19-plugin-detail-unsupported-phone-dark.png), `07-…-phone-dark.png` |
| X4 | Stan komunikowany wyłącznie kolorem tekstu i alfą 50% (experimental/unavailable/unsupported, Running/Stopped, GRANTED/NOT GRANTED). | P1 | WCAG 1.4.1 Use of Color; M3 Accessibility: „don't rely on color alone" | [`08-plugins-expanded-full-phone-light.png`](img/current/08-plugins-expanded-full-phone-light.png), [`05-transports-phone-light.png`](img/current/05-transports-phone-light.png), `13-…` |
| X5 | Hierarchia typograficzna odwrócona: nagłówki i nazwy są szare (`Color.GRAY`), a treść drugorzędna czarna; rozmiary 11–20 bez skali; w light nagłówek „Endpoints" ma niższy kontrast niż tekst pod nim. | P2 | M3 Type scale; `onSurface` dla treści głównej, `onSurfaceVariant` dla pomocniczej | [`01-…-full-phone-light.png`](img/current/01-dashboard-running-full-phone-light.png), [`05-transports-phone-light.png`](img/current/05-transports-phone-light.png) |
| X6 | Nawigacja: modalna szuflada z 7 pozycjami bez ikon; „Open Web Demo" (akcja zewnętrzna) udaje destynację; ikona hamburgera ciemna na fiolecie. | P2 | M3 Navigation drawer: dla ≥5 destynacji lub hierarchii; nav bar dla 3–5; destynacja ≠ akcja | [`04-drawer-open-phone-light.png`](img/current/04-drawer-open-phone-light.png) |
| X7 | Brak adaptacji: na 1280dp linie tekstu i przyciski na całą szerokość (przycisk Start ma ~600dp), brak max-width, brak paneli. | P1 (POS to urządzenie docelowe) | Android adaptive layouts; M3 Layout: panes, max line length | [`01-dashboard-running-pos-light.png`](img/current/01-dashboard-running-pos-light.png), [`07-plugins-collapsed-pos-light.png`](img/current/07-plugins-collapsed-pos-light.png), `15-…-pos-light.png`, `22-…-pos-light.png` |
| X8 | Brak reaktywności i stanów pośrednich: brak wskaźnika ładowania podczas startu (polling 5 s bez feedbacku), dane szczegółów czytane raz. | P2 | M3 Progress indicators; komunikowanie stanu systemu | kod `pollServiceReady`, [`03-dashboard-stopped-phone-light.png`](img/current/03-dashboard-stopped-phone-light.png) |
| X9 | Stany puste i błędy to szary tekst w lewym górnym rogu, bez wyjaśnienia i bez akcji. | P2 | M3 empty states: ilustracja/ikona + tytuł + opis + akcja | [`10-tokens-empty-phone-light.png`](img/current/10-tokens-empty-phone-light.png), [`03b-transports-service-not-running-phone-light.png`](img/current/03b-transports-service-not-running-phone-light.png), `21b-…`, `24-…` |
| X10 | `Toast` jako feedback (kopiowanie, błędy walidacji, restart). | P3 | M3 Snackbar; walidacja inline w `TextField.supportingText` | kod, `01-…` (pole portu) |
| X11 | i18n: stringi w kodzie, sklejane zdania, brak `plurals` („1 methods", „1 methods, 1 events"), UPPERCASE w kodzie. | P2 | Android localization; M3 nie używa wersalików w przyciskach | `07-…`, `17-…`, `13-…` |
| X12 | Dostępność: swipe jako jedyna droga do revoke; przyciski `↑ ↓` ok. 40×28dp, znaki Unicode zamiast ikon z opisem; brak `contentDescription`; licznik w etykiecie przycisku zmienia się co sekundę (TalkBack). | P1 | WCAG 2.5.1 Pointer Gestures, 2.5.8 Target Size; M3: cel dotyku 48dp | [`11-tokens-list-phone-light.png`](img/current/11-tokens-list-phone-light.png), [`22-…-full-phone-light.png`](img/current/22-interface-detail-printer-implementors-full-phone-light.png), `25-…` |
| X13 | Brak edge-to-edge (ręczne `statusBarColor`), targetSdk 36 wymusza edge-to-edge — ryzyko treści pod paskami; na FLEX 3 taskbar Sunmi już dziś zasłania treść (2.11). | P1 | Android 15+ edge-to-edge enforcement; `WindowInsets` | brief §5 |
| X14 | Trzy różne style dialogów: Activity (fiolet MDC), overlay (zawsze jasny, teal), revoke (MDC). | P2 | Spójność; M3 Dialogs | [`25-…-light.png`](img/current/25-grant-dialog-package-phone-light.png), [`28-grant-overlay-dialog-phone-dark.png`](img/current/28-grant-overlay-dialog-phone-dark.png), `12-…` |
| X15 | Surowe identyfikatory jako jedyna treść (`magneticCardReader.read`, `interface.printer`), puste pola renderowane („Capabilities:" bez wartości). | P2 | M3 Content design: jasny język; nie pokazuj pustych etykiet | [`08-…-full-phone-light.png`](img/current/08-plugins-expanded-full-phone-light.png) (Demo, definery), `25-…` |
| X16 | Brak oznaczenia wariantu DEV w UI. | P3 | brief §4.7, branding | wszystkie |

### 2.2 Dashboard

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Start i Stop zawsze aktywne, identyczne szare przyciski; brak akcji głównej; nic nie mówi, który ma sens. | P1 | M3 Buttons: jedna akcja o najwyższym nacisku; nieaktywne akcje `enabled=false` lub ukryte | [`01-dashboard-running-phone-light.png`](img/current/01-dashboard-running-phone-light.png), [`03-dashboard-stopped-phone-light.png`](img/current/03-dashboard-stopped-phone-light.png) |
| Po zatrzymaniu Endpoints nadal pokazuje `ws://127.0.0.1:8400/ws` — informacja nieprawdziwa. | P1 | Widoczność stanu systemu | [`03-dashboard-stopped-phone-light.png`](img/current/03-dashboard-stopped-phone-light.png) |
| Adresy jako blok monospace, bez kopiowania; lista REST (5 linii) zajmuje więcej miejsca niż status. | P2 | Zadanie nr 1 z briefu; `ListItem` + trailing action | [`01-…-full-phone-light.png`](img/current/01-dashboard-running-full-phone-light.png) |
| Blok „Server (development)": checkbox + nieopisane pole (`8400` jako hint, bez etykiety), walidacja toastem, tekst „LAN access as local (bind 0.0.0.0 instead of 127.0.0.1)" niezrozumiały i bez ostrzeżenia o ryzyku. | P2 | M3 Text fields: label + supporting/error text | [`01-…-full-phone-light.png`](img/current/01-dashboard-running-full-phone-light.png) |
| Tryb LAN: brak widocznego ostrzeżenia, że serwis jest osiągalny z sieci. | P1 (bezpieczeństwo) | Komunikowanie ryzyka | [`02-dashboard-running-lan-phone-light.png`](img/current/02-dashboard-running-lan-phone-light.png) |
| Brak sygnałów zdrowia: nie widać, że overlay nie jest przyznany, że filtr klawiatury jest wyłączony, ile pluginów nie działa. | P2 | Zadania 3, 6, 7 | `01-…` vs `13-…` |
| POS: dwie trzecie ekranu puste, przyciski 600dp. | P1 | X7 | [`01-dashboard-running-pos-light.png`](img/current/01-dashboard-running-pos-light.png) |

### 2.3 Transports / Broadcasts

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Nazwa transportu szara, status kolorowy — status dominuje nad nazwą; „Running/Stopped" tylko kolorem. | P2 | X4, X5 | [`05-transports-phone-light.png`](img/current/05-transports-phone-light.png) |
| Część wierszy ma Switch, część nie — bez wyjaśnienia, dlaczego AIDL/HTTP nie da się wyłączyć. | P2 | Przewidywalność; `ListItem` supporting text | `05-…` |
| „Android Broadcast: Stopped/off", a w Broadcasts trzy eventy zaznaczone — brak powiązania; użytkownik zaznacza eventy, które nigdzie nie pójdą. | P1 | Zależność nadrzędny–podrzędny; wzorzec „main switch" | `05-…` + [`06-broadcasts-full-phone-light.png`](img/current/06-broadcasts-full-phone-light.png) |
| Eventy jako checkbox + „id — opis" w jednym stringu, bez grupowania po pluginie; zmiana działa natychmiast (to zachowanie Switcha, nie Checkboxa). | P2 | M3 Switch vs Checkbox | `06-…` |
| „Service not running" jako szary tekst, bez przycisku Start. | P2 | X9 | [`03b-transports-service-not-running-phone-light.png`](img/current/03b-transports-service-not-running-phone-light.png) |

### 2.4 Plugins (lista)

| Problem | P | Zasada | PNG |
|---|---|---|---|
| 6 linii na plugin z etykietami „Version:/Source:/Capabilities:" — na telefonie mieszczą się 7 pluginów, skanowanie wolne; brak ikony/stanu dla zdrowych. | P2 | M3 Lists: 1–3 linie, leading/trailing | [`07-plugins-collapsed-phone-light.png`](img/current/07-plugins-collapsed-phone-light.png) |
| Kluczowa diagnostyka (unavailable/unsupported/experimental) **schowana** za przyciskiem „2 experimental + 2 unavailable + 2 unsupported plugins + 6 interface definers" — a to odpowiedź na zadanie nr 3. | P1 | Nie ukrywaj informacji potrzebnej do głównego zadania; `FilterChip` zamiast ukrycia | [`07-…-full-phone-light.png`](img/current/07-plugins-collapsed-full-phone-light.png), [`08-plugins-expanded-full-phone-light.png`](img/current/08-plugins-expanded-full-phone-light.png) |
| Etykieta „Hide hidden plugins". | P3 | Microcopy | `08-…` |
| Status = kolorowy UPPERCASE na końcu linii liczników + alfa 50% (tekst wyłączonych < 3:1). | P1 | X3, X4 | [`08-…-full-phone-light.png`](img/current/08-plugins-expanded-full-phone-light.png) |
| Definery interfejsów jako pluginy „[Interface] Printer" z pustym „Capabilities:" — szum; to nie są pluginy sprzętowe. | P2 | IA: obiekt należy do Interfaces | `08-…` |
| „1 methods", „1 events". | P3 | X11 | `07-…` |
| Brak wyszukiwania/filtrowania przy kilkunastu+ pozycjach. | P3 | M3 Search / Filter chips | `08-…` |
| POS: lista na 1216dp, szczegóły to osobna Activity. | P1 | X7; list-detail | [`07-plugins-collapsed-pos-light.png`](img/current/07-plugins-collapsed-pos-light.png), `08-…-pos-light.png` |

### 2.5 Plugin detail

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Jeden przewijany dokument ~7700px: ustawienia, API, interfejsy; brak nawigacji wewnątrz. | P2 | M3 Tabs dla równorzędnych grup treści | [`15-plugin-detail-settings-methods-events-full-phone-light.png`](img/current/15-plugin-detail-settings-methods-events-full-phone-light.png) |
| Nazwa pluginu zdublowana (toolbar + nagłówek). | P3 | Redundancja | `15-…-phone-light.png` |
| Stan filtra klawiatury „disabled" jako zwykły tekst — a to powód, dla którego czytnik „pisze" w aplikacji klienta. | P1 | Ostrzeżenie jako status + akcja | [`16-plugin-detail-keyboard-filter-external-phone-light.png`](img/current/16-plugin-detail-keyboard-filter-external-phone-light.png) |
| Baner „EXPERIMENTAL PLUGIN" na pluginie, który ma tylko część metod experimental i na liście jest normalny. W kodzie: `isExperimental = desc.experimental \|\| desc.allMethods.any { it.experimental }` — baner i checkbox opt-in pojawiają się przy jednej metodzie experimental; plugin, który ma experimental **tylko eventy**, nie dostaje opt-inu wcale. | P2 | Spójność statusu lista ↔ szczegóły | [`18-plugin-detail-experimental-methods-collapsed-phone-light.png`](img/current/18-plugin-detail-experimental-methods-collapsed-phone-light.png) vs `07-…` |
| Metody/eventy experimental chowane za przyciskiem **osobno w każdej grupie** („2 experimental methods" / „Hide experimental methods", analogicznie eventy) — w pluginie z kilkoma grupami to kilka szarych przycisków wplecionych między metody; po rozwinięciu przycisk „HIDE EXPERIMENTAL METHODS" rozdziela listę. | P2 | Jeden filtr zamiast wielu przełączników widoczności | [`18-…-collapsed-phone-light.png`](img/current/18-plugin-detail-experimental-methods-collapsed-phone-light.png), [`18b-plugin-detail-experimental-methods-expanded-full-phone-light.png`](img/current/18b-plugin-detail-experimental-methods-expanded-full-phone-light.png) |
| Plugin **unavailable** nie ma w szczegółach żadnego oznaczenia (kod sprawdza tylko `getUnsupportedPluginIds()`), choć na liście jest „UNAVAILABLE". | P1 | Spójność statusu; zadanie nr 3 | kod `PluginDetailActivity.onCreate`; brak zrzutu tego stanu |
| Sekcja Interfaces powiela pełne bloki metod kontraktu (z JSON) dla każdego interfejsu „provided", po cichu pomijając metody, których provider nie wspiera (np. `printer.printZpl`), i nie linkuje do ekranu interfejsu. Stany „defined · ignored" mają trzy różne komunikaty szarym tekstem („Contract ignored — interface not registered / the built-in plugin this one displaced still defines it / defined by X"); „Interface not registered" dla bindingu bez kontraktu. | P2 | Jedno źródło prawdy + nawigacja; komunikat = co + dlaczego | [`15-…-full-phone-light.png`](img/current/15-plugin-detail-settings-methods-events-full-phone-light.png), [`15-…-full-pos-light.png`](img/current/15-plugin-detail-settings-methods-events-full-pos-light.png), kod |
| Filtr klawiatury to **jedna usługa dostępności dla całego HAL** — status w panelu pluginu jest globalny, ale wygląda jak ustawienie tego pluginu; reguły to gotowe stringi z rejestru. Ustawienia pluginu znikają bez komunikatu, gdy instancja pluginu jest niedostępna (`getPlugin(id) == null`). Dane czytane raz w `onCreate` (poza statusem filtra). | P3 | Model mentalny; widoczność stanu | `16-…`, kod |
| Plugin w pełni experimental: „API (2 methods, 0 events)" i jeden szary przycisk „2 EXPERIMENTAL METHODS" — wygląda jak pusty ekran. | P2 | Progresywne ujawnianie z kontekstem | [`17-plugin-detail-experimental-plugin-phone-light.png`](img/current/17-plugin-detail-experimental-plugin-phone-light.png) |
| Ustawienia jako Checkboxy zapisywane natychmiast. | P3 | M3: Switch dla ustawień działających od razu | `15-…` |
| Bloki JSON zawsze ciemne `#1E1E1E` (także w light), bez kopiowania; każda metoda zawsze rozwinięta. | P2 | Role `surfaceContainer*`; progresywne ujawnianie | `15-…-full-…`, `22-…` |
| Plakietka „SUPER REQUIRED" pomarańczowa (kolor ostrzeżenia = ten sam co experimental); „needs feature: escpos" na zielonym tle (zielony = sukces). | P2 | Semantyka koloru | `16-…`, [`20-plugin-detail-interface-definer-phone-light.png`](img/current/20-plugin-detail-interface-definer-phone-light.png) |
| „UNSUPPORTED ON THIS DEVICE" bez wyjaśnienia i konsekwencji; w dark czerwony ≈ 3,3:1. | P2 | Komunikat błędu = co + dlaczego + co dalej | [`19-plugin-detail-unsupported-phone-dark.png`](img/current/19-plugin-detail-unsupported-phone-dark.png) |
| Definer: „API (0 methods, 0 events) / No methods or events", potem kontrakt. | P3 | IA | `20-…` |
| Błędy: brak id lub rejestru → toolbar „Plugin" + „Plugin not found"; nieznane id → toolbar z surowym id (`does.not.exist`) + „Plugin descriptor not available"; interfejs → toolbar z id (`nope`) + „Interface not found". Zatrzymany serwis daje ten sam komunikat co nieistniejący obiekt. | P3 | X9 | [`21-plugin-detail-not-found-phone-light.png`](img/current/21-plugin-detail-not-found-phone-light.png), `21b-…`, [`24-interface-detail-not-found-phone-light.png`](img/current/24-interface-detail-not-found-phone-light.png) |
| POS: bloki kodu na 1216dp. | P2 | X7 | `15-…-pos-light.png` |

### 2.6 Interfaces (lista i szczegóły)

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Lista nie pokazuje domyślnego providera; „0/1 providers available" (`light`) nie jest wyróżnione jako problem. | P2 | Zadanie 4; status z ikoną | [`09-interfaces-phone-light.png`](img/current/09-interfaces-phone-light.png) |
| Jedyna edytowalna część (Implementors) jest **na samym dole**, pod 5 metodami z JSON-em. | P1 | Priorytet treści wg zadań | [`22-interface-detail-printer-implementors-full-phone-light.png`](img/current/22-interface-detail-printer-implementors-full-phone-light.png) |
| Provider unavailable/unsupported ma Switch w pozycji „on" (wyszarzony), a „disabled" to tylko słowo w podtytule. | P1 | Kontrolka musi odzwierciedlać stan faktyczny | [`22-…-full-phone-light.png`](img/current/22-interface-detail-printer-implementors-full-phone-light.png) |
| Przyciski ↑/↓ małe, znaki Unicode, bez etykiet; „DEFAULT" tylko niebieskim tekstem. | P1 | X12; Badge/label | `22-…` |
| Wiersz pokazuje tylko `pluginId` — bez nazwy pluginu i bez linku do niego. | P2 | Rozpoznawanie zamiast przypominania | `22-…` |
| „priority 100" — deklarowany przez plugin priorytet, który rozstrzyga kolejność tylko do chwili ręcznego ustawienia przez użytkownika; pokazany bez wyjaśnienia w każdym wierszu. | P3 | Microcopy | `22-…` |
| Wszystkie metody mają „Permission: printer" powtórzone 5×. | P3 | Redundancja | `22-…` |
| Strzałki i Switch działają także dla providerów unsupported/unavailable (wiersz ma tylko `alpha 0.5`, kontrolki są aktywne): można „włączać" i przesuwać providera, który nigdy nie zadziała. Status ma sztywną precedencję `unsupported > unavailable > disabled > DEFAULT > available`, więc wyłączony *i* odłączony provider pokazuje tylko „unavailable". Metody interfejsu nie pokazują plakietek super/experimental, nawet jeśli deskryptor je ustawia. Ekran nie pokazuje, który plugin definiuje interfejs. | P2 | Kontrolka = stan faktyczny; kompletność informacji | [`22-…-full-phone-light.png`](img/current/22-interface-detail-printer-implementors-full-phone-light.png), [`22-…-full-pos-light.png`](img/current/22-interface-detail-printer-implementors-full-pos-light.png), kod `buildImplementorRow` |

### 2.7 Tokens

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Revoke wyłącznie przez swipe; podpowiedź „Swipe to revoke" powtórzona w każdej karcie. | P1 | WCAG 2.5.1; M3: swipe musi mieć alternatywę | [`11-tokens-list-phone-light.png`](img/current/11-tokens-list-phone-light.png) |
| Karta = ściana tekstu z etykietami; token z 8 uprawnieniami zajmuje pół ekranu. | P2 | M3 Lists; list-detail | `11-…` |
| `*` (pełny dostęp, bezterminowo) wygląda identycznie jak `scale.read`. | P1 (bezpieczeństwo) | Wyróżnienie ryzyka | `11-…` (Acme Cashier) |
| Daty jako `2026-11-30 06:15`, bez „za 21 h"; „Expires: never" bez wyróżnienia. | P3 | Czytelność | `11-…` |
| Dialog revoke: tytuł i treść mówią to samo, brak informacji o skutku; oba przyciski w kolorze primary. | P2 | M3 Dialogs: tytuł = pytanie, treść = konsekwencja | [`12-tokens-revoke-dialog-phone-dark.png`](img/current/12-tokens-revoke-dialog-phone-dark.png) |
| Stan pusty: „No active tokens". | P3 | X9 | [`10-tokens-empty-phone-light.png`](img/current/10-tokens-empty-phone-light.png) |

### 2.8 Security

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Uprawnienia Androida jako „Overlay: NOT GRANTED" na czerwono + szary przycisk; brak wyjaśnienia, do czego służą. | P2 | Android permissions UX: wyjaśnij przed prośbą | [`13-security-not-granted-full-phone-light.png`](img/current/13-security-not-granted-full-phone-light.png) |
| Device key (sekret HS256) widoczny jawnie natychmiast po włączeniu; brak maskowania; kopiowanie przez toast. | P1 (bezpieczeństwo) | Sekrety maskowane domyślnie; `ClipDescription.EXTRA_IS_SENSITIVE` | [`14-security-granted-full-phone-light.png`](img/current/14-security-granted-full-phone-light.png) |
| Opis super permissions sformułowany negatywnie („When disabled…") i żargonem („service key JWT"). | P3 | Microcopy | `13-…` |
| Brak filtra klawiatury w tym miejscu (jest tylko w szczegółach pluginu). | P2 | Jedno miejsce dla uprawnień systemowych | `13-…`, `16-…` |
| Przy starcie aplikacja od razu wyrzuca do ustawień „draw over other apps". | P1 | Android: prośba w kontekście, z uzasadnieniem | kod `requestMissingPermissions()` |

### 2.9 Dialog zgody

| Problem | P | Zasada | PNG |
|---|---|---|---|
| Kolejność pionowa „Allow permanently / Deny (42) / Allow for today" — Deny pośrodku, najdalej idąca zgoda pierwsza. | P1 | M3 Dialogs: akcja potwierdzająca ostatnia/najbliżej krawędzi; wzorzec systemowy Androida | [`25-grant-dialog-package-phone-light.png`](img/current/25-grant-dialog-package-phone-light.png) |
| Treść: `"Acme Cashier" (Acme Cashier (com.acme.cashier)) is requesting access to hardware services.` — podwójne nawiasy, zdublowana nazwa; dla nieznanego pakietu `(com.unknown.app (com.unknown.app))`. | P1 | Jasna tożsamość proszącego | `25-…`, [`27-grant-dialog-unknown-package-phone-light.png`](img/current/27-grant-dialog-unknown-package-phone-light.png) |
| `all (*)` w zwykłym zdaniu, bez ostrzeżenia. | P1 | Komunikowanie ryzyka | [`26-grant-dialog-origin-all-permissions-phone-dark.png`](img/current/26-grant-dialog-origin-all-permissions-phone-dark.png) |
| Licznik w etykiecie „Deny (42)" — nie mówi, co się stanie po upływie; zmienia etykietę co sekundę. | P2 | Progress indicator + tekst; a11y | `25-…` |
| Brak ikony aplikacji; nieznany pakiet nie jest oznaczony jako nieznany. | P2 | Zaufanie | `27-…` |
| URL originu łamany w środku hosta („pos.example / -shop.com"). | P3 | Typografia: monospace, łamanie na granicach | `26-…` |
| Overlay zawsze jasny (teal), Activity fioletowa. | P2 | X14 | [`28-grant-overlay-dialog-phone-dark.png`](img/current/28-grant-overlay-dialog-phone-dark.png) |
| Brak ochrony przed przypadkowym tapnięciem — dialog wyskakuje w trakcie pracy w innej aplikacji. | P2 | Zapobieganie błędom | — |

### 2.10 Powiadomienia

Foreground bez `contentIntent` (tap nic nie robi), ikony systemowe `ic_menu_manage`/`ic_dialog_alert`, brak akcji, tekst „Hardware Abstraction Layer is running" (rozwinięcie skrótu zamiast informacji). Grant: brak odliczania, brak akcji Deny, brak listy uprawnień. **P2**, zasada: Android notification anatomy (small icon monochromatyczny, content intent obowiązkowy w praktyce, do 3 akcji).

---

### 2.11 Obserwacje z realnego urządzenia (Sunmi FLEX 3)

Źródło: zrzuty z urządzenia, [`img/device/`](img/device/INDEX.md) (Android 13, 1920×1080 px, gęstość 204 → ok. 1506×847dp landscape, dark, flavour sunmiDevelopment, realne pluginy). Szczegółowo analizowane: `04-plugins`, `10-plugin-detail-printer`, `11b-…-implementors`, `13-grant-dialog-overlay`, `14`/`14b-plugin-detail-settings`; z pozostałych plików cytuję tylko to, co potwierdza indeks zrzutów z urządzenia.

| Obserwacja | Wniosek dla specyfikacji | PNG |
|---|---|---|
| Taskbar Sunmi (ok. 60dp) zasłania dół treści na każdym ekranie; ostatni wiersz listy i ostatni provider są pod nim. Pasek statusu ciemnofioletowy, toolbar jasnofioletowy z białym tytułem — problem X2 potwierdzony na sprzęcie. | Obsługa insetów jest P1, nie P2 (X13). Rail, listy i panele muszą dostać dolny inset; trzeba sprawdzić na urządzeniu, czy taskbar Sunmi zgłasza się jako `navigationBars`/`tappableElement` — patrz 5.4. | [`device/04-plugins.png`](img/device/04-plugins.png), `11b-…` |
| Realne identyfikatory są dłuższe niż w fake danych: `sunmi.printerx.printer.query.getStatus` (38 znaków), nazwy z dwukropkiem („Sunmi: Printer"), grupy nazwane „Query API", „Scanning", „Configuration". | Nazwa metody w `MethodCard` pokazywana względem `pluginId` (`query.getStatus`), pełna po rozwinięciu — 6.4. | [`device/10-plugin-detail-printer.png`](img/device/10-plugin-detail-printer.png) |
| Skala: Sunmi: Printer ma 25 metod i 15 eventów; SS2222 11 metod i 3 eventy. Dokument z rozwiniętymi JSON-ami ma dziesiątki ekranów. | Zwinięte `MethodCard` wystarczają, ale 25 kart wymaga nawigacji: chipy grup + filtr tekstowy od 10 metod przechodzą z (B) do (A) — 6.4. Lista Broadcast events (kilkadziesiąt eventów) dostaje licznik w nagłówku grupy. | [`device/04-plugins.png`](img/device/04-plugins.png), `10-…`, `14b-…` |
| `Capabilities` na realnych pluginach to powtórzony `pluginId` (`sunmi.printerx.printer`). | Wiersz Capabilities ukryty, gdy jedyną wartością jest `pluginId`. | [`device/04-plugins.png`](img/device/04-plugins.png), `14-…` |
| Lista już dziś pomija zerowe liczniki („2 methods", bez „0 events"), ale ma „1 methods". Liczniki szare, w dark ledwo czytelne. | W nowej liście: zero pomijane, plurals poprawne. | [`device/04-plugins.png`](img/device/04-plugins.png) |
| Sunmi: Printer i SS2222 są na liście zwykłymi pluginami, a w szczegółach mają „EXPERIMENTAL PLUGIN" i niezaznaczony opt-in. | Potwierdza 2.5; baner tylko dla `desc.experimental`. | `device/10-…`, `14-…` |
| **SS2222 USB Scanner — najtrudniejszy realny przypadek Plugin detail**: jednocześnie filtr klawiatury (reguła `USB 324F:0113`, status *enabled*), opt-in experimental, 2 ustawienia z dwuzdaniowymi opisami (159 i 208 znaków) i 11 metod w grupach. Na 1506dp opisy ustawień to jedna linia przez cały ekran, przycisk „Open accessibility settings" ma ~1450dp, a filtr *włączony* i tak pokazuje ten przycisk jako główną akcję. | 6.4 obsługuje ten zestaw po trzech korektach: karta filtra w stanie On jest zwinięta do jednego wiersza; opisy ustawień bez limitu linii, max 720dp; kolejność Overview = status → ustawienia → filtr → experimental → about (ustawienia nad kartami systemowymi, bo to one są celem wizyty). Makiety 10a/10b. | [`device/14-plugin-detail-settings.png`](img/device/14-plugin-detail-settings.png), `14b-…` |
| barcodeScanner ma 4 providerów, wszyscy Built-in, priorytety 110/100/50/40; wiersz pokazuje tylko `pluginId` (`sunmi.scanner.ss2222`); strzałki ok. 26×14dp. | Potwierdza 2.6. Przy 4+ providerach strzałki w kolumnie na compact — 6.6. | `device/11b-…` |
| Overlay: jasny dialog systemowy nad ciemną aplikacją, ok. 645dp szerokości, przyciski w jednym rzędzie „ALLOW FOR TODAY … DENY (57)  ALLOW PERMANENTLY" — Deny sąsiaduje z najszerszą zgodą, odstęp ok. 23dp. Żądanie bez `requestedPermissions` daje „all (*)". | Potwierdza 2.9. Na szerokim ekranie zostaje pionowy stos (847dp wysokości wystarcza), max 560dp. | [`device/13-grant-dialog-overlay.png`](img/device/13-grant-dialog-overlay.png) |
| Oba realne tokeny mają `*` (wg `INDEX.md`): klient, który nie poda uprawnień, dostaje pełny dostęp. `*` jest więc przypadkiem **typowym**, nie wyjątkiem. | Czerwony baner przy każdym dialogu = zmęczenie alertami. `*` dostaje ton Warning, Error zostaje dla nieznanej aplikacji — 6.10. | [`device/06-tokens.png`](img/device/06-tokens.png), `13-…` |
| Powiadomienie foreground z generyczną ikoną klucza, bez akcji. | Potwierdza 2.10. | [`device/12-notification-hal-crop.png`](img/device/12-notification-hal-crop.png) |

## 3. Założenia (odpowiedzi na pytania otwarte z briefu)

| # | Pytanie | Przyjęte założenie |
|---|---|---|
| 1 | Narzędzie deweloperskie czy także dla serwisantów? | **Oba.** Pierwsza warstwa (listy, statusy, ustawienia) w języku ludzkim; surowe id/JSON zawsze dostępne, ale jako treść drugorzędna (supporting text, monospace) lub po rozwinięciu. Nic nie jest usuwane. |
| 2 | Ekran startowy | Overview = status + adres + „Needs attention" + skróty z licznikami do Hardware/Access. |
| 3 | Device key jawnie? | **Nie.** Domyślnie zamaskowany, `Show`/`Copy` jawne, schowek z flagą sensitive. Rotacja klucza = propozycja (B), wymaga backendu. |
| 4 | Zakres zmian funkcjonalnych | Rdzeń (A) nie wymaga nowych funkcji backendu poza: reaktywną warstwą stanu, akcją Stop w powiadomieniu, Deny z powiadomienia. Tester metod, log aktywności, revoke all, wyszukiwarka, rotacja klucza = (B). Filtrowanie listy pluginów chipami traktuję jako (A) — to tylko prezentacja danych już dostępnych. |
| 5 | Dialog zgody | Własny Compose (`ComposeView` w oknie overlay + ten sam composable w Activity). Żaden przycisk nie jest „domyślny"; obie zgody mają równy nacisk (tonal), „Allow for today" jest pierwszy. Dla `*` i nieznanego wywołującego — baner ostrzegawczy. |
| 6 | Języki | UI po angielsku, 100% stringów w `strings.xml` + `plurals`. Rekomenduję **`values-pl` w drugim kroku, zaczynając od dialogu zgody i powiadomień** — to jedyne treści, które widzi kasjer (persona 3), a rynek wdrożeń jest polski [założenie]. Panel może zostać EN. |
| 7 | Kiosk/landscape/D-pad | Landscape 1280×800 pierwszoplanowo (klasa expanded). Fokus klawiatury/D-pad: tylko to, co dają komponenty M3 domyślnie + poprawna kolejność fokusu; brak dedykowanego trybu. |
| 8 | Szuflada czy dolna nawigacja | 4 destynacje, bar/rail. Scalenia: Transports+Broadcasts+Endpoints → Connections; Plugins+Interfaces → Hardware (zakładki); Tokens+Device key+Super → Access; uprawnienia Androida → Settings + Overview. |
| 9 | DEV i dynamic color | Chip „DEV" w top app barze/nagłówku raila w żółci marki. Dynamic color **wyłączony**. |
| 10 | Tap w powiadomieniu foreground | Otwiera Overview. Akcja `Stop`. |
| 11 | Ostrzeżenie o filtrze klawiatury poza pluginem | Tak: pozycja w „Needs attention" na Overview, status na liście pluginów, wiersz w Settings → Device setup. |
| 12 | Dostępność | Cel: WCAG 2.1 AA — kontrast 4,5:1, cele 48dp, alternatywy dla gestów, brak informacji samym kolorem, poprawne role i `stateDescription`. |
| + | Potwierdzenie Stop | Stop wymaga `AlertDialog` (rozłącza klientów). Start — nie. |
| + | Ukrywanie pluginów | Domyślnie widoczne wszystkie pluginy sprzętowe pogrupowane wg stanu; z listy pluginów znikają tylko „czyste" definery (bez własnych metod/eventów, których wszystkie kontrakty są honorowane) — są w Interfaces; plugin z odrzuconym kontraktem zostaje na liście. |
| + | Opóźnienie przycisków zgody | Przyciski „Allow…" aktywne po 800 ms od pokazania dialogu (ochrona przed przypadkowym tapnięciem). Do potwierdzenia. |
| + | **Decyzje właściciela (rundy 4–5)** | (1) Wybrana koncepcja A „Main v2" z [`koncepcje-v2.md`](koncepcje-v2.md) — jest częścią tej specyfikacji. (2) Zakładki zostają; jedna długa lista jako ekran startowy odrzucona. (3) „Needs attention": **same chevrony, bez przycisków akcji** — każdy wiersz jest linkiem do ekranu, na którym problem się naprawia. (4) **Otwarte:** czy tabela czasowników („Used for printing", „Used for scanning"…) ma nadpisywać ogólny szablon tekstu na ekranie providerów dla znanych interfejsów — patrz 6.6. |

---

## 4. Architektura informacji

### 4.1 Destynacje najwyższego poziomu

| Destynacja | Ikona (Material Symbols) | Zawartość | Odpowiada na |
|---|---|---|---|
| **Overview** | `dashboard` | status, Start/Stop, adresy, Needs attention, liczniki | „Czy działa? Gdzie się łączyć? Co naprawić?" |
| **Hardware** | `memory` (chip — nawiązanie do znaku marki) | zakładki `Plugins` \| `Interfaces` → szczegóły | „Jaki sprzęt jest obsługiwany i kto go obsługuje?" |
| **Connections** | `lan` | transporty (Commands, Events), eventy broadcast; adres HTTP REST do skopiowania | „Którędy klienci się łączą?" |
| **Access** | `key` | zakładki `Tokens` \| `Requests` (historia próśb) oraz wiersz-link „Access policies” do Settings → Security | „Kto ma dostęp i kto o niego prosił?" |

`Settings` (`settings`) — `IconButton` w top app barze każdej destynacji głównej; **hub z pięcioma grupami** (runda 9): Device and permissions (uprawnienia Androida, filtr klawiatury), Security (super uprawnienia, device key), Widget and tile, For developers (tylko DEV: Server settings, API documentation), About (wersja, wariant, raport diagnostyczny). Web demo nie jest w Settings: wiersz „Try it in the demo” jest w karcie „Connect” na Overview.

**Dlaczego 4:** M3 Navigation bar: 3–5 destynacji o równej wadze; M3 Navigation rail: 3–7. Siedem dzisiejszych sekcji to nie siedem zadań — Broadcasts jest pod-ustawieniem jednego transportu, Security miesza uprawnienia systemowe z polityką autoryzacji (rozdzielone: uprawnienia → Settings → Device and permissions, polityka → Settings → Security). Cztery cele mieszczą się w barze z etykietami na 360dp i odpowiadają czterem pytaniom użytkownika. Settings poza barem, bo jest odwiedzane jednorazowo (wzorzec: akcja w app barze).

### 4.2 Mapowanie stare → nowe

| Stara sekcja | Nowe miejsce |
|---|---|
| Dashboard: status, Start/Stop | Overview → Status card |
| Dashboard: Endpoints (adresy) | Overview → Endpoints card |
| Dashboard: lista REST | Connections → wiersz „HTTP REST” z akcją kopiowania adresu; arkusz „HTTP endpoints” usunięty w rundzie 9, w Settings → For developers link „API documentation” |
| Dashboard: Server (development) | Settings → For developers → „Server settings” (tylko DEV, osobny ekran) |
| Transports | Connections (sekcje Commands / Events) |
| Broadcasts | Connections → Android Broadcast → ekran „Broadcast events" |
| Plugins | Hardware → Plugins |
| Plugins: definery interfejsów | Hardware → Interfaces → szczegóły → zakładka Contract |
| Interfaces | Hardware → Interfaces |
| Tokens | Access → Tokens |
| Security: Super Permissions, Device Key | Settings → Security (wiersz „Access policies” w Access prowadzi tam) |
| Security: Permissions (overlay, notifications) | Settings → Device and permissions; skrót z Overview → Needs attention; onboarding |
| Plugin detail: Keyboard filter | Hardware → plugin → Overview (karta „Keyboard filter”) + Settings → Device and permissions (wiersz „Keyboard filter”); zob. [`keyboard-filter.md`](../spec/keyboard-filter.md) |
| Drawer: Open Web Demo | Overview → Connect → „Try it in the demo” (każdy build) oraz skrót launchera „Open demo” |
| Drawer header: wersja | Settings → About; rail header |
| Dashboard / `MainActivity` (Views) | Compose `MainActivity`; komponent `.service.DashboardActivity` to `activity-alias` na `MainActivity` (skróty launchera i konfiguracje kiosk/MDM nadal działają) |
| `PluginDetailActivity`, `InterfaceDetailActivity` | usunięte; zastępują je Hardware → Plugin detail i Interface detail (6.4, 6.6) |

### 4.3 Drzewo ekranów

```
Onboarding (pierwsze uruchomienie, pomijalny)
MainActivity (Compose; launcher przez activity-alias .service.DashboardActivity) ── NavigationSuiteScaffold
├─ Overview            [Connect → „Try it in the demo” → przeglądarka]
├─ Hardware
│   ├─ [tab] Plugins ──► Plugin detail  [tabs: Overview | Methods | Events | Interfaces]
│   └─ [tab] Interfaces ──► Interface detail [tabs: Providers | Methods | Events]
├─ Connections
│   └─ Broadcast events
├─ Access
│   ├─ [tab] Tokens ──► Token detail ──► Revoke dialog
│   ├─ [tab] Requests ──► Request detail
│   └─ wiersz „Access policies” ──► Settings → Security
└─ Settings (z app baru) — hub 5 grup
    ├─ Device and permissions
    ├─ Security            (super uprawnienia, device key)
    ├─ Widget and tile
    ├─ For developers      (tylko DEV) ──► Server settings (osobny ekran), API documentation (przeglądarka)
    └─ About               ──► Diagnostics report
Poza aplikacją: Grant request (overlay | Activity), powiadomienia (foreground, grant)
```

### 4.4 Przepływy dla top tasks

1. **Czy działa / jaki adres** — otwarcie aplikacji → Overview (0 tapnięć). Kopiowanie adresu: 1 tap.
2. **Prośba o dostęp** — dialog nad aplikacją klienta → 1 tap. Bez overlay: powiadomienie → `Review` → dialog → tap; albo `Deny` wprost z powiadomienia.
3. **Dlaczego plugin nie działa** — Overview „N plugins have problems” (tylko odrzucony kontrakt lub aplikacja z pluginem, która się nie połączyła) → Hardware/Plugins, sekcja „Needs attention” → szczegóły z banerem (co + dlaczego + co zrobić). Plugin „Not connected” nie jest problemem: leży w sekcji „Can be connected”, „Not supported” w zwiniętej „Not for this device”. Wcześniej: Drawer → Plugins → rozwiń ukryte → przewiń.
4. **Domyślny provider** — Hardware → Interfaces → `printer` → zakładka Providers jest pierwsza → strzałki / Switch. Wcześniej: przewinąć całą dokumentację.
5. **Unieważnij token** — Access → token → `Revoke access` → potwierdź.
6. **Uprawnienia Androida** — Overview → wiersz w Needs attention → Settings → Device and permissions (wiersz podświetlony) → `Allow` → system → powrót (stan odświeża się w `ON_RESUME`). Wiersz attention sam nie otwiera ustawień systemu.
7. **Filtr klawiatury** — Overview → wiersz w Needs attention → Settings → Device and permissions → `Turn on` → ustawienia dostępności; albo Hardware → plugin → Overview → karta „Keyboard filter” → `Open accessibility settings`.
8. **Eventy broadcast** — Connections → Android Broadcast → główny przełącznik + lista.
9. **Device key** — Access → „Access policies” (albo Settings → Security) → Switch → `Copy`.
10. **Wypróbuj w demo** — Overview → Connect → „Try it in the demo” (albo skrót launchera „Open demo”).

---

## 5. System wizualny

### 5.1 Kolor

**Źródło:** seed `#4C5CF5`. **Sposób generowania (decyzja): `TonalSpot` + nadpisane role `primary*`.** Cały schemat generujemy z seeda stylem Tonal Spot (`material-kolor`: `dynamicColorScheme(seedColor = #4C5CF5, isDark, style = PaletteStyle.TonalSpot)`, kontrast standard), a następnie przez `.copy(...)` nadpisujemy role primary wartościami z tabeli poniżej (wiersze oznaczone **nadpisane**). Powód: Tonal Spot obcina chromę palety primary do ~36, przez co indygo marki wychodzi szaro-fioletowe (widać to na próbnym renderze motywu — przełączniki i wskaźnik nawigacji nie są rozpoznawalnie „HAL"). `Fidelity`/`Content` odrzucone: dają nasycone kontenery (primaryContainer ≈ kolor źródłowy) i mocniej zabarwione secondary/tertiary, co kłóci się z semantycznymi kolorami statusów; nadpisanie jest deterministyczne i dotyka tylko ról, które niosą markę. Neutralne powierzchnie, secondary, tertiary i error zostają z Tonal Spot. **Stanowisko ws. dynamic color: wyłączony** — (1) marka: indygo ma być rozpoznawalne niezależnie od tapety; (2) dialog zgody powinien wyglądać identycznie zawsze i wszędzie — rozpoznawalność to element bezpieczeństwa; (3) stabilne testy screenshotowe; (4) na części urządzeń docelowych (Android < 12) dynamic color i tak nie istnieje, więc trzeba utrzymywać schemat statyczny — jeden schemat zamiast dwóch. Gradient marki (`#7C8CFF → #4C5CF5 → #2F33C9`) używany **wyłącznie** jako tło kafla ze znakiem (nagłówek raila, About, onboarding) — nie jako tło pasków ani przycisków.

Role (≈ = przybliżone, wygenerować z seeda w Material Theme Builder; wartości poniżej odpowiadają palecie tonalnej indygo, hue ≈ 275):

| Rola | Light | Dark |
|---|---|---|
| `primary` (**nadpisane**) | `#4C5CF5` (dokładny kolor marki; kontrast z bielą ≈ 5:1, z `surface` ≈ 4,8:1) | `#BAC3FF` |
| `onPrimary` (**nadpisane**) | `#FFFFFF` | `#08218A` |
| `primaryContainer` (**nadpisane**) | `#DEE0FF` | `#293CA0` |
| `onPrimaryContainer` (**nadpisane**) | `#00105C` | `#DEE0FF` |
| `inversePrimary` (**nadpisane**) / `surfaceTint` (**nadpisane** = `primary`) | `#BAC3FF` / `#4C5CF5` | `#4C5CF5` / `#BAC3FF` |
| `secondary` | ≈ `#5B5D72` | ≈ `#C3C5DD` |
| `onSecondary` | `#FFFFFF` | ≈ `#2D2F42` |
| `secondaryContainer` | ≈ `#E0E1F9` | ≈ `#434659` |
| `onSecondaryContainer` | ≈ `#181A2C` | ≈ `#E0E1F9` |
| `tertiary` | ≈ `#77536D` | ≈ `#E6BAD7` |
| `tertiaryContainer` | ≈ `#FFD7F1` | ≈ `#5D3C55` |
| `onTertiaryContainer` | ≈ `#2D1228` | ≈ `#FFD7F1` |
| `error` | `#BA1A1A` | `#FFB4AB` |
| `onError` | `#FFFFFF` | `#690005` |
| `errorContainer` | `#FFDAD6` | `#93000A` |
| `onErrorContainer` | `#410002` | `#FFDAD6` |
| `surface` / `background` | ≈ `#FBF8FF` | ≈ `#131318` |
| `onSurface` | ≈ `#1B1B21` | ≈ `#E4E1E9` |
| `onSurfaceVariant` | ≈ `#46464F` | ≈ `#C7C5D0` |
| `surfaceContainerLowest` | `#FFFFFF` | ≈ `#0E0E13` |
| `surfaceContainerLow` | ≈ `#F5F2FA` | ≈ `#1B1B21` |
| `surfaceContainer` | ≈ `#EFEDF4` | ≈ `#1F1F25` |
| `surfaceContainerHigh` | ≈ `#E9E7EF` | ≈ `#2A292F` |
| `surfaceContainerHighest` | ≈ `#E4E1E9` | ≈ `#35343A` |
| `outline` | ≈ `#777680` | ≈ `#91909A` |
| `outlineVariant` | ≈ `#C7C5D0` | ≈ `#46464F` |
| `inverseSurface` / `inverseOnSurface` | ≈ `#303036` / `#F2EFF7` | ≈ `#E4E1E9` / `#303036` |
| `scrim` | `#000000` | `#000000` |

Uwaga: wiersze **nadpisane** to wartości wiążące (dla makiet i produkcji). Pozostałe wiersze (≈) to oczekiwany wynik Tonal Spot — bierzemy to, co zwróci generator, tabela służy tylko do kontroli. Wskaźnik aktywnej destynacji w `NavigationBar`/`NavigationRail` i zaznaczony wiersz listy zostają na `secondaryContainer` (domyślne M3); markę niosą: przyciski filled, Switch, zakładki, `SectionHeader`, linki, pasek postępu, kafel ze znakiem.

**Kolory rozszerzone (extended colors, harmonizowane do primary)** — własne role w `HalColors` udostępniane przez `CompositionLocal` (`LocalHalColors`), bo M3 nie ma ról success/warning:

| Rola | Seed | Light (color / onColor / container / onContainer) | Dark |
|---|---|---|---|
| `success` | `#2E7D32` | ≈ `#2A6B3F` / `#FFFFFF` / `#AEF2BC` / `#00210E` | ≈ `#93D5A2` / `#003919` / `#0C5129` / `#AEF2BC` |
| `warning` | `#FFD43B` (żółć DEV — jeden żółty w całym produkcie) | ≈ `#7A5900` / `#FFFFFF` / `#FFDEA3` / `#261900` | ≈ `#F5BE48` / `#402D00` / `#5C4300` / `#FFDEA3` |

**Mapowanie statusów** — zawsze trójka *ikona + tekst + kontener tonalny*; komponent `StatusLabel(status, text)`:

| Status | Znaczenie w domenie | Kontener / treść | Ikona | Tekst |
|---|---|---|---|---|
| `Ok` | serwis działa, plugin aktywny, transport działa, uprawnienie przyznane | `successContainer` / `onSuccessContainer` | `check_circle` | Running · Active · On · Allowed |
| `Warning` | **Problem** (runda 9): odrzucony kontrakt, wyłączony provider, filtr klawiatury wyłączony, brak overlay, LAN, pełny dostęp bezterminowo; baner pluginu eksperymentalnego | `warningContainer` / `onWarningContainer` | `warning` (experimental: `science`) | Experimental · Needs setup · Off |
| `Error` | serwis nie wystartował lub zatrzymał się nieoczekiwanie, błąd, interfejs „niezarejestrowany” (binding bez definera), nieznana aplikacja w dialogu zgody | `errorContainer` / `onErrorContainer` | `error` | Failed · Interface not registered |
| `Neutral` | **Stan / Nie dotyczy** (runda 9): „Not connected”, „Not supported” (`block`), „Experimental · off”; stopped (świadomie), wyłączone przez użytkownika, wygasłe | `surfaceContainerHighest` / `onSurfaceVariant` | `usb_off` (unavailable), `stop_circle` (stopped), `toggle_off` | Not connected · Stopped · Off |
| `Info` | Default provider, Built-in/External, Super, plugin eksperymentalny z opt-inem | `secondaryContainer` / `onSecondaryContainer` (Default: `primaryContainer`) | `star` (default), `admin_panel_settings` (super) | Default · Super |

„Serwis zatrzymany" jest **neutralny**, nie czerwony: zatrzymanie to decyzja użytkownika, nie awaria. Czerwony zarezerwowany dla błędów i ryzyka.

Wyłączenie elementu (unsupported, opt-out) komunikuje `StatusLabel` + `onSurfaceVariant` dla tekstu, **bez alfy na całym wierszu** (alfa 50% łamie kontrast). M3 „disabled" (38% alfa) tylko dla faktycznie nieinteraktywnych kontrolek.

### 5.2 Typografia

Domyślna skala M3 (`Typography()`, Roboto/systemowa) — bez własnego kroju. Użycie:

| Zastosowanie | Styl |
|---|---|
| Tytuł w `TopAppBar` | `titleLarge` (22sp) |
| Nagłówek karty statusu („Running") | `headlineSmall` |
| Nagłówki sekcji | `titleSmall`, kolor `primary` (wzorzec list ustawień M3) |
| `ListItem` headline / supporting / overline | `bodyLarge` / `bodyMedium` / `labelSmall` |
| Etykiety chipów, StatusLabel | `labelMedium` / `labelLarge` |
| Tekst pomocniczy, podpisy | `bodySmall`, `onSurfaceVariant` |
| **Mono** — id, URL, permission, JSON, klucz | `HalType.monoBody` = `bodyMedium` + `FontFamily.Monospace`; `HalType.monoSmall` = `bodySmall` + `FontFamily.Monospace` (JSON: 13sp/18sp) |

Zasady: sentence case wszędzie (żadnych wersalików); jednostki zawsze `sp`; identyfikatory w mono i w kolorze `onSurfaceVariant`, gdy towarzyszą nazwie; długie id łamane (`softWrap`) lub `TextOverflow.MiddleEllipsis` dla tokenów/certyfikatów.

### 5.3 Kształty

Domyślna skala M3 (`Shapes()`): `extraSmall` 4dp (bloki kodu? — nie: patrz niżej), `small` 8dp (chipy, StatusLabel), `medium` 12dp (karty, bloki kodu), `large` 16dp, `extraLarge` 28dp (dialogi, bottom sheet — góra), `full` (przyciski, Switch, badge). Kafel ze znakiem marki: zaokrąglenie 22% boku (jak adaptive icon), niezależne od skali.

### 5.4 Odstępy i siatka

Siatka 4dp; odstępy 4 / 8 / 12 / 16 / 24 / 32. Cele dotyku ≥ 48×48dp (`minimumInteractiveComponentSize` — domyślne w M3).

| Window size class (szerokość) | Nawigacja | Marginesy boczne | Układ treści |
|---|---|---|---|
| Compact (< 600dp) | `NavigationBar` | 16dp | 1 kolumna, pełna szerokość |
| Medium (600–839dp) | `NavigationRail` | 24dp | 1 panel; treść wyśrodkowana, max 840dp; list-detail jako pojedynczy panel |
| Expanded (840–1199dp) i Large (≥ 1200dp — POS 1280×800) | `NavigationRail` (80dp) | 24dp | 2 panele: lista 360dp + szczegóły (reszta); treść panelu szczegółów wyrównana do lewej z paddingiem 24dp i max-width 840dp (nagłówek, zakładki i treść na tej samej lewej krawędzi); ekrany jednopanelowe: siatka 2 kolumn kart, max 1040dp, wyśrodkowana. Sprawdzone dla FLEX 3 (ok. 1506dp): rail 80 + lista 360 + szczegóły 1066 → treść 840 + wolne 200dp z prawej; Overview/Connections 1040 z marginesami po ok. 190dp. Wartości zostają; listy nie poszerzamy (najdłuższe realne nazwy i id mieszczą się w 360dp w 3 liniach). **[v2/A] Overview:** 840–1199dp — 2 kolumny (max 1040dp); ≥ 1200dp — 3 kolumny (max 1320dp, wyśrodkowane; na FLEX 3 kolumny po ok. 429dp) |

Uwaga: 1280dp to w nowych breakpointach M3 klasa „Large"; `currentWindowAdaptiveInfo().windowSizeClass` zgłosi ją jako Expanded, o ile nie włączy się breakpointów V2 — traktujemy obie identycznie. Okna o **compact height** (< 480dp, telefon poziomo): `NavigationRail` zamiast bara (domyślne zachowanie `NavigationSuiteScaffold`), top app bar zawsze small.

Odstępy wewnątrz: karta — padding 16dp; między kartami 12dp (compact) / 16dp (expanded); `ListItem` domyślne M3 (min 56/72/88dp); nagłówek sekcji: 24dp nad, 8dp pod, wcięcie 16dp.

Edge-to-edge: `enableEdgeToEdge()`; `Scaffold` przekazuje `contentWindowInsets`; listy dostają `contentPadding` z insetów (treść przewija się pod przezroczysty pasek nawigacji gestów); `TopAppBar` z `scrollBehavior = pinnedScrollBehavior()` (kolor `surface` → `surfaceContainer` przy przewinięciu); `NavigationBar` sam obsługuje dolny inset; rail — `WindowInsets.displayCutout` + `systemBars` z lewej (ważne na terminalach landscape).
**Taskbar Sunmi (P1):** na FLEX 3 systemowy taskbar (ok. 60dp) dziś zasłania treść. Każdy przewijany kontener dostaje dolny `contentPadding` z `WindowInsets.safeDrawing` (nie tylko `navigationBars`), a `NavigationRail` `windowInsets = WindowInsets.safeDrawing.only(Start + Vertical)`. Do weryfikacji na urządzeniu: czy taskbar zgłasza inset (`navigationBars` lub `tappableElement`); jeśli nie zgłasza żadnego, potrzebny fallback — stały dolny odstęp 64dp w flavourze `sunmi`. Makiety renderujemy bez taskbara.

### 5.5 Ikony

Material Symbols **Outlined**, 24dp, waga 400; wypełnione (`FILL 1`) tylko dla aktywnej destynacji nawigacji (wzorzec M3). Jako `ImageVector`/XML vector drawable wyeksportowane z fonts.google.com/icons (nie `material-icons-extended` — biblioteka jest zamrożona i nie zawiera części symboli).

| Kontekst | Symbole |
|---|---|
| Nawigacja | `dashboard`, `memory`, `lan`, `key`, `settings` |
| Statusy | `check_circle`, `warning`, `error`, `block`, `usb_off`, `stop_circle`, `science`, `info` |
| Obiekty | `memory` (plugin wbudowany), `extension` (plugin zewnętrzny), `schema` (interfejs), `android` (klient-aplikacja), `language` (klient web), `dns` (klient-serwis), `help` (nieznany), `cell_tower` (broadcast), `http`, `swap_horiz` (WebSocket), `link` (AIDL), `send` (Intent) |
| Akcje | `content_copy`, `open_in_new`, `arrow_upward`, `arrow_downward`, `expand_more`, `expand_less`, `visibility`, `visibility_off`, `key_off` (revoke), `play_arrow`, `stop`, `refresh`, `arrow_back`, `chevron_right`, `filter_list`, `search` |
| Uprawnienia | `notifications`, `layers` (overlay), `keyboard` (filtr klawiatury), `admin_panel_settings` (super), `all_inclusive` (pełny dostęp / bezterminowo), `schedule`, `timer` |
| Urządzenia (interfejsy) **[v2/A]** | mapa w aplikacji `interfaceId → ikona`: `printer` → `print`, `barcodeScanner` → `barcode_scanner`, `magneticCardReader` → `credit_card`, `scale` → `scale`, `light` → `lightbulb`, `demo` → `science`; nieznany → `schema`. Nazwa urządzenia z deskryptora definera („[Interface] Printer" → „Printer"), brak → `interfaceId`. Używane na liście Interfaces, w nagłówku Interface detail, w kolumnie Interfaces na Overview i w `PermissionList` dialogu zgody. |

Znak marki: istniejący `ic_launcher_monochrome` (ścieżka z siatki 108) jako `ic_hal_mark` 24dp — nagłówek raila, About, onboarding, powiadomienia. Zgodnie z brandingiem: biały znak tylko na kaflu gradientowym; na `surface` znak w `primary`.

### 5.6 Oznaczenie wariantu DEV

- Komponent `DevBadge`: tekst „DEV", `labelSmall` bold, tło `#FFD43B`, tekst `#1A1A1A` (stałe w obu motywach — kontrast ≈ 12:1), kształt `extraSmall` 4dp, padding 6×2dp.
- Położenie: w `TopAppBar` destynacji głównych tuż za tytułem (`title = { Row { Text("Overview"); DevBadge() } }`); w nagłówku `NavigationRail` pod kaflem ze znakiem; w Settings → About jako wiersz „Build: Generic · Development".
- Funkcje dostępne tylko w DEV (Server settings, LAN) mają `DevBadge` w wierszu.
- Nie stosujemy pełnoszerokościowej wstęgi w UI — kolidowałaby z edge-to-edge i top app barem; wstęga zostaje na ikonie launchera.
- Sunmi: bez oznaczenia graficznego (zgodnie z brandingiem); nazwa „HAL Service (Sunmi)" w About.

### 5.7 Wspólne komponenty (do zbudowania raz)

| Komponent | Opis |
|---|---|
| `StatusLabel(status, text, icon?)` | `Surface(shape = small, color = container)` + `Row(Icon 16dp, Text labelMedium)`, padding 8×4dp. Nieinteraktywny (to nie chip). `semantics { contentDescription = text }` na całości. |
| `SectionHeader(text, trailing?)` | `titleSmall`, `primary`, `semantics { heading() }`. |
| `CodeBlock(label, code, onCopy)` | `Surface(color = surfaceContainerHighest, shape = medium)`; nagłówek: `labelMedium` + `IconButton(content_copy)`; treść `monoSmall`, `SelectionContainer`. JSON **zawsze pretty-print** (wcięcie 2 spacje, jak dziś `JSONObject.toString(2)`); długie linie **zawijane** (`softWrap = true`), bez przewijania poziomego — zagnieżdżony scroll poziomy w `LazyColumn` jest gorszy dla dotyku i TalkBack. Kolory z motywu (jasny w light, ciemny w dark). |
| `CopyableRow(label, value, onCopy)` | `ListItem(overlineContent = label, headlineContent = value mono, trailingContent = IconButton(content_copy))`. |
| `EmptyState(icon, title, body, action?)` | `Column` wyśrodkowana, ikona 48dp `onSurfaceVariant`, `titleMedium`, `bodyMedium` (max 320dp), opcjonalny `FilledTonalButton`. |
| `Banner(status, title, body, action?)` | `Card(colors = container wg statusu)` z ikoną, tekstem i `TextButton`. M3 nie ma już komponentu Banner — to karta tonalna, zgodna z wytycznymi Cards. |
| `ServiceStoppedState(onStart)` | `EmptyState(stop_circle, "Service is stopped", "Start the service to see …", Button("Start service"))` — jeden komponent dla Hardware, Connections, Access/Tokens. |
| `DevBadge()` | jw. |
| `PermissionList(permissions)` | patrz 6.10. |

---

## 6. Specyfikacja ekranów

Wspólne dla destynacji głównych: `NavigationSuiteScaffold { Scaffold(topBar = TopAppBar(title, actions = { IconButton(settings, cd = "Settings") }), snackbarHost = SnackbarHost) }`. `TopAppBar` **small** wszędzie: aplikacja jest gęstym narzędziem, a na terminalach landscape (800dp wysokości, bywa 480–600) large/medium zabierałby miejsce; M3 dopuszcza small jako domyślny dla ekranów zadaniowych. **[v2/A] Status w app barze:** od szerokości 840dp `actions` każdej destynacji głównej to `StatusLabel(Ok, "Running")` · `OutlinedButton("Stop")` · `IconButton(settings)`; Stopped → `StatusLabel(Neutral, "Stopped")` + `Button("Start service")`; Starting → `StatusLabel(Neutral, "Starting…")` + przycisk disabled. W układzie list-detail akcje są po prawej stronie okna, nad panelem szczegółów. Na compact bez zmian (na 411dp tytuł, DEV, etykieta i przycisk się nie mieszczą) — status jest w karcie na Overview.

Etykiety nawigacji: `Overview`, `Hardware`, `Connections`, `Access` (PL: Przegląd, Sprzęt, Połączenia, Dostęp). `Badge` (kropka, bez liczby) na `Overview`, gdy „Needs attention" niepuste — M3 Badges: mała plakietka = „coś nowego/wymaga uwagi".

### 6.1 Overview

**Cel:** stan serwisu, adres, sprawy do załatwienia, szybkie wejście do demo. **Stan po rundzie 9:** zatrzymany serwis to wyśrodkowany hero (wariant A), „Needs attention” zawiera wyłącznie realne problemy, a karta „Connect” ma wiersz „Try it in the demo”. Opis odpowiada kodowi (`ui/overview/OverviewScreen.kt`, `OverviewMapper.kt`); etykiety polskie w nawiasach.

**Drzewo (compact, serwis działa):**
```
Scaffold
├ TopAppBar(title = "HAL Service" + DevBadge, actions = [IconButton(settings)])
└ LazyColumn(contentPadding 16dp, spacedBy 12dp)        — kolumna max 720dp, wyśrodkowana
   ├ StatusCard            — Card (successContainer)
   │   ├ Row: Icon 40dp (check_circle) + Column
   │   │        Text "Running" (headlineSmall)             (PL: Działa)
   │   │        Text "Listening on 127.0.0.1:8400" (bodyMedium; adres w mono)
   │   └ Row(end): OutlinedButton("Stop", icon stop)       → dialog Stop (6.12)
   ├ AttentionCard (tylko gdy lista niepusta) — OutlinedCard
   │   ├ SectionHeader "Needs attention"                   (PL: Wymaga uwagi)
   │   └ LinkRow × n: leading Icon(warning, tint = warning), headline, supporting, trailing chevron_right
   ├ ConnectCard — OutlinedCard
   │   ├ SectionHeader "Connect"                           (PL: Połącz)
   │   ├ CopyableRow("WebSocket", "ws://127.0.0.1:8400/ws")
   │   ├ HorizontalDivider
   │   ├ CopyableRow("HTTP API", "http://127.0.0.1:8400/api")
   │   ├ [LAN] dwie podgrupy z etykietą "This device" (localhost) i "On the network" (adresy LAN), każda z CopyableRow × 2
   │   ├ HorizontalDivider
   │   └ DemoRow — LinkRow(leading open_in_new, "Try it in the demo", supporting mono "hal.duma.dev")   (PL: Wypróbuj w demo)
   └ SummaryCard — OutlinedCard, 3 × LinkRow (klikalne, trailing chevron_right)
       ├ leading memory · "Hardware"    · "2 of 6 interfaces available · 7 plugins working" (+ "N problems" tylko gdy są)
       ├ leading key    · "Access"      · "4 tokens · 1 with full access"
       └ leading lan    · "Connections" · "6 of 7 transports on · Broadcast off"
```
Kolejność kart w kolumnie: Status → Needs attention → Connect → Summary. Connect i Summary istnieją tylko przy działającym serwisie.

**Wiersz „Try it in the demo” (runda 9, pkt 6, wariant A).** Web demo jest narzędziem do wypróbowania serwisu, nie funkcją dla programistów, więc leży obok adresów, z których korzysta, i jest widoczny w **każdym** buildzie (także stable). Tap otwiera `https://hal.duma.dev/` w przeglądarce; brak przeglądarki → `Snackbar("No browser available")`. Poza aplikacją to samo robi statyczny skrót launchera „Open demo” (`res/xml/shortcuts.xml`, `shortcutId = demo`, intencja `VIEW`), obecny w każdym buildzie obok skrótów Tokens, Device setup i Diagnostics.

**Kontener StatusCard:** tylko Running → `successContainer`. Pozostałe stany nie mają karty, tylko hero (niżej).

**Pozycje Needs attention** (kolejność = waga; **runda 9: tylko realne problemy**, brak sprzętu nie jest problemem). Wiersz jest linkiem, bez przycisków: `clickable(onClickLabel = "Open <target>")`; po wejściu docelowy wiersz jest przewinięty do widoku i podświetlony na 2 s. Akcja systemowa jest dopiero na ekranie docelowym. Tabela odpowiada `OverviewMapper.attention()`:

| Wiersz (headline / supporting) | Kiedy | Cel nawigacji |
|---|---|---|
| Notifications are off / You won't see access requests. | brak zgody na powiadomienia (Android 13+) | Settings → Device and permissions, wiersz Notifications |
| Can't show requests over other apps / Access requests will arrive as notifications instead. | brak zgody na overlay | Settings → Device and permissions, wiersz Show over other apps |
| Keyboard filter is off / MSR605X Card Reader/Writer and 1 more may type into other apps. | filtr wyłączony, a jakiś plugin zgłasza reguły | Settings → Device and permissions, wiersz Keyboard filter |
| N access requests were not shown / HAL Service could not show the dialog, so the app got a timeout. | były prośby bez wyświetlenia **i** nadal brak overlay | Access → Requests, filtr „Not shown” |
| N plugins have problems / A plugin app failed to connect or a contract was ignored. | odrzucony kontrakt lub aplikacja z pluginem, która nie połączyła się | Hardware → Plugins (sekcja „Needs attention”) |
| Light: its provider is switched off / Sunmi Status Light is ready but switched off. Apps calling light.* will fail until you turn it on. | provider istnieje i jest gotowy, ale wyłączony przełącznikiem (jeden przełącznik to naprawia) | Hardware → Interfaces → szczegóły interfejsu |
| Light has no provider / Acme Cashier has access to it, but nothing provides it. Apps calling light.* will fail. | brak providera, **ale** aktywny token obejmuje ten interfejs | Hardware → Interfaces → szczegóły interfejsu |
| Service is reachable from the network / Any device on this network can connect. | serwer nasłuchuje na wszystkich interfejsach | Settings → For developers → Server settings (tylko DEV; w buildach stable link jest ignorowany) |

Wiersze zależne od serwisu (prośby, pluginy, interfejsy, LAN) pojawiają się tylko przy działającym serwisie; przy zatrzymanym zostają pierwsze trzy. Brak providera bez wyłączonego przełącznika i bez tokenu, który go potrzebuje, **nie** trafia do listy — to stan, nie problem (model ważności w 6.3). Gdy urządzenie blokuje otwarcie ustawienia systemowego (kiosk/MDM), supporting brzmi „Restricted on this device”.

**Stany:**
- *Loading* (pierwsze 0–500 ms): `Starting`; reszta nierenderowana (bez szkieletów — dane są lokalne).
- *Running* — jw.
- *Stopped / Starting / Failed / Stopped unexpectedly* — **wariant A rundy 9: jedna wyśrodkowana kolumna `ServiceHero`** zamiast StatusCard, max 480dp także na tablecie:
```
Column(wyśrodkowana, max 480dp)
├ Box 96dp (kółko surfaceContainerHigh) + Icon 64dp: stop (Stopped) | play_arrow (Starting) | error w kolorze error (Failed, Stopped unexpectedly)
├ Text(headlineSmall): "Service is stopped" | "Service stopped unexpectedly" | "Couldn't start" | "Starting…"
│                      (PL: Serwis jest zatrzymany | Serwis zatrzymał się nieoczekiwanie | Nie udało się uruchomić | Uruchamianie…)
├ Text(bodyMedium, onSurfaceVariant): "Apps can't reach hardware until you start the service." | "The service didn't respond. Try again." | "Waiting for the service to respond."
├ [Stopped unexpectedly] Text(mono, error, max 3 linie) — zapisany komunikat błędu z logu zatrzymań
├ Starting → LinearProgressIndicator
│  w pozostałych: Button(filled, min 56dp wysokości, min 220dp szerokości) "Start service" (play_arrow) | "Try again" (Failed)   (PL: Uruchom serwis | Spróbuj ponownie)
├ [Failed, Stopped unexpectedly] TextButton("Diagnostics report ›") → ekran raportu diagnostycznego
├ Text(bodySmall): przyczyna i czas z logu zatrzymań — "Stopped by you today at 16:12" | "Stopped by you on …" | "Stopped today at …" | "Stopped on …"
└ Text(bodySmall): "It starts by itself after the device restarts."
```
  Pod hero jest tylko `AttentionCard` (też max 480dp), bo uprawnienia i filtr klawiatury nie zależą od serwisu; bez wpisów hero jest wyśrodkowany w oknie. Connect i Summary są **ukryte**. Po „Start service” hero przechodzi w *Starting* (progress, bez przycisku); jeśli po 5 s serwis nie odpowiada → *Failed*. Od 840dp status i przycisk są dodatkowo w app barze (Stopped → `StatusLabel(Neutral, "Stopped")` + `Button("Start service")`; Stopped unexpectedly → `StatusLabel(Error, "Stopped unexpectedly")`).
- *Wszystko OK* — na compact/medium brak AttentionCard (pusta karta to szum); w układzie 3-kolumnowym kolumna 2 pokazuje `EmptyState(check_circle, "Nothing needs attention")`, bo pusta kolumna wyglądałaby jak błąd.

**Interakcje:** Stop → `AlertDialog` (6.12). Copy → schowek + `Snackbar("Copied")` (na Androidzie 13+ system sam pokazuje potwierdzenie — wtedy snackbar pominięty). Tap w wiersz Summary → nawigacja do destynacji (zmiana zakładki nawigacji, nie push); wiersz Hardware otwiera Hardware → Plugins.

**Compact vs expanded:** 840–1199dp = `Row` dwóch kolumn (każda `weight(1f)`, max łączna 1040dp, odstęp 24dp): lewa StatusCard + AttentionCard, prawa Connect + Summary. Stany inne niż Running: ten sam hero w kolumnie 480dp.

**[v2/A] ≥ 1200dp — 3 kolumny** (`Row`, padding 24dp, odstęp 16dp, max 1320dp, wyśrodkowane). StatusCard znika z treści — status i Stop są w app barze.
```
├ Kolumna 1: OutlinedCard "Connect" (Text "Listening on 127.0.0.1:8400" · CopyableRow WebSocket · CopyableRow HTTP API · DemoRow)
│            OutlinedCard Summary: Hardware (bez licznika interfejsów) · Access · Connections
├ Kolumna 2: OutlinedCard "Needs attention" (wiersze-linki) | EmptyState gdy pusto
└ Kolumna 3: OutlinedCard "Interfaces" (nagłówek: TextButton("See all") → Hardware/Interfaces)
             ListItem × n: leading ikona urządzenia w kółku 40dp; headline nazwa;
             supporting "Sunmi Printer · 3 of 5 ready" albo neutralna wskazówka
             ("Connect Sunmi Status Light" | "Sunmi Status Light is switched off" | "Nothing provides it on this device");
             trailing chevron_right | StatusLabel(Warning, "Provider off") tylko gdy provider jest wyłączony przełącznikiem;
             kolejność: problemy, dostępne, niedostępne; powyżej 8 pozycji wiersz "+N more"
```
Wireframe i pełne drzewo koncepcji: [`koncepcje-v2.md`](koncepcje-v2.md); zmiany rundy 9 (hero, karta uwagi): [`runda-9.md`](runda-9.md), pkt 1 i 2.

**Dostępność:** StatusCard i hero `semantics(mergeDescendants)`, `liveRegion = Polite` dla zmiany stanu; ikony dekoracyjne `contentDescription = null`; `IconButton` copy: „Copy WebSocket address”; nagłówki `heading()`.

```
Running (compact)                        Stopped (compact, wariant A)
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ HAL Service [DEV]         ⚙  │   │ HAL Service [DEV]         ⚙  │
├──────────────────────────────┤   ├──────────────────────────────┤
│┌────────────────────────────┐│   │                              │
││ ✔  Running                 ││   │             (■)              │
││    Listening on            ││   │     Service is stopped       │
││    127.0.0.1:8400          ││   │  Apps can't reach hardware   │
││                 [ ■ Stop ] ││   │  until you start the service.│
│└────────────────────────────┘│   │                              │
│┌ Needs attention ───────────┐│   │     [ ▶ Start service ]      │
││ ⚠ Keyboard filter is off   ││   │ Stopped by you today at 16:12│
││   MSR605X… and 1 more    › ││   │  It starts by itself after   │
│└────────────────────────────┘│   │  the device restarts.        │
│┌ Connect ───────────────────┐│   │                              │
││ WEBSOCKET                  ││   ├──────────────────────────────┤
││ ws://127.0.0.1:8400/ws   ⧉ ││   │ ▣Overview ▢Hardw ▢Conn ▢Acc  │
││ HTTP API                   ││   └──────────────────────────────┘
││ http://127.0.0.1:8400/api⧉ ││
││ ↗ Try it in the demo       ││
││   hal.duma.dev             ││
│└────────────────────────────┘│
│┌────────────────────────────┐│
││ ▢ Hardware               › ││
││ ▢ Access                 › ││
││ ▢ Connections            › ││
│└────────────────────────────┘│
├──────────────────────────────┤
│ ▣Overview ▢Hardw ▢Conn ▢Acc  │
└──────────────────────────────┘
```

### 6.2 Connections (Transporty + Broadcasty)

**Cel:** którędy klienci się łączą; włączanie Intent/Broadcast; wybór eventów. **Stan po rundzie 9:** ekran zawiera wyłącznie transporty. Server settings są osobnym ekranem w Settings → For developers (6.2.2), web demo jest na Overview (6.1), a arkusz „HTTP endpoints” został usunięty (pkt 4 rundy 9); zamiast niego wiersz „HTTP REST” ma akcję kopiowania adresu, a „API documentation” jest w Settings → For developers (6.9).

**Drzewo:**
```
Scaffold(TopAppBar "Connections")
└ LazyColumn
   ├ SectionHeader "Commands"            — supporting: "How apps call hardware"
   ├ ListItem(leading link,       "AIDL (Binder)",  supporting "Android apps · Always on", trailing StatusLabel(Ok,"Running"))
   ├ ListItem(leading swap_horiz, "WebSocket",      supporting "ws://127.0.0.1:8400/ws · Always on", trailing StatusLabel)
   ├ ListItem(leading http,       "HTTP REST",      supporting "http://127.0.0.1:8400/api", trailing Row(StatusLabel(Ok,"Running"), IconButton(content_copy, cd "Copy HTTP REST address")))
   ├ ListItem(leading send,       "Android Intent", supporting "Running", trailing Switch(checked))
   ├ SectionHeader "Events"              — supporting: "How apps receive hardware events"
   ├ ListItem("AIDL (Binder)", "Always on", StatusLabel(Ok))
   ├ ListItem("WebSocket", "Running", Switch(on))
   └ ListItem(leading cell_tower, "Android Broadcast", supporting "Off · 3 events selected", trailing Row(VerticalDivider, Switch(off)))  → tap w wiersz otwiera "Broadcast events"
```
Uzasadnienie: M3 Lists — `ListItem` dwuliniowy z kontrolką trailing; Switch dla ustawień działających natychmiast (M3 Switch). Wiersz Broadcast = wzorzec „split list item” (tap w treść → pod-ekran, Switch osobnym celem dotyku z separatorem) znany z ustawień Androida. Transporty bez przełącznika mówią „Always on” — wyjaśnia brak kontrolki.

**Wiersz HTTP REST (runda 9, pkt 4).** Programista potrzebuje z niego adresu, nie listy endpointów, więc zamiast chevrona (dawny arkusz) wiersz ma w `trailingContent` etykietę stanu i `IconButton` kopiujący `http://…/api` do schowka (`Snackbar("Copied")`, na Androidzie 13+ system pokazuje własne potwierdzenie). Przycisk jest ukryty, gdy transport nie ma adresu. Lista endpointów (`POST /api/token`, `POST /api/execute`, `GET /api/health`, `GET /api/status`, `GET /api/describe`) nie ma już odpowiednika w UI; protokół opisuje [`protocol-http.md`](../spec/protocol-http.md), do którego prowadzi „API documentation”.

Wiersz z przełącznikiem: `Modifier.toggleable(role = Role.Switch)` na całym wierszu (poza split-item), Switch z `onCheckedChange = null` — jeden cel dotyku ≥ 56dp.

**Stany:** serwis zatrzymany → `ServiceStoppedState` („Start the service to manage connections.”); pusto → `EmptyState(lan, "No transports", "This build doesn't include any transports.")`; błąd przełączenia → Switch wraca + `Snackbar("Couldn't change Android Intent. Try again.")`.

**Expanded (od 840dp, serwis działa):** dwie karty obok siebie (`OutlinedCard` „Commands” | „Events”, max 1040dp, wyśrodkowane).

```
┌──────────────────────────────┐
│ Connections [DEV]         ⚙  │
├──────────────────────────────┤
│ Commands                     │
│ How apps call hardware       │
│ ⛓ AIDL (Binder)   [✔Running] │
│   Android apps · Always on   │
│ ⇄ WebSocket       [✔Running] │
│   ws://127.0.0.1:8400/ws     │
│ ⌁ HTTP REST [✔Running]   ⧉   │
│   http://127.0.0.1:8400/api  │
│ ➤ Android Intent       (●━)  │
│   Running                    │
│ Events                       │
│ How apps receive hardware…   │
│ ⛓ AIDL (Binder)   [✔Running] │
│ ⇄ WebSocket            (●━)  │
│ ◉ Android Broadcast  │ (━○)  │
│   Off · 3 events selected    │
├──────────────────────────────┤
│ ▢Over ▢Hardw ▣Conn ▢Access   │
└──────────────────────────────┘
```

#### 6.2.1 Broadcast events (pod-ekran)

```
Scaffold(TopAppBar(navigationIcon = arrow_back, title = "Broadcast events"))
└ LazyColumn
   ├ MainSwitchRow — Surface(color = primaryContainer gdy on / surfaceContainerHighest gdy off, shape = extraLarge, margin 16dp)
   │     Row: Text "Send events as Android broadcasts" (titleMedium) + Switch
   ├ Text (bodySmall): "Any app on this device can receive the selected events without a token."
   ├ stickyHeader: "Sunmi Card Reader" (SectionHeader)
   ├ ListItem(headline "sunmi.card.swiped" mono, supporting "A card was swiped through the stripe reader.", trailing Switch)
   ├ ListItem("sunmi.card.nfcDetected", "An NFC tag entered the field (preview).", Switch, + StatusLabel(Warning,"Experimental") jeśli deskryptor oznacza)
   ├ header "MSR605X Card Reader/Writer" → msr605x.swiped
   ├ header "Sunmi Printer" → statusChanged, jobFinished
   ├ header "Dymo M10 Postal Scale" → dymo.m10.weightChanged
   └ header "Sunmi Scanner" → sunmi.scanner.scanned
```
Główny przełącznik = wzorzec „main switch" ustawień Androida; gdy off, wiersze eventów `enabled = false` (zachowują stan). Switch zamiast Checkbox: każda pozycja to niezależne ustawienie działające natychmiast (M3: checkbox służy do zaznaczania w formularzu/selekcji, switch do włącz/wyłącz). Zdanie o braku tokenu jest nowe i ważne — broadcast jest publiczny (brief §1).
Stany: pusto → `EmptyState(cell_tower, "No events to send", "None of the active plugins emit events.")`. Expanded: treść max 840dp, wyśrodkowana.

```
┌──────────────────────────────┐
│ ← Broadcast events           │
├──────────────────────────────┤
│ ╭──────────────────────────╮ │
│ │ Send events as Android   │ │
│ │ broadcasts         (●━)  │ │
│ ╰──────────────────────────╯ │
│ Any app on this device can   │
│ receive the selected events… │
│ Sunmi Card Reader            │
│ sunmi.card.swiped      (●━)  │
│ A card was swiped through…   │
│ sunmi.card.nfcDetected (━○)  │
│ An NFC tag entered the field │
│ MSR605X Card Reader/Writer   │
│ msr605x.swiped         (━○)  │
│ …                            │
└──────────────────────────────┘
```

#### 6.2.2 Server settings (tylko DEV, Settings → For developers)

**Osobny ekran**, nie dialog (runda 9, pkt 5: wariant z modalem odrzucony). Otwierany z Settings → For developers → „Server settings” oraz z wiersza „Service is reachable from the network” na Overview; w buildach stable nie istnieje. Formularz z zapisem — dlatego **Checkbox** (M3: checkbox w formularzach wymagających zatwierdzenia), nie Switch.
```
Scaffold(TopAppBar(arrow_back, "Server settings" + DevBadge))
└ Column(padding 16dp, max 560dp)
   ├ ListItem(leading Checkbox, headline "Use a custom port", supporting "Default is 8400")   — cały wiersz toggleable(Role.Checkbox)
   ├ OutlinedTextField(label "Port", enabled = customPort, keyboardType = Number, singleLine,
   │      isError, supportingText = "Enter a number from 1 to 65535")
   ├ ListItem(leading Checkbox, headline "Allow connections from the network",
   │      supporting "Listens on 0.0.0.0 and treats network clients like local ones.")
   ├ [gdy zaznaczone] Banner(Warning, "Anyone on this network can reach the service", "Use only on a trusted network.")
   ├ Button("Save and restart", enabled = dirty && valid)
   └ Text(bodySmall) "Saving restarts the server. Connected apps are disconnected briefly."
```
Zajęty port (inna aplikacja już na nim nasłuchuje) → błąd przy polu „Another app is already using this port. Choose a different one.”; podczas zapisu przycisk „Restarting…”. Po zapisie: `Snackbar("Saved. Restarting server…")`, powrót do Settings. Walidacja inline zamiast toastu (M3 Text fields: error w supporting text).

### 6.3 Hardware → Plugins (lista)

**Cel:** przegląd pluginów i ich zdrowia; wejście do szczegółów.

**Model ważności (runda 9, pkt 2).** Dotychczas każdy plugin, który nie działał, trafiał do „Issues”, więc na telefonie bez szuflady kasowej i ekranu klienta połowa listy świeciła jako problem. Teraz każdy fakt sprzętowy ma jeden z trzech poziomów (`ui/state/Severity.kt`); tylko pierwszy jest ostrzeżeniem:

| Poziom | Znaczenie | Plugin | Interfejs | Gdzie widać |
|---|---|---|---|---|
| **Problem** | powinno działać na tym urządzeniu i nie działa, a użytkownik może coś zrobić | odrzucony kontrakt („Contract ignored”); aplikacja z pluginem, która nie połączyła się | provider istnieje, jest gotowy, ale wyłączony przełącznikiem | kolor `warning`; sekcja „Needs attention” na liście, wiersz w „Needs attention” na Overview, plakietka widżetu i kafla |
| **Stan** (State) | neutralny opis tego, co jest teraz podłączone | „Not connected” (urządzenie niepodłączone) | brak gotowego providera (niepodłączony, brak) | neutralna etykieta lub tekst, bez koloru ostrzeżenia, tylko na liście |
| **Nie dotyczy** (Not applicable) | to urządzenie tego sprzętu nie ma i nie będzie miało | „Not supported” | — | wyciszony wiersz w zwiniętej sekcji |

Brak sprzętu nie jest więc problemem, a brak providera jest neutralny. Nie ma już chipa „Issues”/„Problemy”.

**Drzewo (panel listy):**
```
Scaffold(TopAppBar "Hardware" + actions settings)
├ PrimaryTabRow: Tab("Plugins 25") | Tab("Interfaces 6")      — [v2/A] liczniki w etykietach zakładek (PL: Pluginy | Interfejsy)
└ Column
   ├ LazyColumn — sekcje w tej kolejności, puste pomijane
   │  ├ SectionHeader "Needs attention · N"       (kolor warning)   (PL: Wymaga uwagi) — tylko prawdziwe problemy:
   │  │     pluginy z odrzuconym kontraktem + aplikacje z pluginami (BundleAppRow), które nie połączyły się
   │  ├ SectionHeader "Working · N"               (PL: Działa)           — Active + Experimental z opt-inem
   │  ├ ListItem × n
   │  ├ SectionHeader "Can be connected · N"      (PL: Można podłączyć)  — Not connected (neutralne)
   │  ├ ListItem × n
   │  ├ CollapsibleHeader "Not for this device · N" (PL: Nie dla tego urządzenia) — Not supported; ZWINIĘTA domyślnie, stan przeżywa obrót ekranu
   │  ├ ListItem × n (wyciszone), gdy rozwinięta
   │  └ SectionHeader "Plugin apps · N"           (PL: Aplikacje z pluginami) — pozostałe zainstalowane aplikacje oferujące usługi pluginów, ze stanem połączenia
   └ FilterChip("Experimental N")                 — jedyny chip, przypięty pod listą, tylko gdy są pluginy eksperymentalne
```
Plugin eksperymentalny bez opt-inu (`Experimental · off`) nie ma sekcji na liście głównej; widać go po wybraniu chipa „Experimental”, który zastępuje sekcje jedną listą „Experimental · N” (opt-in i bez). Chip „All”, „Active” i „Issues” usunięto: sekcje robią to samo bez klikania.

`ListItem` pluginu (3 linie):
- `leadingContent`: `Icon(memory | extension)` w kółku 40dp `secondaryContainer` (wbudowany / zewnętrzny; wyciszony `surfaceContainerHigh` dla „Not supported”); cd: „Built-in plugin” / „External plugin”.
- `headlineContent`: „Sunmi Printer” (`bodyLarge`).
- `supportingContent`: linia 1 mono `sunmi.printer`; linia 2 „v3 · Built-in · 4 methods, 2 events” (plurals; zero pomijane). Dla „Not connected” id i neutralna etykieta stoją w jednej linii, bez liczników metod (o nieobecnym urządzeniu nie ma czego mówić).
- Etykiety statusu **tylko wyjątki**: `StatusLabel(Warning, "Contract ignored")` (Problem), neutralne „Not connected”, `StatusLabel(Info, science, "Experimental")` (plugin eksperymentalny z opt-inem, w „Working”) i neutralne „Experimental · off” (tylko pod chipem Experimental). Active = brak etykiety. „Not supported” nie ma etykiety — niesie ją wyciszenie i nagłówek sekcji. Gdy plugin ma reguły, a filtr klawiatury jest wyłączony: `StatusLabel(Warning, keyboard, "Filter off")`. Etykiety są **pod** supporting text (trzecia linia), nie w `trailingContent`.
- „Capabilities” z listy usunięte (są w szczegółach); puste wartości nigdy nie renderowane.

`BundleAppRow` (aplikacje z pluginami): nazwa aplikacji, `Version x`, stan („Connected · 2 plugins”, „Couldn't connect”, „Disconnected”, „Detected”, „No plugin”, „Not compatible”) i akcja „Open app info”; przyczyny błędów tłumaczone są na zdania (np. „Android refused to bind the app's plugin service…”). Aplikacja z problemem jest w sekcji „Needs attention”, reszta w „Plugin apps”.

Uzasadnienie: `PrimaryTabRow` — M3 Tabs: primary tabs pod top app barem dla głównych grup treści destynacji. Grupowanie nagłówkami zamiast ukrywania: stan widoczny bez akcji, a to, co nie dotyczy urządzenia, nie zajmuje ekranu. Z listy znikają tylko **czyste definery**: pluginy bez własnych metod i eventów, których wszystkie zadeklarowane kontrakty są honorowane (`heldInterfaces`) — dziś to `interface.*`; ich treść jest w Interfaces. Plugin, który definiuje interfejs *i* ma własne API, zostaje na liście. Plugin, którego kontrakt został odrzucony („defined · ignored”), zostaje na liście zawsze, z `StatusLabel(Warning, "Contract ignored")`, w sekcji „Needs attention”.

**Stany:** zatrzymany → `ServiceStoppedState` („Start the service to see plugins and interfaces.”); pusto → `EmptyState(memory, "No plugins", "This build has no hardware plugins. Install a plugin bundle to add hardware.")`; chip bez wyników → „No plugins match this filter” + `TextButton("Show all")`.

**Compact vs expanded:** Compact/medium: lista pełnoekranowa, tap → szczegóły (push; Back wraca do listy). Od 840dp lista 360dp (zakładki i chip w panelu listy), szczegóły po prawej; wybrany wiersz `ListItemDefaults.colors(containerColor = secondaryContainer)` + kształt `large`; przy braku wyboru w panelu szczegółów `EmptyState(memory, "Select a plugin")`.

**Dostępność:** wiersz `clickable(onClickLabel = "Open plugin details")`, scalona semantyka: „Sunmi NFC, sunmi.nfc, v1 · Built-in, Not supported”. Nagłówek zwijanej sekcji: `Role.Button`, onClickLabel „Expand”/„Collapse”. Nagłówki `heading()`.

```
compact                              expanded
┌──────────────────────────────┐  ┌────┬──────────────────────┬─────────────────────────────────┐
│ Hardware [DEV]            ⚙  │  │[H] │ Hardware [DEV]     ⚙ │ Sunmi Printer                   │
│  Plugins 25  Interfaces 6    │  │    │ Plugins  Interfaces  │ sunmi.printer · v3 · Built-in   │
│  ━━━━━━━━━━                  │  │ ▢  │ ━━━━━━               │ Overview Methods Events Interf. │
│ Needs attention · 1          │  │    │ Needs attention · 1  │ ━━━━━━━━                        │
│ (▣) Legacy Bridge [⚠Contract │  │ ▣  │ (▣) Legacy Bridge …  │ ┌─────────────────────────────┐ │
│     ignored]                 │  │Hard│ Working · 7          │ │ Settings                    │ │
│ Working · 7                  │  │    │ (▣) Bluetooth ESC/…  │ │ Cut the paper after…  (●━)  │ │
│ (▣) Bluetooth ESC/POS Printer│  │ ▢  │ (▣) Dymo M10 Postal… │ │ Beep when a print job… (━○) │ │
│     bt.printer               │  │    │ (▣) MSR605X…     ⌨⚠ │ └─────────────────────────────┘ │
│     v1 · External · 1 method │  │ ▢  │▐(▢) Sunmi Printer   ▌│ About                           │
│ (▣) MSR605X Card Reader… ⌨⚠ │  │    │ …                    │ Source  Built-in                │
│ …                            │  │    │ Can be connected · 3 │                                 │
│ Can be connected · 3         │  │    │ (▢) Legacy… [Not co] │                                 │
│ (▢) Legacy Serial            │  │    │ Not for this device ⌄│                                 │
│     legacy.printer [Not conn]│  │    │                      │                                 │
│ Not for this device · 7    ⌄ │  │    │ [Experimental 2]     │                                 │
│ [Experimental 2]             │  └────┴──────────────────────┴─────────────────────────────────┘
├──────────────────────────────┤
│ ▢Over ▣Hardw ▢Conn ▢Access   │
└──────────────────────────────┘
```

### 6.4 Plugin detail

**Cel:** stan i konfiguracja pluginu; dokumentacja jego API.

**Drzewo:**
```
Scaffold
├ TopAppBar(navigationIcon = arrow_back [tylko single-pane], title = "Sunmi Printer",
│           scrollBehavior = pinned)
├ Header (nie przewija się z zakładkami): Text mono "sunmi.printer" + "v3 · Built-in" (bodyMedium, onSurfaceVariant)
├ SecondaryTabRow: "Overview" | "Methods 4" | "Events 2" | "Interfaces 1"     (zakładka ukryta, gdy 0)
└ HorizontalPager / treść zakładki
```
Uzasadnienie: M3 Tabs — secondary tabs do podziału treści *wewnątrz* obszaru (tu: wewnątrz panelu szczegółów, pod primary tabs destynacji). `ScrollableTabRow` niepotrzebny: 4 krótkie etykiety mieszczą się na 360dp.

**Zakładka Overview** (`LazyColumn`):
1. **Status** — `Banner` wg stanu (kolejność sekcji Overview po weryfikacji na SS2222: Status → Settings → Keyboard filter → Experimental opt-in → About; numeracja poniżej zachowana z poprzedniej wersji):
   - Active: brak banera (pojedynczy `StatusLabel(Ok, "Active")` w nagłówku).
   - Not connected: `Banner(Neutral, "Hardware not connected", "This plugin starts working when its device is attached.")`.
   - Not supported: `Banner(Neutral, "Not supported on this device", "This device doesn't have the hardware this plugin needs. Its methods can't be called.")` — od rundy 9 neutralny (poziom „Nie dotyczy”), nie błąd.
   - Contract ignored: `Banner(Warning, "Contract ignored", "This plugin defines an interface that HAL is not using. See the Interfaces tab.")` — jedyny stan pluginu na poziomie Problem.
   - Experimental (cały plugin): `Banner(Warning, "Experimental plugin", "Its methods may change or fail. They are off until you turn them on.")`.
2. **Keyboard filter** (gdy `keyboardFilterRulesOf(pluginId)` niepuste) — `OutlinedCard`. Filtr to jedna usługa dostępności dla całego HAL: status jest globalny, karta w pluginie pokazuje tylko, *które urządzenia tego pluginu* filtr obejmuje (reguły = gotowe stringi z rejestru, wyświetlane bez parsowania). **Stan On** (np. SS2222): karta zwinięta do jednego `ListItem(leading keyboard, headline "Keyboard filter", supporting mono "USB 324F:0113", trailing StatusLabel(Ok, "On"))` + `TextButton("Accessibility settings")`; bez `FilledTonalButton` i bez akapitu pomocy — nic nie wymaga działania. **Stan Off** — pełna karta:
   `ListItem(leading keyboard, headline "Keyboard filter", supporting "Stops this device from typing into other apps.", trailing StatusLabel(Ok "On" | Warning "Off"))`; `Text` mono „USB 0801:0003 · USB 1A86:7523" (overline „Matches"); gdy Off: `FilledTonalButton("Open accessibility settings", icon open_in_new)`; `bodySmall`: „Shows the Android setting only. Test with the device to confirm." Odświeżanie po powrocie do aplikacji. Tap otwiera `ACTION_ACCESSIBILITY_SETTINGS`; gdy urządzenie to blokuje (kiosk/MDM), aplikacja pokazuje `Snackbar("Couldn't open Android settings")`, oznacza wiersz jako Restricted i przechodzi do Settings → Device and permissions → Keyboard filter, gdzie jest instrukcja „How to turn it on”. Szczegóły działania filtra: [`keyboard-filter.md`](../spec/keyboard-filter.md).
3. **Experimental opt-in** (gdy `desc.experimental` lub plugin ma jakąkolwiek metodę **lub event** experimental — dziś warunek pomija eventy; do poprawienia przy migracji) — `ListItem(leading science, headline "Experimental methods", supporting "2 methods and 1 event that may change or fail.", trailing Switch)`; Switch = `experimentalConfig.isPluginEnabled/enablePlugin/disablePlugin` (opt-in jest per plugin, nie per metoda). Baner „Experimental plugin" **tylko gdy `desc.experimental == true`** (cały plugin); dla pluginu częściowo experimental jest tylko ten wiersz (naprawia niespójność z listą). Gdy `experimentalConfig == null` — wiersz ukryty. Tekst banera zależy od przełącznika: off → „Its methods may change or fail. They are off until you turn them on."; on → „Its methods may change or fail. You turned them on for this device." Nagłówek pluginu w całości experimental ma `StatusLabel(Warning, science, "Experimental")` zamiast „Active".
4. **Settings** — `SectionHeader "Settings"`, `ListItem(headline = tytuł, supporting = opis, trailing = Switch)` × n (treść z deskryptora). Switch zamiast Checkbox: zapis natychmiastowy. Opisy bywają długie (SS2222: 159 i 208 znaków, dwa zdania) — `supportingContent` **bez `maxLines`**, szerokość tekstu max 720dp, Switch wyrównany do góry wiersza (`ListItem` trzyliniowy), cały wiersz `toggleable`. Experimental i Settings współistnieją bez zależności: ustawienia działają niezależnie od opt-inu.
5. **About** — `SectionHeader "About"`; `ListItem(overline "Source", headline "External app", supporting mono "dev.duma.android.hal.bundle.msr605x")`; dla pluginu z zewnętrznej aplikacji dodatkowo `ListItem(overline "App connection")` ze stanem połączenia (np. „Connected · 1 plugin”, „Couldn't connect”), wyjaśnieniem przyczyny i „Last connected …”; `ListItem(overline "Capabilities", headline = FlowRow { SuggestionChip × n })` — pominięte, gdy puste **lub gdy jedyną wartością jest `pluginId`** (typowe dla realnych pluginów Sunmi). Chipy nieklikalne zastąpić `StatusLabel(Info)`, jeśli nie niosą akcji (M3: chip = element interaktywny) → **decyzja: `StatusLabel(Info)`**, nie chipy.

**Zakładka Methods:**
Skala realna to 11–25+ metod w 2–6 grupach, więc nad listą: (1) gdy grup ≥ 2 — `Row(horizontalScroll)` z `FilterChip` per grupa („All 11", „Scanning 5", „Configuration 6"; single-select); (2) gdy metod ≥ 10 — `OutlinedTextField(leadingIcon = search, placeholder = "Filter methods")` filtrujący po nazwie i opisie (to nie `SearchBar` — filtr lokalny listy; przeniesione z (B) do (A)); (3) `TextButton("Expand all")` tylko gdy metod < 10. Nagłówki grup jako `stickyHeader`. Nagłówek `MethodCard` pokazuje nazwę **względem `pluginId`** (`trigger`, `query.getStatus`), bo pełne nazwy (`sunmi.printerx.printer.query.getStatus`) łamią się w mono na 2–3 linie; pełna nazwa jest w rozwinięciu jako `CopyableRow("Method", …)`. Gdy wszystkie metody mają to samo uprawnienie (SS2222: `sunmi.scanner.ss2222`) — raz nad listą, jak w 6.6. `SecondaryTabRow` na compact przy 4 zakładkach → `SecondaryScrollableTabRow(edgePadding = 16.dp)`, żeby licznik „Interfaces 1" nie był ucinany.
```
LazyColumn
├ Row: FilterChip("Experimental 2", selected = showExperimental) [gdy są]   ·   TextButton("Expand all")
├ SectionHeader "Printing"            (grupa z deskryptora)
├ MethodCard × n
├ SectionHeader "Status"
└ MethodCard × n
```
`MethodCard` — `OutlinedCard(onClick = toggle)`:
- zwinięta: `Text` mono bold „sunmi.printer.print" + `Icon(expand_more)`; pod spodem opis (`bodyMedium`, max 2 linie); `FlowRow` etykiet: `StatusLabel(Info, admin_panel_settings, "Super")`, `StatusLabel(Warning, science, "Experimental")`.
- rozwinięta (`AnimatedVisibility`): `CopyableRow("Permission", "sunmi.printer.print")`; `CodeBlock("Parameters", json)`; `CodeBlock("Result", json)`; puste `{}` → tekst „No parameters" / „No result" zamiast bloku.
- semantyka: `stateDescription = "Expanded"/"Collapsed"`, `onClickLabel = "Show details"`.
Uzasadnienie: M3 Cards mogą zawierać treść rozwijaną; M3 Lists dopuszcza rozwijanie pozycji. Progresywne ujawnianie skraca ekran z ~7700px do ~1 ekranu przy zachowaniu pełnej dokumentacji. „Super" w kolorze `secondaryContainer` (informacja o wymaganiu), nie w kolorze ostrzeżenia — odróżnia się od Experimental.

**Zakładka Events:** identycznie, `CodeBlock("Example payload", json)`.

**Zakładka Interfaces** (widoczna, gdy `desc.interfaces` lub `desc.definesInterfaces` niepuste; licznik = suma). Metody kontraktu **nie są tu powielane** (dziś są — z pełnym JSON); jedynym miejscem dokumentacji kontraktu jest Interface detail → Methods. Dwie sekcje:
- `SectionHeader "Provides"` — dla każdego bindingu `OutlinedCard(onClick → Interface detail)`: `ListItem(leading schema, headline "Printer", supporting mono "printer" + "v1 · priority 100", trailing chevron_right)`; pod spodem „Advertised features" jako `StatusLabel(Info)` × n (`escpos`, `tspl`, `image`, `cut`); „Supports 4 of 5 methods"; gdy coś pominięte: „Not supported: printer.printZpl (needs zpl)" (dziś metody bez wymaganej cechy są po cichu ukrywane). Wersja = wersja kontraktu. Priorytet providera pokazujemy tutaj (dane deskryptora), nie w wierszu kolejności. Stan `contract == null`: karta nieklikalna + `StatusLabel(Error, "Interface not registered")`, supporting „No plugin defines printer, so this binding is unused."
- `SectionHeader "Defines"` — dla każdego kontraktu z `definesInterfaces`:
  - honorowany (`interfaceId in heldInterfaces(pluginId)`): `ListItem(leading schema, headline "Printer", supporting mono "printer" + "v1 · 5 methods · escpos, tspl, zpl, image, cut", trailing chevron_right)` → Interface detail.
  - odrzucony („defined · ignored"): karta nieklikalna, `StatusLabel(Warning, "Contract ignored")` i jedno z trzech wyjaśnień wg `definerForInterface(id)`: `null` → „No plugin holds this interface, so the contract isn't used."; `== pluginId` → „The built-in plugin this one replaced still defines printer."; inny → „printer is already defined by {holder name}." + `TextButton("Open {holder}")`. Kontraktu odrzuconego nie pokazujemy (nikt go nie przestrzega — jak dziś).
- Czysty definer (np. `interface.printer`) nie ma zakładek Methods/Events (0 własnych metod) — otwarty z deep linku pokazuje Overview + Interfaces; nie renderujemy „API (0 methods, 0 events) / No methods or events".

**Stany błędów:** „Plugin not found" / „descriptor not available" → jeden `EmptyState(error, "Plugin not available", "It may have been uninstalled or the service restarted.", Button("Back to plugins"))`; tytuł app baru „Plugin". Rozróżniamy przyczyny, które dziś dają ten sam tekst: `pluginRegistry == null` → `ServiceStoppedState`; brak/nieznane id → powyższy `EmptyState` (surowe id nie trafia do tytułu). `info?.source == null` → „Source: Unknown". Ustawienia: tylko typ boolean (`PluginSetting`: `key`, `title`, `description` opcjonalny, `default`); gdy `getPlugin(id) == null` (plugin niepodłączony) zamiast listy przełączników tekst „Settings are available when the plugin is connected." Bloki `Parameters`/`Result`/`Example payload`: pusty string → blok pominięty (jak dziś); `{}` → „No parameters" / „Returns nothing".

**Compact vs expanded:** w expanded panel szczegółów bez strzałki wstecz; `CodeBlock` max 720dp; na Methods w panelu ≥ 700dp — nadal jedna kolumna (kod wymaga szerokości).

**Dostępność:** zakładki `Role.Tab`; Switch-wiersze toggleable; `CodeBlock`: cd bloku = etykieta + „code", copy: „Copy parameters".

```
Overview (MSR605X)                  Methods (Sunmi Printer)
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ ← MSR605X Card Reader/Writer │   │ ← Sunmi Printer              │
│ msr605x · v4 · External      │   │ sunmi.printer · v3 · Built-in│
│ Overview Methods 3 Events 1  │   │ Overview Methods 4 Events 2 …│
│ ━━━━━━━━                     │   │          ━━━━━━━━━           │
│ ┌──────────────────────────┐ │   │                  Expand all  │
│ │ ⌨ Keyboard filter [⚠Off] │ │   │ Printing                     │
│ │ Stops this device from   │ │   │ ┌──────────────────────────┐ │
│ │ typing into other apps.  │ │   │ │ sunmi.printer.print    ⌄ │ │
│ │ MATCHES                  │ │   │ │ Prints plain text lines… │ │
│ │ USB 0801:0003·USB 1A86:… │ │   │ └──────────────────────────┘ │
│ │ [↗ Open accessibility    │ │   │ ┌──────────────────────────┐ │
│ │    settings]             │ │   │ │ sunmi.printer.printEsc ⌃ │ │
│ │ Shows the Android setting│ │   │ │ Sends raw ESC/POS comm…  │ │
│ └──────────────────────────┘ │   │ │ [🛡 Super]               │ │
│ About                        │   │ │ PERMISSION               │ │
│ SOURCE                       │   │ │ sunmi.printer.raw      ⧉ │ │
│ External app                 │   │ │ ┌ Parameters ────────⧉┐  │ │
│ dev.duma.android.hal.bundle… │   │ │ │{ "data": "G0AbYQ…" }│  │ │
│ CAPABILITIES                 │   │ │ └─────────────────────┘  │ │
│ [msr605x]                    │   │ │ ┌ Result ────────────⧉┐  │ │
│                              │   │ │ │{ "jobId": "j-1043", │  │ │
└──────────────────────────────┘   └──────────────────────────────┘
```

### 6.5 Hardware → Interfaces (lista)

**Drzewo:** jak 6.3 (ta sama rama, zakładka Interfaces), bez chipów; **runda 9, pkt 2C: dwie sekcje wg dostępności** zamiast jednej listy z czerwoną etykietą:
```
LazyColumn
├ SectionHeader "Available · 2"                      (PL: Dostępne)                          — ma co najmniej jednego gotowego providera
├ ListItem × n
├ SectionHeader "Unavailable on this device · 4"     (PL: Niedostępne na tym urządzeniu)     — brak gotowego providera
└ ListItem × n (wyciszone)
```
`ListItem`:
- `leadingContent`: **[v2/A]** ikona urządzenia wg mapy z 5.5 (`print`, `barcode_scanner`…; fallback `schema`) w kółku 40dp; w sekcji „Unavailable” kółko wyciszone (`surfaceContainerHigh`).
- `headlineContent`: „Printer” (nazwa czytelna z definera, np. z „[Interface] Printer” → „Printer”); fallback: id.
- `supportingContent`: linia 1 mono `printer`; linia 2 — dostępny: „Default: Sunmi Printer · 3 of 5 providers ready”; niedostępny: neutralna wskazówka zamiast błędu, wg powodu: „Connect Sunmi Status Light” (provider istnieje, ale urządzenie niepodłączone), „Sunmi Status Light is switched off” (provider wyłączony przełącznikiem), „Nothing provides it on this device” (brak providera).
- Etykieta: **tylko** `StatusLabel(Warning, "Provider off")` dla interfejsu, którego jedyny kłopot to wyłączony provider (poziom Problem). Dawna czerwona etykieta „No provider” zniknęła — brak providera to Stan, nie błąd.
Sortowanie: w sekcji „Unavailable” najpierw interfejsy z wyłączonym providerem (Problem), potem alfabetycznie; w „Available” alfabetycznie.
Stany: zatrzymany → `ServiceStoppedState`; pusto → `EmptyState(schema, "No interfaces", "No plugin defines an interface in this build.")`.
Expanded: list-detail jak pluginy.

```
┌──────────────────────────────┐
│ Hardware [DEV]            ⚙  │
│  Plugins 25  Interfaces 6    │
│              ━━━━━━━━━━━━    │
│ Available · 2                │
│ (⬡) Barcode Scanner          │
│     barcodeScanner           │
│     Default: Sunmi Scanner · │
│     1 of 1 providers ready   │
│ (⬡) Demo                     │
│     demo                     │
│     Default: [Demo] Alpha ·  │
│     2 of 2 providers ready   │
│ Unavailable on this device · 2│
│ (⬡) Light                    │
│     light                    │
│     Sunmi Status Light is    │
│     switched off             │
│     [⚠ Provider off]         │
│ (⬡) Scale                    │
│     scale                    │
│     Connect Dymo M10 Postal  │
│     Scale                    │
└──────────────────────────────┘
```

### 6.6 Interface detail (z kolejnością providerów)

**Cel:** wybór domyślnego providera, włączanie/wyłączanie; kontrakt jako dokumentacja.

**Drzewo:**
```
Scaffold(TopAppBar(arrow_back, title = Row(Icon(print) 24dp, "Printer")))      — [v2/A] ikona urządzenia w tytule; w panelu szczegółów ikona w kółku 48dp obok nazwy
├ Header: mono "printer" + "v1 · escpos, tspl, zpl, image, cut" (features jako tekst) + "Defined by interface.printer" (TextButton → Plugin detail definera; `definerForInterface(id)`)
├ SecondaryTabRow: "Providers 5" | "Methods 5" | "Events 0→ukryta"
└ treść
```
**Zakładka Providers** (pierwsza, domyślna):
```
LazyColumn
├ Text(bodyMedium): "Apps that use Printer get the first one that is on and connected. Move one up to prefer it."      — [v2/A] język zadania, szablon z nazwą urządzenia
├ Text(bodySmall, onSurfaceVariant): "Calls to printer.* without @pluginId go to the default."
├ SectionHeader "Preferred order"
├ ProviderRow × (wszyscy poza unsupported), w kolejności użytkownika
├ SectionHeader "Not supported on this device"   [gdy są]
└ ProviderRow(nieinteraktywny) × n
```
`ProviderRow` = `ListItem`:
- `leadingContent`: dwa `IconButton` (48dp każdy): `arrow_upward` (cd „Move Sunmi Printer up"), `arrow_downward` („Move … down"); `enabled = false` na krańcach **sekcji Order** (pierwszy/ostatni spośród nie-unsupported). **Compact: w `Column`** (48dp szerokości, 96dp wysokości — wiersz i tak ma ~96dp), **expanded: w `Row`**. Układ poziomy na telefonie zabiera 96dp i łamie nazwy providerów na dwie linie.
- `overlineContent`: `StatusLabel(Info/primaryContainer, star, "Default")` dla wiersza z `ref.isDefault == true` — flaga z rejestru (`ProviderRef.isDefault`), UI jej nie wylicza.
- `headlineContent`: „Sunmi Printer" (nazwa pluginu, klikalna → Plugin detail przez `TextButton`-owy link w menu; patrz interakcje).
- `supportingContent`: mono `sunmi.printer`; linia 2 = źródło (`Built-in` / `External` / `Unknown`) + stan złożony z **dwóch niezależnych osi** (dziś sklejonych w jeden status z precedencją `unsupported > unavailable > disabled > DEFAULT > available`): oś sprzętu — „Ready" (`available`) / `StatusLabel(Neutral, usb_off, "Not connected")` (`!available`); oś użytkownika — Switch (`enabled`). Przykłady: „Built-in · Ready", „External · Ready" + Switch off (bez słowa „Off" w tekście — niesie je Switch; w `stateDescription` „Off"), „Built-in · Not connected". Provider jednocześnie wyłączony i odłączony pokazuje oba fakty (dziś tylko „unavailable"). `priority N` **nie jest w wierszu**: priorytet rozstrzyga kolejność tylko do pierwszej ręcznej zmiany (reguła routingu: kolejność użytkownika → priority → external przed built-in → wersja); jest widoczny w Plugin detail → Interfaces → Provides.
- `trailingContent`: `Switch` = **preferencja użytkownika** (on/off), z `thumbContent` ikoną `check` gdy on. Dla „Not connected": Switch pozostaje aktywny i pokazuje faktyczne ustawienie, a stan sprzętu niesie `StatusLabel(Neutral, usb_off, "Not connected")` w supporting — kontrolka = ustawienie, etykieta = stan; nic nie jest wyszarzane alfą.
- Unsupported (`!ref.supported`): brak strzałek i Switcha; etykieta `StatusLabel(Neutral, block, "Not supported")` (od rundy 9 neutralna — poziom „Nie dotyczy”). Uwaga implementacyjna: dziś unsupported uczestniczą w kolejności i mają aktywne kontrolki, a `setInterfaceOrder(interfaceId, ids)` przyjmuje **pełną** listę id — UI wysyła kolejność sekcji Order + id unsupported doklejone na końcu w dotychczasowej kolejności względnej; ich `enabled` nie jest zmieniane.

**Decyzja otwarta (właściciel): tabela czasowników.** Szablon ogólny działa dla każdego interfejsu, także nieznanego. Opcjonalnie dla znanych interfejsów można go nadpisać tekstem zadaniowym: `printer` → nagłówek „Used for printing" + „Apps print on the first one that is on and connected."; `barcodeScanner` → „Used for scanning"; `magneticCardReader` → „Used for reading cards"; `scale` → „Used for weighing"; `light` → „Used for the status light"; pozostałe → szablon. Koszt: tylko stringi (po 2 na interfejs, do tłumaczenia i utrzymania przy każdym nowym interfejsie). **Nierozstrzygnięte — makiety V2A pokazują szablon ogólny.**

Uzasadnienie: M3 nie definiuje komponentu reorder; przyciski ikonowe są wzorcem w pełni dostępnym (brak zależności od gestu — WCAG 2.5.1/2.5.7 Dragging Movements). Drag-and-drop z uchwytem `drag_handle` to opcjonalne ulepszenie (B). Zmiany zapisują się natychmiast, bez dialogu; wynik widać od razu (etykieta „Default” przechodzi na nowy pierwszy wiersz). Snackbar z akcją `Undo`, przewidziany w projekcie, nie został wdrożony: operacja jest odwracalna tą samą strzałką lub przełącznikiem.

`customActions` na wierszu: „Move up", „Move down", „Turn off/on", „Open plugin" — TalkBack nie musi trafiać w małe cele.

**Zakładka Methods / Events:** `MethodCard` jak w 6.4 (z etykietami Super/Experimental, jeśli deskryptor metody je ustawia — dziś ekran interfejsu ich nie pokazuje); dodatkowa etykieta `StatusLabel(Info, "Needs: escpos")` (neutralna, nie zielona) wyliczana jak w kodzie: pierwsza cecha kontraktu, której `methods` zawiera nazwę metody. Zakładka Events tylko gdy `contract.events` niepuste; brak metod → „No methods". „Permission" pokazane raz nad listą, gdy identyczne dla wszystkich: `CopyableRow("Permission for all methods", "printer")`.

**Stany:** „No providers” (brak implementorów) → `EmptyState(extension, "No providers", "No installed plugin implements printer. Calls to printer.* will fail.")`; `pluginRegistry == null` → `ServiceStoppedState`; nieznane id (`getInterfaceContract == null`) → `EmptyState(error, "Interface not available", …, Button("Back to interfaces"))`.

**Expanded:** panel szczegółów; `ProviderRow` z `Row` strzałek; treść max 720dp.

```
compact                                 expanded (panel szczegółów)
┌──────────────────────────────┐   ┌─────────────────────────────────────────────┐
│ ← Printer                    │   │ Printer                                     │
│ printer · v1 · escpos, tspl… │   │ printer · v1 · escpos, tspl, zpl, image, cut│
│ Providers 5    Methods 5     │   │ Providers 5   Methods 5                     │
│ ━━━━━━━━━━━                  │   │ ━━━━━━━━━━━                                 │
│ Calls to printer.* go to the │   │ Calls to printer.* go to the first provider │
│ first provider that is on    │   │ that is on and ready. Move a provider up…   │
│ and ready.                   │   │ Order                                       │
│ Order                        │   │ ↑ ↓  [★ Default]                            │
│ ↑ ↓ [★ Default]              │   │      Sunmi Printer                    (●━)  │
│     Sunmi Printer      (●━)  │   │      sunmi.printer · Built-in · Ready       │
│     sunmi.printer            │   │ ↑ ↓  Bluetooth ESC/POS Printer        (●━)  │
│     Built-in · Ready         │   │      bt.printer · External · Ready          │
│ ↑ ↓ Bluetooth ESC/POS… (●━)  │   │ ↑ ↓  USB ESC/POS Printer              (━○)  │
│     bt.printer               │   │      usb.printer · External · Off           │
│     External · Ready         │   │ ↑ ↓  Legacy Serial Printer            (●━)  │
│ ↑ ↓ USB ESC/POS Printer(━○)  │   │      legacy.printer · [⏻ Not connected]     │
│     usb.printer · Off        │   │ Not supported on this device                │
│ ↑ ↓ Legacy Serial Pri… (●━)  │   │      Sunmi Label Printer  [⛔ Not supported] │
│     [⏻ Not connected]        │   │      sunmi.label                            │
│ Not supported on this device │   └─────────────────────────────────────────────┘
│     Sunmi Label Printer      │
│     [⛔ Not supported]        │
└──────────────────────────────┘
```

### 6.7 Access → Tokens i Requests (lista + szczegóły)

**Cel:** kto ma dostęp i kto o niego prosił; unieważnienie. **Stan po rundzie 9 (pkt 3, wariant A):** Access ma **dwie zakładki — Tokens i Requests** — oraz wiersz-link „Access policies” (PL: Zasady przyznawania dostępu) na górze listy. Super uprawnienia i device key przeniesiono do Settings → Security (6.8); dawna zakładka „Sign-in” nie istnieje. Zakładka Requests to historia próśb o dostęp (improvement #11 z [`usprawnienia.md`](usprawnienia.md)).

**Drzewo (lista):**
```
Scaffold(TopAppBar "Access")
├ PrimaryTabRow: "Tokens 4" | "Requests"      — [v2/A] licznik w etykiecie Tokens (PL: Tokeny | Prośby)
├ [Tokens, ładowanie] LinearProgressIndicator pod zakładkami
└ Column
   ├ PoliciesLink — ListItem(leading shield, headline "Access policies", trailing chevron_right) + HorizontalDivider
   │      cały wiersz klikalny, onClickLabel "Open Settings, Security" → Settings → Security
   └ treść zakładki (LazyColumn):
      Tokens:   SwipeToDismissBox(tylko end→start) { ListItem } × n
      Requests: chipy filtra → grupy po dniach → ListItem × n → notka o retencji
```
Wiersz „Access policies” jest wspólny dla obu zakładek i zawsze widoczny (także przy pustej liście i zatrzymanym serwisie); zastępuje dawną zakładkę „Sign-in”, bo zasady przyznawania dostępu są ustawieniami, a nie elementem codziennej pracy z tokenami.

**Tokens.** `ListItem` tokenu (3 linie):
- `leadingContent`: `Icon(android | language | dns)` w kółku 40dp (typ klienta; cd „Android app” / „Web app” / „Service”).
- `headlineContent`: „Acme Cashier”.
- `supportingContent`: linia 1 mono `com.acme.cashier` lub `https://pos.example-shop.com`; linia 2 „3 permissions · Expires in 21 h” | „Never expires” (bez powtarzania „Full access” — niesie to etykieta) | „Service methods only · Expires in 1 h”.
- `trailingContent`: `StatusLabel(Warning, all_inclusive, "Full access")` dla `*`; inaczej brak.
- Swipe (end→start): tło `errorContainer`, `Icon(key_off)` + „Revoke”; puszczenie **nie usuwa**, tylko otwiera dialog revoke i wraca.

Uzasadnienie: M3 Lists — swipe jako skrót wyłącznie obok widocznej alternatywy. Alternatywy: (1) przycisk `Revoke access` w szczegółach; (2) `customActions = [CustomAccessibilityAction("Revoke access")]` na wierszu. Podpowiedź „Swipe to revoke” usunięta.

**Requests** (`ui/access/RequestsUi.kt`). Historia próśb, które wymagały odpowiedzi osoby przy urządzeniu:
```
LazyColumn
├ Row(horizontalScroll) FilterChip × 5: "All 12" · "Allowed 5" · "Denied 3" · "Timed out 2" · "Not shown 2"     (PL: Wszystkie · Zezwolone · Odrzucone · Bez odpowiedzi · Niepokazane)
├ SectionHeader "Today" | "Yesterday" | data      — grupy po dniach, najnowsze na górze
├ ListItem(headline client id, supporting mono tożsamość + "Allowed for today" | "Always allowed" | "Denied" | "Timed out" | "Cancelled — the app gave up" | "Not shown — no permission to display")
└ Text(bodySmall) "Keeps the last 50 requests from the past 30 days."
```
Szczegóły prośby („Access request”): sekcje Outcome (Result, Time, Waited, Shown as: „Dialog over other apps” | „Dialog opened from the notification” | „Notification (nobody opened it)” | „Could not be shown”) i „Asked for” (lista uprawnień jak w 6.10), Client ID; przy „Not shown” wyjaśnienie i przycisk „Open device setup” (→ Settings → Device and permissions). Stany: pusto → `EmptyState(history, "No access requests yet", "Requests that needed a person's answer are listed here.")`; filtr bez wyników → „No requests match this filter” + „Show all”. Filtr „Not shown” jest celem wiersza „N access requests were not shown” z Needs attention.

**Token detail** (panel szczegółów / ekran na compact):
```
Scaffold(TopAppBar(arrow_back, title = "Acme Cashier"))
└ LazyColumn
   ├ [gdy *] Banner(Warning, "Full access", "This client can call every method except super and experimental ones.")
   ├ SectionHeader "Client"
   ├ ListItem(overline "Type", headline "Android app")
   ├ CopyableRow("Package", "com.acme.cashier")            | ("Origin", url)
   ├ ListItem(overline "Signing certificate", headline mono "3fa91c0b7de4…")     [gdy jest]
   ├ SectionHeader "Permissions"
   ├ PermissionList (6.10) — albo ListItem("Service methods only", supporting "Can call system.* only.")
   ├ SectionHeader "Grant"
   ├ ListItem(overline "Granted", headline "29 Nov 2026, 07:15", supporting "by a person on this device" | "by service key dev-42" | "by device key")
   ├ ListItem(overline "Expires", headline "Never" | "1 Dec 2026, 06:15 (in 21 h)")
   ├ ListItem(overline "Token", headline mono "hal_c…12e90")
   └ OutlinedButton("Revoke access", icon key_off, colors = contentColor error, border error)   — fillMaxWidth na compact
```
Daty: `DateUtils`/`DateTimeFormatter` w locale urządzenia + czas względny.

**Stany:** pusto → `EmptyState(key, "No active tokens", "Apps appear here after they are granted access.")`; zatrzymany → `ServiceStoppedState` („Start the service to see access tokens.”) tylko w Tokens — Requests i „Access policies” działają bez serwisu; ładowanie (Room, IO) → `LinearProgressIndicator` pod zakładkami; token już nieistniejący → `EmptyState(error, "Token not found", "It may have been revoked or may have expired.")` + „Back to tokens”; po revoke → `Snackbar("Access revoked for pos-frontend")` (bez Undo — unieważnienie jest natychmiastowe i nieodwracalne, dlatego wcześniej dialog).

**Expanded:** list-detail dla **obu** zakładek (lista 360dp z zakładkami i wierszem „Access policies”, panel szczegółów max 840dp), więc układ nie skacze między zakładkami; po revoke wybór przechodzi na następny token.

```
Tokens, compact lista                compact szczegóły
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ Access [DEV]              ⚙  │   │ ← Acme Cashier               │
│  Tokens 4     Requests       │   │ ┌──────────────────────────┐ │
│  ━━━━━━━━                    │   │ │ ⚠ Full access            │ │
│ 🛡 Access policies         › │   │ │ This client can call     │ │
│ ──────────────────────────── │   │ │ every method except…     │ │
│ (🌐) pos-frontend            │   │ └──────────────────────────┘ │
│     https://pos.example-shop…│   │ Client                       │
│     3 permissions · Expires  │   │ TYPE     Android app         │
│     in 21 h                  │   │ PACKAGE  com.acme.cashier  ⧉ │
│ (🤖) Acme Cashier [∞ Full ac]│   │ SIGNING CERTIFICATE          │
│     com.acme.cashier         │   │ 3fa91c0b7de4…                │
│     Never expires            │   │ Permissions                  │
│ (🌐) dev-portal-test         │   │ ∞ Everything  *              │
│     http://localhost:5173    │   │ Grant                        │
│     Service methods only ·   │   │ GRANTED 29 Nov 2026, 07:15   │
│     Expires in 1 h           │   │ by a person on this device   │
│ (▤) label-printer-bridge     │   │ EXPIRES Never                │
│     dev.duma.labelbridge     │   │ TOKEN   hal_c…12e90          │
│     8 permissions · Expires… │   │ [ ⚿ Revoke access          ] │
├──────────────────────────────┤   └──────────────────────────────┘
│ ▢Over ▢Hardw ▢Conn ▣Access   │
└──────────────────────────────┘

Requests, compact lista
┌──────────────────────────────┐
│ Access [DEV]              ⚙  │
│  Tokens 4     Requests       │
│               ━━━━━━━━━      │
│ 🛡 Access policies         › │
│ [All 5][Allowed 2][Denied 1]…│
│ Today                        │
│ pos-frontend                 │
│ https://pos.example-shop.com │
│ Allowed for today · 09:12    │
│ unknown-client               │
│ Not shown — no permission to │
│ display · 08:40              │
│ Keeps the last 50 requests…  │
├──────────────────────────────┤
│ ▢Over ▢Hardw ▢Conn ▣Access   │
└──────────────────────────────┘
```

### 6.8 Settings → Security (dawniej Access → Sign-in)

**Cel:** zasady nadawania dostępu: super przez dialog, device key. **Runda 9, pkt 3:** te dwa ustawienia przeniesiono z zakładki „Sign-in” w Access do grupy „Security” w Settings (6.9); w Access zostaje tylko wiersz-link „Access policies” (6.7), który tam prowadzi. Powód: to rzadko zmieniane ustawienia, a nie codzienna praca z tokenami, i dzięki temu Access ma dwie zakładki o jednym charakterze (kto ma dostęp, kto prosił).

Zawartość grupy (`ui/settings/SecurityUi.kt`) bez zmian względem dawnej zakładki:
```
LazyColumn (max 840dp)
├ SectionHeader "Access requests"
├ ListItem(leading admin_panel_settings, headline "Allow super permissions in requests",
│          supporting "Lets a person on this device approve sensitive methods. When off, only a service key can grant them.",
│          trailing Switch)
├ SectionHeader "Device key"
├ ListItem(leading key, headline "Sign in with device key",
│          supporting "Apps can get a token with a JWT signed by this device's key (HS256).",
│          trailing Switch)
└ [gdy on] OutlinedCard
     ├ Text(labelMedium) "Device key"
     ├ Row: Text mono (zamaskowany "••••••••••••••••••••••" | jawny, SelectionContainer)
     │      IconButton(visibility | visibility_off, cd "Show key"/"Hide key")
     │      IconButton(content_copy, cd "Copy key")
     └ Text(bodySmall) "Unique to this device. Anyone with this key can grant themselves access — share it only with apps you trust."
```
Włączenie super: `AlertDialog(title = "Allow super permissions in requests?", text = "People using this device will be able to approve access to sensitive methods, such as raw printer commands or writing cards.", confirm = "Allow", dismiss = "Cancel")` — podniesienie uprawnień wymaga potwierdzenia (M3 Dialogs: decyzje o istotnych skutkach); wyłączenie — bez dialogu.
Kopiowanie: `ClipData` z `EXTRA_IS_SENSITIVE = true` (API 33+; na starszych własny klucz o tej nazwie); `Snackbar("Device key copied")`. Klucz maskuje się ponownie w `ON_STOP` (po opuszczeniu ekranu), a gdy jest odsłonięty, okno ma `FLAG_SECURE` (brak zrzutów ekranu); flaga jest zawsze zdejmowana przy wyjściu z ekranu (`SecurityHost`).
Grupa działa **także przy zatrzymanym serwisie** (stan czyta bezpośrednio z konfiguracji, nie z serwisu).

```
┌──────────────────────────────┐
│ ← Security                   │
├──────────────────────────────┤
│ Access requests              │
│ 🛡 Allow super permissions   │
│   in requests          (━○)  │
│   Lets a person on this      │
│   device approve sensitive…  │
│ Device key                   │
│ ⚿ Sign in with device key    │
│   Apps can get a token (●━)  │
│   with a JWT signed by…      │
│ ┌──────────────────────────┐ │
│ │ Device key               │ │
│ │ ••••••••••••••••••  👁 ⧉ │ │
│ │ Unique to this device.   │ │
│ │ Anyone with this key…    │ │
│ └──────────────────────────┘ │
└──────────────────────────────┘
```

### 6.9 Settings: hub z pięcioma grupami

**Runda 9, pkt 7 (wariant A).** Settings to hub pięciu grup; każda ma w wierszu jednolinijkowe podsumowanie stanu. Dawny płaski ekran „Device setup + About” i wiersz „Open web demo” zniknęły (demo jest na Overview, 6.1). Kod: `ui/settings/SettingsScreen.kt`, `SettingsGroup.kt`, `SecurityUi.kt`.

**Hub** (`TopAppBar(arrow_back, "Settings")`, pełnoekranowo nad nawigacją — bar/rail ukryty wszędzie):

| Grupa (EN / PL) | Ikona | Podsumowanie w wierszu | Zawartość |
|---|---|---|---|
| Device and permissions / Urządzenie i uprawnienia | `phone_android` | „Everything granted” albo „2 things to set up” | wiersze Notifications, Show over other apps, Keyboard filter (niżej) |
| Security / Bezpieczeństwo | `shield` | „Super: off · Key: on” | super uprawnienia i device key (6.8) |
| Widget and tile / Widżet i kafel | `widgets` | „Requests on the widget: on” | przełącznik „Show recent access requests on the widget” (prywatność ekranu głównego) oraz informacja o kaflu Szybkich ustawień |
| For developers / Dla programistów | `code` | „Port 8400 · local only” | **tylko build DEV** (+ `DevBadge`): wiersz „Server settings” (osobny ekran, 6.2.2) i „API documentation” (link do `protocol-http.md` w przeglądarce) |
| About / O aplikacji | `info` | numer wersji | wersja, wariant, „Diagnostics report” |

W buildach stable grupa „For developers” nie istnieje (4 grupy); linki do niej (m.in. z wiersza „Service is reachable from the network”) są ignorowane.

**Układ.** Telefon: hub jest listą (wiersz = ikona, nazwa, podsumowanie, chevron); tap **pushuje stronę grupy** (`TopAppBar(arrow_back, nazwa grupy)`), Back wraca do hubu. Od 840dp: hub jako lista 360dp po lewej z zaznaczoną grupą (`secondaryContainer`), strona grupy po prawej (max 840dp, nazwa grupy jako nagłówek w panelu); domyślnie wybrana „Device and permissions”. Stabilne cele wejścia: onboarding, „Needs attention” i długi tap w kafel prowadzą do **Device and permissions** (`settings/device-setup`), skrót launchera „Device setup” tak samo; widżet może prowadzić do dowolnej grupy (`settings/<group>`).

**Device and permissions** — każdy wiersz ma stan także wtedy, gdy wszystko jest w porządku:
```
LazyColumn (max 840dp)
├ ListItem(leading notifications, "Notifications", supporting "Shows access requests and service status.",
│          trailing StatusLabel(Ok "Allowed") | FilledTonalButton("Allow"))
├ ListItem(leading layers, "Show over other apps", supporting "Shows access requests on top of the app that asks. Without it they arrive as notifications.",
│          trailing StatusLabel(Ok "Allowed") | FilledTonalButton("Allow"))
└ ListItem(leading keyboard, "Keyboard filter", supporting "Stops scanners and card readers from typing into other apps. Used by MSR605X Card Reader/Writer, Sunmi Card Reader.",
           trailing StatusLabel(Ok "On") | FilledTonalButton("Turn on"))      [ukryty, gdy żaden plugin nie zgłasza reguł]
```
„Used by …” wymienia nazwy pluginów (do dwóch), a dla większej liczby „Used by 3 plugins.”. Wiersz Notifications jest pomijany poniżej Androida 13. Na compact przycisk jest pod supporting text, od 840dp w `trailingContent`. **Restricted (improvement #4):** gdy urządzenie nie pozwala aplikacjom otworzyć ustawienia (kiosk/MDM), wiersz pokazuje `StatusLabel(Neutral, lock, "Restricted")`, wyjaśnienie dla administratora i wiersz „How to turn it on”, który otwiera arkusz (`ModalBottomSheet`) z poleceniem `adb` i pakietem; po przejściu przez ograniczenie „Try opening settings again”. Podsumowanie grupy liczy brakujące wiersze („N things to set up”). Wiersz wskazany linkiem jest przewijany do widoku i podświetlany na 2 s.

Akcje: Notifications → `RequestPermission`; po trwałej odmowie → ustawienia powiadomień aplikacji. Overlay → `ACTION_MANAGE_OVERLAY_PERMISSION` z `package:`; Keyboard filter → `ACTION_ACCESSIBILITY_SETTINGS`. Gdy system odmawia otwarcia ustawienia → `Snackbar("Couldn't open Android settings")` i oznaczenie wiersza jako Restricted. Stan odświeżany po każdym powrocie do aplikacji (`ON_RESUME`).

**About:** `ListItem(leading kafel ze znakiem 40dp, "HAL Service", "Version 0.0.15 (18)")`; `ListItem(overline "Build", headline "Generic · Development", trailing DevBadge)` (wariant: Generic/Sunmi · Development/Stable); `ListItem(leading description, "Diagnostics report", supporting "Copy or share the device state for support.", trailing chevron_right)` → ekran raportu (kopiuj / udostępnij).

```
Telefon: hub                         Telefon: Device and permissions
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ ← Settings                   │   │ ← Device and permissions     │
├──────────────────────────────┤   ├──────────────────────────────┤
│ 📱 Device and permissions    │   │ 🔔 Notifications  [✔ Allowed]│
│    Everything granted      › │   │   Shows access requests and… │
│ 🛡 Security                  │   │ ▤ Show over other apps       │
│    Super: off · Key: off   › │   │   Shows access requests on   │
│ ▦ Widget and tile            │   │   top of the app…            │
│    Requests on the widget: on│   │   [Allow]                    │
│ </> For developers [DEV]   › │   │ ⌨ Keyboard filter            │
│    Port 8400 · local only    │   │   Stops scanners and card…   │
│ ⓘ About                    › │   │   [Turn on]                  │
│    Version 0.0.15 (18)       │   │                              │
└──────────────────────────────┘   └──────────────────────────────┘

Tablet / FLEX 3 (od 840dp): hub 360dp │ strona grupy
┌─────────────────────────┬──────────────────────────────────────┐
│ ▣ Device and permissions│ Security                             │
│ 🛡 Security      (zazn.)│ Access requests                      │
│ ▦ Widget and tile       │ 🛡 Allow super permissions… (━○)     │
│ </> For developers [DEV]│ Device key                           │
│ ⓘ About                 │ ⚿ Sign in with device key   (●━)     │
└─────────────────────────┴──────────────────────────────────────┘
```

#### 6.9.1 Server settings w hubie

Server settings (6.2.2) są **osobnym ekranem** pushowanym z grupy „For developers” (`Screen.ServerSettings`), nie modalem ani dialogiem: wariant z dialogiem pełnoekranowym/560dp odrzucono w rundzie 9 (pkt 5), makiety `R9-09` i `R9-10` są nieaktualne.

### 6.10 Dialog zgody (Grant request) — overlay i Activity

**Cel:** w < 10 s, bez wiedzy technicznej: kto prosi, o co, na jak długo; bezpieczna odmowa.

Jeden composable `GrantRequestContent(state: GrantRequestUiState, onDecision)`, renderowany w dwóch hostach (sekcja 7.3). Wygląd = M3 basic dialog: `Surface(shape = extraLarge 28dp, color = surfaceContainerHigh, tonalElevation = 6dp)`, szerokość `widthIn(min = 280dp, max = 560dp)`, padding 24dp, scrim 32% czerni. Nie używamy `AlertDialog()` z Compose (tworzy własne okno — w overlay niemożliwe), tylko odtwarzamy jego anatomię: icon → headline → supporting → actions.

**Drzewo:**
```
Box(fillMaxSize, scrim) → Surface(dialog)
└ Column
   ├ LinearProgressIndicator(progress = { remaining / 60f }, fillMaxWidth, trackColor = surfaceContainerHighest)   — przy samej górze, pod zaokrągleniem
   ├ Icon/Image 40dp, wyśrodkowana:
   │     aplikacja zainstalowana → ikona aplikacji (PackageManager)
   │     origin web             → Icon(language) w kółku secondaryContainer
   │     nieznany               → Icon(help) w kółku errorContainer
   ├ Text(headlineSmall, center): "Allow Acme Cashier to use hardware?"
   ├ IdentityRow (center): mono "com.acme.cashier"   |  "https://pos.example-shop.com"  |  mono pakiet (bez osobnej etykiety — „Unknown app" mówi baner poniżej, raz)
   │     pod spodem (bodySmall, onSurfaceVariant): "Client ID: unknown-client" — tylko gdy clientId ≠ nazwie aplikacji
   ├ [ryzyko] Banner(Error | Warning) — patrz niżej
   ├ Text(labelLarge): "It will be able to use:"
   ├ PermissionList (Column, heightIn(max = 240dp), verticalScroll)
   ├ Text(bodySmall, onSurfaceVariant, liveRegion off): "Denies automatically in 42 s"
   └ Column(spacedBy 8dp) — akcje ułożone pionowo, pełna szerokość
        FilledTonalButton("Allow for today")
        FilledTonalButton("Always allow")
        OutlinedButton("Don't allow")
```
**PermissionList** — każde uprawnienie to `ListItem` (gęsty, bez tła):
- `leadingContent`: ikona interfejsu/pluginu (`print`, `barcode_scanner`, `credit_card`, `scale`, `lightbulb`; fallback `memory`).
- `headlineContent`: nazwa czytelna z rejestru — „Printer", „Barcode Scanner", „Magnetic Card Reader" (nazwa definera/pluginu wg prefiksu permission).
- `supportingContent`: mono surowy string `printer.print`. Prefiks całego interfejsu (`printer`) → „All printer methods".
- Grupowanie: wiele uprawnień jednego interfejsu → jeden wiersz, supporting „printer.print, printer.cut" (max 2 linie + „+3 more" rozwijane).
- `*` → jeden wiersz `ListItem(leading all_inclusive (error), headline "Everything", supporting "All hardware and methods (*)")`.
- super (gdy dozwolone przełącznikiem) → `StatusLabel(Info, "Super")` przy wierszu.
- brak uprawnień → „Basic service information only".

**Banery ryzyka** (najwyżej jeden, wg wagi):
- `*`: `Banner(Warning, "Full access requested", "This app could use every device connected to this terminal.")` — ton **Warning**, nie Error: na realnym urządzeniu `*` to przypadek typowy (klient bez `requestedPermissions` dostaje `*`), a czerwień przy każdej prośbie przestaje cokolwiek znaczyć. Ikona `all_inclusive` w wierszu „Everything" w kolorze `warning`. Rekomendacja poza UI: klienci powinni deklarować uprawnienia; (B) dokumentacja/SDK.
- nieznany pakiet: jedyny przypadek w tonie Error: `Banner(Error, "Unknown app", "HAL Service can't verify which app is asking.")`.
- origin `http://` nie-localhost: `Banner(Warning, "Unencrypted website", …)`.

**Akcje — uzasadnienie:** M3 Dialogs: gdy etykiety się nie mieszczą w rzędzie, przyciski układa się pionowo; akcja odrzucająca nie może być między potwierdzającymi. Z systemowego dialogu uprawnień Androida („While using the app / Only this time / Don't allow") bierzemy **trzy rzeczy**: pionowy stos, równy nacisk wizualny opcji zgody (żadna nie jest „primary" — unikamy dark patternu) i odmowę na samym dole. **Kolejność zgód jest odwrotna niż w Androidzie — świadomie:** system stawia szerszy zakres pierwszy („While using the app" przed „Only this time"), my stawiamy najwęższą zgodę („Allow for today", 24 h) na górze. Uzasadnienie to bezpieczeństwo, nie zgodność ze wzorcem: (1) zasada najmniejszych uprawnień — pozycja pierwsza jest wybierana najczęściej, więc powinna nią być zgoda, która sama wygasa; (2) dialog wyskakuje w trakcie pracy w innej aplikacji i decyduje często osoba nietechniczna pod presją 60 s — pomyłka w stronę „na dziś" naprawia się sama, pomyłka w stronę „na zawsze" wymaga wejścia do panelu i revoke; (3) token „permanent" nie ma odpowiednika systemowego „while using" (nie wygasa przy zamknięciu aplikacji), więc analogia z Androidem i tak jest nieścisła. Koszt: użytkownik przyzwyczajony do Androida może odruchowo tapnąć pierwszą pozycję, oczekując szerszej zgody — skutek jest bezpieczny (węższa zgoda). „Always allow" zamiast „Allow permanently" (krócej). „Don't allow" zamiast „Deny (42)". Dla `*`/nieznanego: „Always allow" staje się `TextButton` (obniżony nacisk) — zgoda bezterminowa na wszystko nie powinna być równie łatwa.

**Zachowanie:**
- Brak zamknięcia przez tap w scrim i przez Back w overlay; w Activity Back = „Don't allow" (jak dziś).
- Timer: jedno źródło (deadline bezwzględny); pasek animowany płynnie, tekst co 1 s; w ostatnich 10 s pasek i tekst w kolorze `error`.
- Przyciski „Allow…" `enabled = false` przez pierwsze 800 ms (ochrona przed tapnięciem „w locie").
- Timeout / rozłączenie klienta: dialog znika; (B) krótkie powiadomienie „Request from Acme Cashier expired".
- Po decyzji: znika natychmiast, bez ekranu potwierdzenia.
- Haptyka: `HapticFeedbackType.Confirm`/`Reject` (API 34+, w przeciwnym razie brak).

**Compact vs expanded:** identyczny; max 560dp, wyśrodkowany; na landscape o małej wysokości (< 480dp) całość w `verticalScroll`, a akcje w `Row` (trzy przyciski obok siebie: `Don't allow` z lewej, zgody z prawej), bo pionowy stos się nie zmieści.

**Dostępność:** `semantics { paneTitle = "Access request" }`, fokus początkowy na tytule (nie na przycisku); odliczanie ogłaszane tylko przy 30 s i 10 s (`announceForAccessibility`), nie co sekundę; przy aktywnym TalkBack/Switch Access rekomendacja wydłużenia limitu (wymaga backendu — B; WCAG 2.2.1 Timing Adjustable — **ryzyko do odnotowania**: 60 s bez możliwości przedłużenia formalnie narusza kryterium); przyciski pełnej szerokości, wys. 48dp, odstęp 8dp (rękawiczki).

```
┌────────────────────────────────┐      wariant „*" (web origin)
│▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░░░│     ┌────────────────────────────────┐
│             [icon]             │     │▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░░░│
│   Allow Acme Cashier to use    │     │              (🌐)              │
│           hardware?            │     │  Allow pos-frontend to use     │
│        com.acme.cashier        │     │           hardware?            │
│                                │     │  https://pos.example-shop.com  │
│ It will be able to use:        │     │ ┌────────────────────────────┐ │
│ 🖨 Printer                     │     │ │ ⛔ Full access requested    │ │
│    printer.print               │     │ │ This app could use every   │ │
│ ▥ Barcode Scanner              │     │ │ device connected to this…  │ │
│    barcodeScanner.read         │     │ └────────────────────────────┘ │
│ ▭ Magnetic Card Reader         │     │ It will be able to use:        │
│    magneticCardReader.read     │     │ ∞ Everything                   │
│                                │     │    All hardware and methods (*)│
│ Denies automatically in 42 s   │     │ Denies automatically in 42 s   │
│ ╭────────────────────────────╮ │     │ ╭────────────────────────────╮ │
│ │      Allow for today       │ │     │ │      Allow for today       │ │
│ ╰────────────────────────────╯ │     │ ╰────────────────────────────╯ │
│ ╭────────────────────────────╮ │     │         Always allow           │
│ │        Always allow        │ │     │ ╭────────────────────────────╮ │
│ ╰────────────────────────────╯ │     │ │        Don't allow         │ │
│ ╭────────────────────────────╮ │     │ ╰────────────────────────────╯ │
│ │        Don't allow         │ │     └────────────────────────────────┘
│ ╰────────────────────────────╯ │
└────────────────────────────────┘
```

### 6.11 Dialog revoke

`AlertDialog` (M3 basic dialog z ikoną):
- `icon = Icon(key_off)`
- `title = "Revoke access for pos-frontend?"`
- `text = "It will lose access to hardware right away and will have to ask again."`
- `confirmButton = TextButton("Revoke", colors = contentColor error)`
- `dismissButton = TextButton("Cancel")`
Uzasadnienie: M3 Dialogs — tytuł jako pytanie z nazwą obiektu, treść = konsekwencja, akcja nazwana czasownikiem (nie „OK"); akcja destrukcyjna w kolorze `error`. Dialog (a nie Snackbar+Undo), bo skutku nie da się cofnąć.

```
┌────────────────────────────────┐
│              ⚿̸                 │
│  Revoke access for             │
│  pos-frontend?                 │
│                                │
│  It will lose access to        │
│  hardware right away and will  │
│  have to ask again.            │
│                                │
│               Cancel   Revoke  │
└────────────────────────────────┘
```

### 6.12 Dialog Stop

`AlertDialog(icon = stop_circle, title = "Stop HAL Service?", text = "Apps lose access to hardware until you start it again. It starts automatically after a restart of the device.", confirm = TextButton("Stop"), dismiss = TextButton("Cancel"))`.

### 6.13 Onboarding uprawnień (pierwsze uruchomienie)

**Cel:** wyjaśnić i zebrać uprawnienia bez zaskakującego przerzucenia do ustawień. Serwis startuje w tle. Przejście do ekranu głównego wymaga nadania wszystkich wymaganych uprawnień.

Jeden ekran-lista kroków (nie karuzela — M3/Android: proś o uprawnienie w kontekście z uzasadnieniem; jedna lista jest szybsza dla serwisanta konfigurującego wiele terminali):
```
Scaffold (bez nawigacji; bottomBar = Row z przyciskami)
└ Column(max 560dp, wyśrodkowana, padding 24dp)
   ├ Kafel gradientowy ze znakiem 72dp
   ├ Text(headlineMedium) "Set up this device"
   ├ Text(bodyLarge, onSurfaceVariant) "HAL Service runs in the background and lets apps use this device's hardware. Two permissions make access requests work."
   ├ OutlinedCard
   │   ├ ListItem(leading notifications, "Notifications", supporting "To show access requests and that the service is running.",
   │   │          trailing FilledTonalButton("Allow") | StatusLabel(Ok,"Allowed"))
   │   ├ HorizontalDivider
   │   ├ ListItem(leading layers, "Show over other apps", supporting "To show access requests on top of the app that asks. Opens Android settings.",
   │   │          trailing FilledTonalButton("Allow") | StatusLabel(Ok,"Allowed"))
   │   └ [gdy są pluginy z regułami] ListItem(leading keyboard, "Keyboard filter (optional)", supporting "Stops scanners and card readers from typing into other apps. Opens accessibility settings.", trailing OutlinedButton("Set up"))
   └ bottomBar: TextButton("Skip")  ·  Button("Done")
```
- Pokazywany raz (flaga w `SharedPreferences`/DataStore), tylko gdy czegoś brakuje. Android < 13: wiersz Notifications pominięty.
- Po powrocie z ustawień wiersz zmienia się na „Allowed" (odświeżenie w `ON_RESUME`).
- Jeśli brakuje wymaganej zgody, oba przyciski są nieaktywne. Gdy brakuje tylko opcjonalnych zgód, działa wyłącznie „Pomiń”. Po nadaniu wszystkich zgód działa wyłącznie „Gotowe”. Oba przyciski prowadzą do Overview.
- Expanded: ta sama kolumna 560dp wyśrodkowana na `surface`; bez dwupanelowości.
- Dostępność: kolejność fokusu tytuł → opis → kroki → przyciski; każdy przycisk z cd „Allow notifications" itd.

```
┌──────────────────────────────┐
│            ╭────╮            │
│            │ H  │            │
│            ╰────╯            │
│     Set up this device       │
│ HAL Service runs in the      │
│ background and lets apps use │
│ this device's hardware…      │
│ ┌──────────────────────────┐ │
│ │ 🔔 Notifications [Allow] │ │
│ │   To show access reques… │ │
│ │──────────────────────────│ │
│ │ ▤ Show over other apps   │ │
│ │   To show access requests│ │
│ │   on top of the… [Allow] │ │
│ │──────────────────────────│ │
│ │ ⌨ Keyboard filter        │ │
│ │   (optional)    [Set up] │ │
│ └──────────────────────────┘ │
│                              │
│ Skip                  [Done] │
└──────────────────────────────┘
```

### 6.14 Stany wspólne — podsumowanie

| Stan | Gdzie | Realizacja |
|---|---|---|
| Serwis zatrzymany | Hardware, Connections, Access/Tokens, szczegóły | `ServiceStoppedState` z `Button("Start service")` — start możliwy z każdego miejsca; Overview: wyśrodkowany hero (6.1) bez Connect/Summary; Access/Requests, „Access policies” i Settings działają normalnie |
| Uruchamianie | Overview; przycisk w `ServiceStoppedState` | `LinearProgressIndicator` indeterminate + przycisk disabled „Starting…"; timeout 5 s → Failed |
| Błąd startu / nieoczekiwane zatrzymanie | Overview | hero w tonie error: „Couldn't start” + `Button("Try again")` albo „Service stopped unexpectedly” + zapisany komunikat; link „Diagnostics report” |
| Pusto | listy | `EmptyState` z ikoną, tytułem, zdaniem wyjaśnienia |
| Ładowanie | Tokens (Room) | `LinearProgressIndicator` pod zakładkami; brak szkieletów |
| Nie znaleziono | szczegóły | `EmptyState(error, …)` + powrót |
| Błąd akcji | wszędzie | `Snackbar` z opisem i ewentualnie „Retry" |
| Sukces akcji | kopiowanie, zapis, revoke | `Snackbar`; zmiana kolejności providerów bez snackbara (widać ją od razu) |

### 6.15 Kluczowe stringi (EN, do `strings.xml`)

| Klucz | Tekst |
|---|---|
| `nav_overview` / `nav_hardware` / `nav_connections` / `nav_access` | Overview / Hardware / Connections / Access |
| `status_running` / `status_stopped` / `status_starting` / `status_failed` | Running / Stopped / Starting… / Couldn't start |
| `status_listening` | Listening on %1$s |
| `status_stopped_body` | Apps can't reach hardware until you start the service. |
| `action_start` / `action_stop` / `action_retry` | Start service / Stop / Try again |
| `attention_title` | Needs attention |
| `attention_interface_off_title` / `_body` | %1$s: its provider is switched off / %1$s is ready but switched off. Apps calling %2$s.* will fail until you turn it on. |
| `attention_interface_wanted_title` / `_body` | %1$s has no provider / %1$s has access to it, but nothing provides it. Apps calling %2$s.* will fail. |
| `attention_empty` | Nothing needs attention |
| `connect_title` | Connect |
| `plugin_state_active` / `_not_connected` / `_not_supported` / `_experimental` / `_experimental_off` | Active / Not connected / Not supported / Experimental / Experimental · off |
| `plugin_counts` (plurals ×2) | %d method(s), %d event(s) |
| `source_builtin` / `source_external` | Built-in / External app |
| `kbd_filter_title` / `_body` / `_action` | Keyboard filter / Stops this device from typing into other apps. / Open accessibility settings |
| `providers_hint` | Apps that use %1$s get the first one that is on and connected. Move one up to prefer it. |
| `providers_hint_technical` / `providers_order_title` | Calls to %1$s.* without @pluginId go to the default. / Preferred order |
| `provider_default` / `_ready` / `_off` | Default / Ready / Off |
| `token_full_access` / `token_service_only` | Full access / Service methods only |
| `token_expires_in` / `token_never_expires` | Expires in %1$s / Never expires |
| `revoke_title` / `_body` / `_confirm` | Revoke access for %1$s? / It will lose access to hardware right away and will have to ask again. / Revoke |
| `grant_title` | Allow %1$s to use hardware? |
| `grant_list_label` | It will be able to use: |
| `grant_allow_today` / `grant_allow_always` / `grant_deny` | Allow for today / Always allow / Don't allow |
| `grant_countdown` (plurals) | Denies automatically in %d s |
| `grant_full_title` / `_body` | Full access requested / This app could use every device connected to this terminal. |
| `grant_unknown_title` / `_body` | Unknown app / HAL Service can't verify which app is asking. |
| `notif_service_title` / `_text` | HAL Service is running / Listening on %1$s |
| `notif_grant_title` / `_text` | %1$s wants to use hardware / Tap to review. Denies automatically in 60 s. |
| `overview_hero_stopped_title` / `overview_hero_unexpected_title` | Service is stopped / Service stopped unexpectedly |
| `hw_group_problem` / `_working` / `_connectable` / `_not_applicable` | Needs attention · %1$d / Working · %1$d / Can be connected · %1$d / Not for this device · %1$d |
| `hw_if_group_available` / `_unavailable` | Available · %1$d / Unavailable on this device · %1$d |
| `access_policies_title` | Access policies |
| `overview_demo_title` | Try it in the demo |
| `copied` | Copied |

Zasady: sentence case; bez „please"; bez wersalików; czasownik w przyciskach; terminy stałe — *plugin, interface, provider, token, access request, super permission, device key* (jedno słowo na jedno pojęcie: „provider", nie „implementor"; „access request", nie „permission request" — „permission" zostaje dla uprawnień Androida i stringów uprawnień HAL).

---

## 7. Notyfikacje i dialog nad innymi aplikacjami

### 7.1 Kanały i powiadomienia

| | Foreground | Access request |
|---|---|---|
| Channel ID (bez zmian — zachowuje ustawienia użytkownika) | `hal_service` | `hal_grant_requests` |
| Nazwa kanału / opis | „Service status" / „Shows that HAL Service is running" | „Access requests" / „Apps asking to use hardware" |
| Importance | `IMPORTANCE_LOW` (bez dźwięku) | `IMPORTANCE_HIGH` (heads-up) |
| Small icon | `ic_stat_hal` — monochromatyczny znak (chip z H), 24dp, z `ic_launcher_monochrome`; `setColor(#4C5CF5)` | ten sam znak (spójna tożsamość; pilność niesie heads-up, nie ikona alertu) |
| Tytuł / tekst | „HAL Service is running" / „Listening on 127.0.0.1:8400" (LAN: „Reachable from the network on port 8400") | „Acme Cashier wants to use hardware" / „Tap to review." + `BigTextStyle` z listą uprawnień |
| Content intent | `MainActivity` → Overview (`FLAG_IMMUTABLE`, `singleTop`) | `GrantPermissionActivity` (jak dziś) |
| Akcje | `Stop` → broadcast/`startService(ACTION_STOP)` | `Review` (= content intent), `Don't allow` (→ receiver kończy `CompletableDeferred` odmową). **Brak „Allow"** — zgoda wymaga zobaczenia pełnej treści dialogu. |
| Kategoria | `CATEGORY_SERVICE` | brak pasującej; **nie** nadużywać `CATEGORY_CALL/ALARM` (obchodzą DND) — zostawić nieustawioną lub `CATEGORY_STATUS` |
| Inne | `setOngoing(true)`, `setOnlyAlertOnce(true)`, `setShowWhen(false)`, `FOREGROUND_SERVICE_IMMEDIATE`, `VISIBILITY_PUBLIC` | `setAutoCancel(true)`, `setTimeoutAfter(pozostały czas)`, `setWhen(deadline)` + `setUsesChronometer(true)` + `setChronometerCountDown(true)` (API 24+ — odliczanie w nagłówku), `VISIBILITY_PRIVATE` + `setPublicVersion("An app wants to use hardware")`, usuwane przy timeout/anulowaniu (jak dziś) |

Migracja na `NotificationCompat` (jedna ścieżka dla API 24–36). Nazwy kanałów można bezpiecznie zaktualizować ponownym `createNotificationChannel`.
Akcja `Stop` w powiadomieniu działa bez potwierdzenia (powiadomienie nie ma dialogów) — **do potwierdzenia przez właściciela**; alternatywa: akcja `Open` zamiast `Stop` w buildzie stable.

### 7.2 Kiedy co się pokazuje

1. Overlay przyznany → dialog w oknie overlay (bez powiadomienia).
2. Brak overlay, powiadomienia dozwolone → powiadomienie heads-up → Activity.
3. Brak obu → prośba wygaśnie po 60 s. Dlatego oba braki są w „Needs attention" i onboardingu; (B) log nieodebranych próśb.

### 7.3 Dialog nad innymi aplikacjami — rekomendacja techniczna

**Rekomendacja: `ComposeView` w oknie `TYPE_APPLICATION_OVERLAY`, ten sam `GrantRequestContent` co w Activity.**

Dlaczego nie zostać przy `AlertDialog`:
- Motyw `Theme.Material.Light.Dialog.Alert` jest zawsze jasny i nie zna palety marki; nawet po podmianie na `MaterialAlertDialogBuilder` z M3 trzeba utrzymywać **drugą implementację** layoutu (XML/Views) równolegle do Compose — to dokładnie dzisiejsze źródło niespójności (`25-…` vs `28-…`).
- Standardowy `AlertDialog` nie pomieści ikony aplikacji, banera ryzyka, listy z ikonami i paska czasu bez własnego `setView` — czyli i tak własny layout.

Dlaczego nie „zawsze Activity": start Activity z tła jest ograniczony (Android 10+; wyjątek dla posiadaczy `SYSTEM_ALERT_WINDOW` był w Androidzie 15+ zawężany), a w trybie kiosk/lock task obce Activity bywają blokowane — okno overlay działa w obu przypadkach. Ścieżka Activity zostaje jako fallback z powiadomienia (jak dziś). *Do weryfikacji na urządzeniach docelowych (Sunmi, lock task).*

Jak (szkic):
- `GrantOverlayWindow(context)`: tworzy `ComposeView`, ustawia na nim `ViewTreeLifecycleOwner`, `ViewTreeSavedStateRegistryOwner` (własny obiekt implementujący `LifecycleOwner + SavedStateRegistryOwner`, przeprowadzany przez `CREATED → RESUMED` przy `addView`, `DESTROYED` przy `removeView`) oraz `ViewTreeViewModelStoreOwner` (pusty). `setViewCompositionStrategy(DisposeOnDetachedFromWindow)`.
- `WindowManager.LayoutParams(MATCH_PARENT, MATCH_PARENT, TYPE_APPLICATION_OVERLAY, FLAG_LAYOUT_IN_SCREEN or FLAG_DIM_BEHIND?, TRANSLUCENT)` — scrim rysujemy sami w Compose (spójny z Activity), okno jest focusable (potrzebne dla TalkBack i Back). Back: `OnBackPressedDispatcher` niedostępny → `ComposeView.setOnKeyListener`/`dispatchKeyEvent` konsumuje `KEYCODE_BACK` bez akcji.
- Motyw: `HalTheme(darkTheme = isSystemInDarkTheme())` — `Configuration` kontekstu serwisu odzwierciedla tryb nocny systemu; sprawdzić `uiMode` z `createConfigurationContext`, jeśli serwis ma nieaktualną konfigurację.
- Bezpieczeństwo: `filterTouchesWhenObscured = true` na `ComposeView` (ochrona przed tapjackingiem przez inne nakładki) + opóźnienie 800 ms.
- Insets: okno na pełny ekran, dialog wyśrodkowany z `safeDrawingPadding()`.
- Wynik: bez zmian — `CompletableDeferred<GrantDecision>`.
- Testy: `GrantRequestContent` jest czystym composable → Roborazzi bez okna overlay.

**Plan B** (gdy `ComposeView` w overlay okaże się niestabilny na starych Sunmi/Android 7): `AlertDialog` z `ContextThemeWrapper(context, R.style.ThemeOverlay_Hal_Dialog)` opartym o `Theme.Material3.DayNight.Dialog.Alert` i `setView(ComposeView)` — ta sama treść Compose, okno i przyciski zarządzane przez platformowy dialog. Wymaga tych samych ownerów lifecycle, ale okno tworzy sprawdzony kod.

---

## 8. Architektura Compose (skrót)

**Zależności:** Compose BOM, `material3`, `material3-adaptive-navigation-suite`, `material3.adaptive:adaptive`, `adaptive-layout`, `adaptive-navigation`, `navigation-compose` (type-safe routes, `kotlinx.serialization`), `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`, `activity-compose`; test: Roborazzi (`roborazzi`, `roborazzi-compose`), Robolectric (już jest). Po migracji usuwamy `recyclerview`, `swiperefreshlayout`, `drawerlayout`; `appcompat`/`material` tylko jeśli potrzebne motywowi okna.

**Warstwa stanu (nad obecnymi statykami, bez przebudowy backendu):**
```
HalStateRepository (object/singleton, application scope)
  val service: StateFlow<ServiceState>          // Stopped | Starting | Running(host, port, lanAddresses) | Failed
  val plugins: StateFlow<List<PluginUi>>
  val interfaces: StateFlow<List<InterfaceUi>>
  val transports: StateFlow<TransportsUi>
  val tokens: Flow<List<TokenUi>>               // Room: zmienić DAO na Flow<List<TokenEntity>>
  val devicePermissions: StateFlow<DevicePermissionsUi>   // overlay, notifications, keyboard filter
  fun refresh(); suspend fun start(); fun stop(); fun setProviderOrder(...); ...
```
Etap 1: repozytorium **odpytuje statyki** (`HalService.isServiceRunning`, rejestry) — `refresh()` po każdej akcji, w `ON_RESUME` oraz ticker 1 s tylko gdy UI jest `STARTED` (`repeatOnLifecycle`). Etap 2 (osobne zadanie backendowe): `HalService` publikuje `MutableStateFlow` i ticker znika. UI nie zauważa różnicy.

**ViewModel na destynację** (`OverviewViewModel`, `HardwareViewModel`, `PluginDetailViewModel(pluginId)`, `InterfaceDetailViewModel`, `ConnectionsViewModel`, `AccessViewModel`, `SettingsViewModel`): `val uiState: StateFlow<XUiState>` (`stateIn(WhileSubscribed(5_000))`), zdarzenia jednorazowe (snackbar) przez pole stanu `userMessage` konsumowane przez UI.

**Composables — dwa poziomy:**
- `XRoute(viewModel, onNavigate…)` — zbiera stan (`collectAsStateWithLifecycle`), jedyne miejsce z ViewModelem.
- `XScreen(state: XUiState, onAction: (XAction) -> Unit, modifier)` — **stateless**, bez zależności od Androida poza Compose; to one są renderowane w `@Preview` i Roborazzi. Modele `*Ui` to niezmienne `data class` w `ui/model` — bez typów z `hal-contract`, żeby fake dane były trywialne.
- `@PreviewScreenSizes` + `@PreviewLightDark` + `@PreviewFontScale` na każdym `XScreen`; dane z `PreviewData` (wspólne z testami — sekcja 10).

**Nawigacja:**
```kotlin
@Serializable object Overview; @Serializable data class Hardware(val tab: HardwareTab = Plugins)
@Serializable object Connections; @Serializable object BroadcastEvents; @Serializable object ServerSettings
@Serializable data class Access(val tab: AccessTab = Tokens)
@Serializable object Settings; @Serializable object Onboarding
```
`MainActivity : ComponentActivity` → `HalTheme { HalApp() }`; `HalApp` = `NavigationSuiteScaffold(navigationSuiteItems = …) { NavHost(…) }` z `saveState/restoreState` dla destynacji głównych. Szczegóły pluginu/interfejsu/tokenu **nie są osobnymi trasami NavHost** — żyją w `NavigableListDetailPaneScaffold` (`rememberListDetailPaneScaffoldNavigator<String>()`), co daje poprawny back i predictive back na obu klasach okna. Deep link z Overview („No provider for light") = nawigacja do `Hardware(tab = Interfaces)` z argumentem `selectedId`. Stare `PluginDetailActivity`/`InterfaceDetailActivity` usuwane na końcu (lub trampoliny do `MainActivity` z extra, jeśli coś zewnętrznego je woła). **Stan wdrożenia:** zamiast `NavHost` i `NavigableListDetailPaneScaffold` aplikacja używa prostej nawigacji opartej na stanie (`AppNavState` w `ui/shell/Navigation.kt`: wybrana destynacja, stos pushowanych ekranów — Settings, Diagnostics, Broadcast events, Server settings — oraz osobne stosy stron Hardware i Access, zapisywane przez `Saver`); układ list-detail od 840dp składają ekrany ręcznie. `MainActivity` jest osiągana przez `activity-alias` `.service.DashboardActivity`.

**Motyw:** `ui/theme/Color.kt` (wygenerowane), `Theme.kt` (`HalTheme(darkTheme, content)` → `MaterialTheme(colorScheme, typography, shapes)` + `CompositionLocalProvider(LocalHalColors)`), `Type.kt` (`HalType.mono*`). Motyw okna XML: `Theme.Material3.DayNight.NoActionBar` z `windowBackground` = surface (bez błysku przy starcie); splash screen API (`core-splashscreen`) z kaflem marki.

**Struktura pakietów** (`…hal.service.ui`):
```
ui/theme/            Color, Theme, Type, HalColors
ui/components/       StatusLabel, SectionHeader, CodeBlock, CopyableRow, EmptyState, Banner, DevBadge, PermissionList, MethodCard
ui/model/            *Ui data classes, enums (PluginState, Status…)
ui/data/             HalStateRepository, mappers (descriptor → Ui)
ui/navigation/       Routes, HalApp, TopLevelDestination
ui/overview/         OverviewRoute, OverviewScreen, OverviewViewModel
ui/hardware/         HardwareScreen, PluginListPane, PluginDetailPane, InterfaceListPane, InterfaceDetailPane, VMs
ui/connections/      ConnectionsScreen, BroadcastEventsScreen, ServerSettingsScreen, HttpEndpointsSheet
ui/access/           AccessScreen, TokenListPane, TokenDetailPane, SignInPane, RevokeDialog
ui/settings/         SettingsScreen
ui/onboarding/       OnboardingScreen
ui/grant/            GrantRequestContent, GrantOverlayWindow, GrantPermissionActivity (Compose)
ui/preview/          PreviewData (fake dane — także dla testów; w source secie debug lub test-fixtures)
```

**Testy screenshotowe (Roborazzi):** jeden test parametryzowany na `XScreen` × {phone 411×891, pos 1280×800 `@Config(qualifiers = "w1280dp-h800dp-land-mdpi")`} × {light, dark}; `composeTestRule.setContent { HalTheme(dark) { XScreen(PreviewData.x) } }`; `captureRoboImage("…/NN-name-phone-light.png")`. Stateless ekrany + stałe dane + **stały zegar** (wstrzykiwany `now` do formatowania „Expires in 21 h") = deterministyczne obrazy. Dialog zgody: `GrantRequestContent` na przyciemnionym tle. Dodatkowo test dostępności: `composeTestRule.onRoot().printToLog` + sprawdzenie min. rozmiarów celów (Compose `assertTouchHeightIsAtLeast(48.dp)`) dla `IconButton`-ów.

---

## 9. Plan migracji

Zasada: aplikacja działa po każdym etapie; stary i nowy UI współistnieją; każdy etap to osobny PR ze zrzutami before/after. **Stan:** plan zrealizowany w PR #29; tabela poniżej to zapis pierwotnych założeń, z adnotacjami o odstępstwach.

| Etap | Zakres | Dlaczego w tej kolejności | Ryzyka / zabezpieczenia |
|---|---|---|---|
| **0. Fundament** | Compose + M3 w Gradle; `HalTheme`, kolory z seeda, komponenty wspólne, `PreviewData`, harness Roborazzi dla Compose. **Szybka wygrana bez Compose:** motyw XML starych Activity → `Theme.Material3.DayNight.NoActionBar` z paletą indygo (naprawia X1, X2 od razu). | Wszystko inne od tego zależy. | Rozmiar APK (+~2–3 MB po R8); minSdk 24 OK; sprawdzić build 4 wariantów. Zmiana motywu MDC→M3 może przestawić wygląd starych widoków — zrzuty obecnego harnessu jako regresja. |
| **1. Dialog zgody + powiadomienia** | `GrantRequestContent`, Compose w `GrantPermissionActivity`, `GrantOverlayWindow`, `NotificationCompat`, ikona `ic_stat_hal`, akcje. | Najczęstsza interakcja większości ludzi; kod izolowany (2 pliki + fragment `HalService`); największy zysk bezpieczeństwa. | Overlay `ComposeView` na Android 7–9/Sunmi → test na urządzeniu, plan B (7.3). Zachować kontrakt `CompletableDeferred` i deadline. Flaga `BuildConfig`/prefs `useComposeGrantDialog` do szybkiego wyłączenia. |
| **2. Warstwa stanu + szkielet** | `HalStateRepository` (polling statyków), `MainActivity` z `NavigationSuiteScaffold`, Overview, onboarding, Settings. Pierwotny plan: stary `DashboardActivity` zostaje launcherem, a nowy UI jest dostępny z pozycji szuflady „Try new UI” (DEV). **Ostatecznie** nie było przełącznika ani pozycji „Try new UI”: Compose `MainActivity` jest jedynym UI od razu. | Overview + onboarding usuwają P1 (Start/Stop, wyrzucanie do ustawień). | Dwa launchery → `activity-alias` z `enabled` przełączanym flagą; nie zmieniać nazwy komponentu launchera (skróty na ekranach terminali!) — docelowo alias o **starej nazwie** `DashboardActivity` wskazuje `MainActivity`. |
| **3. Connections** | Transporty, Broadcast events, Server settings (DEV; po rundzie 9 w Settings → For developers), HTTP sheet (usunięty w rundzie 9). | Proste listy, weryfikują wzorce komponentów. | Refleksja po `IntentTransport.Companion` — przenieść do repozytorium, błędy → Snackbar. |
| **4. Hardware** | Listy + list-detail, Plugin detail, Interface detail. | Największy ekran; korzysta z dojrzałych komponentów. | Mapowanie deskryptorów (grupy, experimental, features) — testy jednostkowe mapperów na danych z obecnego harnessu; długie JSON-y (wydajność `LazyColumn` — bloki kodu jako osobne itemy). |
| **5. Access** | Tokens (DAO → `Flow`), Token detail, revoke, Sign-in (po rundzie 9: Settings → Security; w Access zakładka Requests). | Zależne od Room; device key = zmiana wrażliwa. | Maskowanie klucza nie może zepsuć istniejących procedur wdrożeniowych — komunikat w release notes. |
| **6. Przełączenie i sprzątanie** | `MainActivity` domyślna we wszystkich wariantach; usunięcie `DashboardActivity`, `PluginDetailActivity`, `InterfaceDetailActivity`, zależności Views, starych kolorów; `values-pl` dla grant + powiadomień. **Wykonane:** komponent `.service.DashboardActivity` istnieje już tylko jako `activity-alias` na `MainActivity` (skróty i konfiguracje kiosk/MDM nadal działają); stary AlertDialog zgody został wyłącznie jako automatyczny fallback dla okna overlay. | — | Zewnętrzne intencje do starych Activity → trampoliny przez jedno wydanie. Stare testy screenshotowe usuwane dopiero tutaj. |
| **7. (opcjonalnie) Backend reaktywny** | `HalService` publikuje `StateFlow`; usunięcie tickera. | Poza zakresem UI. | — |

Ryzyka ogólne: (a) Robolectric + Compose + okna overlay — testować composable, nie okno; (b) terminale z nietypową gęstością/`fontScale` — preview z `fontScale = 1.3`; (c) tryb kiosk może blokować `ACTION_MANAGE_OVERLAY_PERMISSION`/ustawienia dostępności — przyciski „Allow" muszą obsłużyć `ActivityNotFoundException` Snackbarem „Couldn't open Android settings".

---

## 10. Lista makiet do zbudowania

Katalog makiet: [`img/proposed/`](img/proposed/). Nazwy: `NN-name-{phone|pos}-{light|dark}.png`. Rozmiary jak w obecnym harnessie: **phone** 411×891dp, **pos** 1280×800dp landscape mdpi. **Decyzja: `pos` zostaje 1280×800dp** — to dolna granica szerokich terminali (trudniejszy przypadek dla list-detail) i zachowuje porównanie 1:1 z obecnymi zrzutami; dodatkowo 4 rendery kontrolne w rozmiarze FLEX 3 **1506×847dp** z sufiksem `flex3` zamiast `pos` (`01-overview-running-flex3-light`, `09-plugins-detail-flex3-light`, `10a-plugin-overview-ss2222-flex3-light`, `14-interface-providers-printer-flex3-light`), żeby potwierdzić max-width 840/1040dp. Bez paska statusu (jak obecne), ale z dolnym `NavigationBar`. Wariant danych: **genericDevelopment** (DevBadge widoczny), wersja `0.0.13 (16)`. „Teraz" = `2026-11-30 09:15` (stały zegar).

### 10.1 Fake dane (identyczne z obecnymi zrzutami)

**Serwis:** running, `127.0.0.1:8400`; `ws://127.0.0.1:8400/ws`; `http://127.0.0.1:8400/api`. Wariant LAN: bind `0.0.0.0`, adresy lokalne pokazywane jako `ws://localhost:8400/ws` i `http://localhost:8400/api`, adres LAN `169.254.0.2` (`ws://169.254.0.2:8400/ws`, `http://169.254.0.2:8400/api`) — jak w [`02-dashboard-running-lan-full-phone-light.png`](img/current/02-dashboard-running-lan-full-phone-light.png); Server settings: custom port zaznaczony (8400), LAN zaznaczony.

**Pluginy** (nazwa · id · wersja · źródło · metody/eventy · stan):
- Bluetooth ESC/POS Printer · `bt.printer` · v1 · External `dev.duma.android.hal.bundle.btprinter` · 1/0 · Active
- Dymo M10 Postal Scale · `dymo.m10` · v2 · External `dev.duma.android.hal.bundle.dymo` · 1/1 · Active
- MSR605X Card Reader/Writer · `msr605x` · v4 · External `dev.duma.android.hal.bundle.msr605x` · 3/1 · Active · keyboard filter: reguły `USB 0801:0003`, `USB 1A86:7523`, filtr **Off** · metody `msr605x.read`, `msr605x.write` (Super), `msr605x.erase` (Super)
- Sunmi Card Reader · `sunmi.card` · v2 · Built-in · 3/2 · Active, w tym 2 metody i 1 event experimental (opt-in off) · reguła `USB 1A86:7523` · caps `card.reader` · metody: `sunmi.card.read` („Waits for a magnetic stripe swipe and returns the tracks.", permission `sunmi.card.read`, params `{"timeoutMs":15000}`), experimental: `sunmi.card.readNfc` („Reads an NFC card UID (preview).", Experimental), `sunmi.card.emvTransaction` („Runs a raw EMV transaction (preview, may change).", Super + Experimental, permission `sunmi.card.emv`) · eventy: `sunmi.card.swiped`, experimental `sunmi.card.nfcDetected` · interfejs: provides `magneticCardReader` v1
- Sunmi Device Info · `sunmi.device` · v1 · Built-in · 1/0 · Active · caps `device.info`
- Sunmi Printer · `sunmi.printer` · v3 · Built-in · 4/2 · Active · caps `printer, print, receipt` · ustawienia: „Cut the paper after every receipt" (on; „When enabled the cutter fires after each print job; disable for continuous label rolls."), „Beep when a print job finishes" (off), „High print density" (off; „Darker output, slower printing and more paper-roll heat; recommended only for thin thermal paper.") · grupy: **Printing** — `sunmi.printer.print` („Prints plain text lines with optional alignment and font size.", permission `sunmi.printer.print`, params `{"lines":["HAL Cafe","Latte x2   7.00","TOTAL     7.00"],"align":"center","fontSize":24}`, result `{"jobId":"j-1042","status":"queued"}`), `sunmi.printer.printEscPos` (Super, permission `sunmi.printer.raw`, params `{"data":"G0AbYQFIQUwgQ2FmZQ0K"}`, result `{"jobId":"j-1043","status":"queued"}`), `sunmi.printer.cut` (params `{"mode":"partial"}`, result `{"ok":true}`); **Status** — `sunmi.printer.getStatus` (permission `sunmi.printer.status`, params `{}`, result `{"paper":"ok","cover":"closed","overheat":false}`) · eventy `sunmi.printer.statusChanged`, `sunmi.printer.jobFinished` · interfejs: provides `printer` v1, features `escpos, tspl, image, cut`
- Sunmi Scanner · `sunmi.scanner` · v2 · Built-in · 2/1 · Active · caps `scanner, barcode`
- **Sunmi: SS2222 USB Scanner** · `sunmi.scanner.ss2222` · v1 · Built-in · 11/3 · Active (częściowo experimental, opt-in **off**) · caps `sunmi.scanner.ss2222` (= pluginId → wiersz ukryty) · keyboard filter: reguła `USB 324F:0113`, filtr **On** (uwaga: w pozostałych makietach filtr jest Off — tu stan lokalny makiety, zgodny z urządzeniem) · ustawienia (oba on): „Disable the scanner between scans" — „HAL disables the scanner and enables it only for trigger / startContinuous. Turn off to keep it reading every barcode in front of it, as it does without HAL; HAL then reports each one as an event."; „Use data mode (no keyboard)" — „HAL switches the scanner to its TTDATA USB mode: it stops typing every code as a keyboard and reads about twice as fast. Turn off to keep the factory keyboard mode. HAL hands the scanner back in keyboard mode when it stops." · permission wspólne `sunmi.scanner.ss2222` · grupa **Scanning** (5): `trigger` („Wait for one barcode until decoded or stopped.", params `{}`, result `{"status":"scanning"}`), `startContinuous`\*, `stop`\*, `getStatus` („Session state, keyboard filter setting (enabled does not prove effective filtering) and whether continuous reading is on.", result `{"state":"SCANNING","available":true,"keyboardFilterEnabled":false,"continuous":true,"usbMode":"data"}`), `getDeviceInfo` („Read SS2222 product, hardware and firmware information.", result `{"model":"SS2222","hardwareVersion":"V3.0.A","firmwareVersion":"2.4.94"}`) · grupa **Configuration** (6): `getConfig` („Read supported symbology switches, good-read beep and volume."), `setConfig`\*, `setSymbology`\*, `setBeep`\*, `setVolume`\* (Experimental), `factoryReset`\* (Super + Experimental) · eventy (3): `onScan`\*, `onStatus`\*, `onError`\*. Pozycje z \* są **zmyślone** (zrzut pokazuje tylko 4 metody i nazwy grup; liczby 11/3 i podział na grupy Scanning/Configuration są realne, rozkład 5+6 i flagi to założenie). Plugin dochodzi do listy: liczniki All 17 · Active 11.
- USB ESC/POS Printer · `usb.printer` · v1 · External `dev.duma.android.hal.bundle.usbprinter` · 1/0 · Active
- [Demo] Alpha (uppercase) · `demo.alpha` · v1 · Built-in · Active
- [Demo] Beta (reverse) · `demo.beta` · v1 · Built-in · Active
- Sunmi Kiosk Mode · `sunmi.kiosk` · v1 · Built-in · 2/0 · **Experimental** (opt-in on) · caps `kiosk`
- Sunmi Network Config · `sunmi.network` · v1 · Built-in · 1/0 · **Experimental · off** · caps `network.config`
- Legacy Serial Printer · `legacy.printer` · v1 · Built-in · 1/0 · **Not connected**
- Sunmi Status Light · `sunmi.statuslight` · v1 · Built-in · 1/0 · **Not connected**
- Sunmi Label Printer · `sunmi.label` · v1 · Built-in · 1/0 · **Not supported**
- Sunmi NFC · `sunmi.nfc` · v1 · Built-in · 1/1 · **Not supported** · `sunmi.nfc.poll`, event `sunmi.nfc.tag`

Liczniki chipów (model sprzed rundy 9): All 17 · Active 11 · Issues 4 · Experimental 2; od rundy 9 zostaje jeden chip „Experimental”, a pozostałe stany to sekcje listy. (Definery `interface.*` — 6 szt. — nie na liście.)

**Interfejsy:** Barcode Scanner `barcodeScanner` v1 · 2 metody · 1/1 · default Sunmi Scanner | Demo `demo` v1 · 3 metody, 1 event · 2/2 · features `uppercase, reverse` · default [Demo] Alpha | Light `light` v1 · 4 metody · **0/1** · features `multiFlash, timeout` (provider Sunmi Status Light — not connected) | Magnetic Card Reader `magneticCardReader` v1 · 4 metody · 2/2 · features `read, write` · providerzy MSR605X i Sunmi Card Reader · default MSR605X (założenie — zrzuty nie pokazują kolejności) | Printer `printer` v1 · 5 metod · 3/5 · features `escpos, tspl, zpl, image, cut` · default Sunmi Printer | Scale `scale` v1 · 2 metody · 1/1 · default Dymo M10.

**Providerzy `printer`** (kolejność): Sunmi Printer `sunmi.printer` Built-in — on, Ready, **Default** · Bluetooth ESC/POS Printer `bt.printer` External — on, Ready · USB ESC/POS Printer `usb.printer` External — **off** · Legacy Serial Printer `legacy.printer` Built-in — on, Not connected · Sunmi Label Printer `sunmi.label` — Not supported. Metody: `printer.printEscPos` (needs escpos, params `{"data":"G0A="}`), `printer.printTspl` (needs tspl), `printer.printZpl` (needs zpl), `printer.printImage` (needs image; params `{"bitmap":"iVBORw0KGgo=","style":{"algorithm":"BINARIZATION","value":200}}`), `printer.cut` (needs cut); permission wspólne `printer`.

**Transporty:** Commands: AIDL (Running, stały), WebSocket (Running, stały), HTTP REST (Running, stały), Android Intent (Running, Switch on). Events: AIDL (Running, stały), WebSocket (Running, Switch on), Android Broadcast (Stopped, Switch off).

**Broadcast events:** `sunmi.card.swiped` ✔ „A card was swiped through the stripe reader." · `sunmi.card.nfcDetected` „An NFC tag entered the field (preview)." · `msr605x.swiped` „A card was swiped through the MSR605X." · `sunmi.printer.statusChanged` „Fired when paper, cover or temperature state changes." · `sunmi.printer.jobFinished` „Fired when a queued print job completes." · `dymo.m10.weightChanged` ✔ „The weight on the scale changed." · `sunmi.scanner.scanned` ✔ „A barcode was scanned."

**Tokeny:**
1. `pos-frontend` (web) · `printer.*`, `barcodeScanner.read`, `magneticCardReader.read` · origin `https://pos.example-shop.com` · user, 2026-11-30 06:15 · expires 2026-12-01 06:15 (in 21 h) · `hal_9…2a468`
2. `Acme Cashier` (android) · `*` · `com.acme.cashier` · cert `3fa91c0b7de4…` · user, 2026-11-29 07:15 · never · `hal_c…12e90`
3. `dev-portal-test` (web) · brak uprawnień · origin `http://localhost:5173` · service key `dev-42`, 2026-11-30 09:05 · expires 2026-11-30 10:15 (in 1 h) · `hal_0…9e8a7`
4. `label-printer-bridge` (service) · `printer.print`, `printer.printEscPos`, `printer.printTspl`, `printer.printZpl`, `printer.printImage`, `printer.cut`, `scale.read`, `light.on` · `dev.duma.labelbridge` · cert `a1b2c3d4e5f6…` · device key, 2026-11-23 09:15 · expires 2026-12-23 09:15 (in 23 days) · `hal_e…5f2d4`

**Device key:** `qJ4Gj521kPUgXJy6BPkMQbNGgPIG5sF8aHIq-DD7Nhc`.

**Prośby o dostęp:** (a) Acme Cashier / `com.acme.cashier`, `printer.print`, `barcodeScanner.read`, `magneticCardReader.read`, 42 s; (b) `pos-frontend` / origin `https://pos.example-shop.com`, `*`, 42 s; (c) `unknown-client` / `com.unknown.app` (niezainstalowany), `scale.read`, 42 s; (d) overlay: `pos-frontend` / origin, `printer.print`, `barcodeScanner.read`, 42 s.

**Needs attention (stan domyślny Overview):** „Keyboard filter is off — MSR605X Card Reader/Writer and 1 more may type into other apps."; „Light has no working provider — Sunmi Status Light is not connected. Apps calling light.* will fail." (overlay i powiadomienia przyznane). **Uwaga (runda 9):** drugi wiersz dotyczy modelu sprzed rundy 9; dziś niepodłączony provider nie trafia do „Needs attention”, a wiersz o interfejsie pojawia się tylko dla wyłączonego providera albo gdy token potrzebuje interfejsu bez providera (6.1).

### 10.2 Makiety — priorytet 1 (rdzeń, porównanie 1:1)

| Plik | Ekran i stan | Odpowiednik „before" |
|---|---|---|
| [`01-overview-running-phone-light.png`](img/proposed/01-overview-running-phone-light.png), [`-phone-dark.png`](img/proposed/01-overview-running-phone-dark.png), [`-pos-light.png`](img/proposed/01-overview-running-pos-light.png) | Overview, running, 2 pozycje attention (starsza wersja) — karta Connect bez wiersza demo, attention z „Light: no provider” | `01-dashboard-running-*` |
| [`02-overview-stopped-phone-light.png`](img/proposed/02-overview-stopped-phone-light.png), [`-phone-dark.png`](img/proposed/02-overview-stopped-phone-dark.png) | Overview, stopped (bez Connect/Summary; attention pusta) (starsza wersja) — dziś wyśrodkowany hero, zob. [`R9-01`](img/round9/R9-01-overview-stopped-phone-dark.png) | `03-dashboard-stopped-*` |
| [`03-overview-setup-needed-phone-light.png`](img/proposed/03-overview-setup-needed-phone-light.png) | Overview, running, attention: notifications off, overlay off, keyboard filter off | `13-security-not-granted-*` |
| [`04-grant-request-app-phone-light.png`](img/proposed/04-grant-request-app-phone-light.png), [`-phone-dark.png`](img/proposed/04-grant-request-app-phone-dark.png), [`-pos-light.png`](img/proposed/04-grant-request-app-pos-light.png) | Dialog zgody (a) na przyciemnionym tle | `25-grant-dialog-package-*` |
| [`05-grant-request-full-access-phone-light.png`](img/proposed/05-grant-request-full-access-phone-light.png), [`-phone-dark.png`](img/proposed/05-grant-request-full-access-phone-dark.png) | Dialog zgody (b) — baner Full access, „Always allow" jako TextButton | `26-grant-dialog-origin-all-permissions-*` |
| [`06-grant-request-unknown-app-phone-light.png`](img/proposed/06-grant-request-unknown-app-phone-light.png) | Dialog zgody (c) — Unknown app | `27-grant-dialog-unknown-package-*` |
| [`07-grant-request-overlay-phone-dark.png`](img/proposed/07-grant-request-overlay-phone-dark.png) | Dialog zgody (d) w ciemnym motywie (dowód spójności overlay) | [`28-grant-overlay-dialog-phone-dark.png`](img/current/28-grant-overlay-dialog-phone-dark.png) |
| [`08-plugins-phone-light.png`](img/proposed/08-plugins-phone-light.png), [`-phone-dark.png`](img/proposed/08-plugins-phone-dark.png), [`-full-phone-light.png`](img/proposed/08-plugins-full-phone-light.png) | Hardware → Plugins, filtr All; `-full` = cała lista (starsza wersja) — chipy All/Active/Issues zastąpione sekcjami, zob. [`R9-04`](img/round9/R9-04-hardware-plugins-phone-dark.png) | `07-plugins-collapsed-*`, `08-plugins-expanded-*` |
| [`09-plugins-detail-pos-light.png`](img/proposed/09-plugins-detail-pos-light.png), [`-pos-dark.png`](img/proposed/09-plugins-detail-pos-dark.png) | Hardware list-detail: lista + Sunmi Printer / Overview (starsza wersja) — lista z chipami All/Active/Issues | [`07-plugins-collapsed-pos-light.png`](img/current/07-plugins-collapsed-pos-light.png), `15-…-pos-light.png` |
| [`10-plugin-overview-printer-phone-light.png`](img/proposed/10-plugin-overview-printer-phone-light.png) | Plugin detail Sunmi Printer, zakładka Overview (3 ustawienia) | [`15-plugin-detail-settings-methods-events-phone-light.png`](img/current/15-plugin-detail-settings-methods-events-phone-light.png) |
| [`10a-plugin-overview-ss2222-phone-light.png`](img/proposed/10a-plugin-overview-ss2222-phone-light.png), [`-phone-dark.png`](img/proposed/10a-plugin-overview-ss2222-phone-dark.png), [`-pos-light.png`](img/proposed/10a-plugin-overview-ss2222-pos-light.png) | Plugin detail SS2222, Overview: nagłówek „Sunmi: SS2222 USB Scanner", `sunmi.scanner.ss2222 · v1 · Built-in`, etykieta Active; Settings (2 przełączniki on, pełne długie opisy); karta Keyboard filter w stanie **On** (zwinięta, `USB 324F:0113`); wiersz „Experimental methods" off („2 methods that may change or fail."), bez banera; About bez Capabilities. `pos` = list-detail z SS2222 zaznaczonym na liście | [`device/14-plugin-detail-settings.png`](img/device/14-plugin-detail-settings.png) |
| [`10b-plugin-methods-ss2222-phone-light.png`](img/proposed/10b-plugin-methods-ss2222-phone-light.png) | SS2222, Methods: „Permission for all methods" `sunmi.scanner.ss2222`; chipy grup „All 11 / Scanning 5 / Configuration 6" (All wybrany); pole „Filter methods"; sticky „Scanning"; karty z nazwami względnymi; `getStatus` rozwinięta (Method — pełna nazwa, Result pretty-print 7 linii), reszta zwinięta; widoczny początek grupy „Configuration" | [`device/14b-plugin-detail-settings-scrolled.png`](img/device/14b-plugin-detail-settings-scrolled.png) |
| [`10c-plugin-interfaces-phone-light.png`](img/proposed/10c-plugin-interfaces-phone-light.png) | Sunmi Printer, zakładka Interfaces: sekcja Provides (`printer`, features, „Supports 4 of 5 methods", „Not supported: printer.printZpl (needs zpl)") + sekcja Defines z jednym przykładem „Contract ignored" (`scale` — „scale is already defined by Dymo M10 Postal Scale.") — przykład zmyślony, tylko dla pokazania stanu | — |
| [`11-plugin-methods-printer-phone-light.png`](img/proposed/11-plugin-methods-printer-phone-light.png), [`-phone-dark.png`](img/proposed/11-plugin-methods-printer-phone-dark.png) | Zakładka Methods: `print` zwinięta, `printEscPos` rozwinięta (Super, Permission, Parameters, Result), reszta zwinięta | `15-…-full-phone-*` |
| [`12-plugin-overview-keyboard-filter-phone-light.png`](img/proposed/12-plugin-overview-keyboard-filter-phone-light.png) | MSR605X, Overview: karta Keyboard filter Off | `16-plugin-detail-keyboard-filter-external-*` |
| [`13-interfaces-phone-light.png`](img/proposed/13-interfaces-phone-light.png) | Hardware → Interfaces (Light z „No provider" na górze) (starsza wersja) — dziś sekcje Available / Unavailable, zob. [`R9-05`](img/round9/R9-05-hardware-interfaces-phone-dark.png) | [`09-interfaces-phone-light.png`](img/current/09-interfaces-phone-light.png) |
| [`14-interface-providers-printer-phone-light.png`](img/proposed/14-interface-providers-printer-phone-light.png), [`-phone-dark.png`](img/proposed/14-interface-providers-printer-phone-dark.png), [`-pos-light.png`](img/proposed/14-interface-providers-printer-pos-light.png) | Interface detail Printer, zakładka Providers (5 providerów; pos = list-detail) | `22-interface-detail-printer-implementors-*` |
| [`15-tokens-phone-light.png`](img/proposed/15-tokens-phone-light.png), [`-phone-dark.png`](img/proposed/15-tokens-phone-dark.png) | Access → Tokens, 4 tokeny (starsza wersja) — zakładki Tokens \| Sign-in, dziś Tokens \| Requests + „Access policies”, zob. [`R9-06`](img/round9/R9-06-access-tokens-tablet-dark.png) | `11-tokens-list-*` |
| [`16-token-detail-full-access-phone-light.png`](img/proposed/16-token-detail-full-access-phone-light.png) | Token detail Acme Cashier (`*`) | `11-tokens-list-*` |
| [`17-tokens-detail-pos-light.png`](img/proposed/17-tokens-detail-pos-light.png) | Access list-detail: lista + label-printer-bridge (8 uprawnień) (starsza wersja) — zakładki Tokens \| Sign-in | — |
| [`18-revoke-dialog-phone-light.png`](img/proposed/18-revoke-dialog-phone-light.png), [`-phone-dark.png`](img/proposed/18-revoke-dialog-phone-dark.png) | Dialog revoke dla pos-frontend nad listą | `12-tokens-revoke-dialog-*` |
| [`19-connections-phone-light.png`](img/proposed/19-connections-phone-light.png), [`-phone-dark.png`](img/proposed/19-connections-phone-dark.png), [`-pos-light.png`](img/proposed/19-connections-pos-light.png) | Connections, stan z danych (starsza wersja) — z sekcją Development, Server settings i web demo oraz wierszem HTTP REST z chevronem; dziś te elementy są poza Connections | `05-transports-*` |
| [`20-broadcast-events-phone-light.png`](img/proposed/20-broadcast-events-phone-light.png) | Broadcast events, główny Switch **off**, 3 zaznaczone (wyszarzone) | `06-broadcasts-*` |
| [`21-signin-key-hidden-phone-light.png`](img/proposed/21-signin-key-hidden-phone-light.png) | Access → Sign-in: super on, device key on, klucz zamaskowany (starsza wersja) — ekran jest dziś grupą Settings → Security, zob. [`R9-08`](img/round9/R9-08-settings-security-tablet-dark.png) | `14-security-granted-*` |
| [`22-onboarding-phone-light.png`](img/proposed/22-onboarding-phone-light.png), [`-phone-dark.png`](img/proposed/22-onboarding-phone-dark.png), [`-pos-light.png`](img/proposed/22-onboarding-pos-light.png) | Onboarding: nic nie przyznane, 3 wiersze | (dziś brak — wyrzucenie do ustawień) |
| [`23-settings-phone-light.png`](img/proposed/23-settings-phone-light.png) | Settings: notifications Allowed, overlay [Allow], keyboard filter [Turn on], About z DEV (starsza wersja) — płaski Settings; dziś hub pięciu grup, zob. [`R9-07`](img/round9/R9-07-settings-hub-phone-dark.png) | `13-…`, `04-drawer-open-*` |

### 10.2a Makiety koncepcji A — **aktualne wersje** Overview, Hardware i Providers

Katalog [`img/v2/`](img/v2/) (nazwy bez zmian). Zastępują jako obowiązujące: `01-overview-running-*` (Overview), `13-interfaces-phone-light` i `09-…-pos` w części dotyczącej interfejsów (Hardware), `14-interface-providers-printer-*` (Providers). Od rundy 9 część z nich też jest starsza (zob. „(starsza wersja)” w tabeli); najnowsze ekrany są w [`img/round9/`](img/round9/) i [`img/device-impl/`](img/device-impl/). Starsze pliki w [`img/proposed/`](img/proposed/) zostają jako historia; ich opisy w tabeli wyżej dotyczą wersji sprzed koncepcji A (m.in. „Fix" i „No provider for \"light\"" są nieaktualne).

| Plik | Ekran i stan | Zastępuje |
|---|---|---|
| [`V2A-01-overview-phone-light.png`](img/v2/V2A-01-overview-phone-light.png) | Overview compact: attention z chevronami (2 wiersze), Summary z 4 wierszami (starsza wersja) — attention z „Light: no provider”, karta Connect bez wiersza demo | [`01-overview-running-phone-light.png`](img/proposed/01-overview-running-phone-light.png) |
| [`V2A-02-overview-flex3-light.png`](img/v2/V2A-02-overview-flex3-light.png) | Overview w 3 kolumnach (1506×847dp), status i Stop w app barze, kolumna Interfaces z ikonami (starsza wersja) — jw.; układ 3 kolumn bez zmian | [`01-overview-running-pos-light.png`](img/proposed/01-overview-running-pos-light.png) |
| [`V2A-05-overview-flex3-dark.png`](img/v2/V2A-05-overview-flex3-dark.png) | jak wyżej, motyw ciemny (starsza wersja) — jw. | [`01-overview-running-phone-dark.png`](img/proposed/01-overview-running-phone-dark.png) (częściowo) |
| [`V2A-03-hardware-interfaces-flex3-light.png`](img/v2/V2A-03-hardware-interfaces-flex3-light.png) | Hardware list-detail: zakładki „Plugins 17 \| Interfaces 6", lista z ikonami urządzeń, Printer / Providers (starsza wersja) — lista interfejsów bez sekcji Available / Unavailable | [`14-interface-providers-printer-pos-light.png`](img/proposed/14-interface-providers-printer-pos-light.png) |
| [`V2A-04-interface-providers-phone-light.png`](img/v2/V2A-04-interface-providers-phone-light.png) | Providers: ikona w tytule, szablon „Apps that use Printer…", „Preferred order", strzałki w kolumnie | [`14-interface-providers-printer-phone-light.png`](img/proposed/14-interface-providers-printer-phone-light.png) |

Specyfikacja tych makiet (drzewa, wireframe'y): [`koncepcje-v2.md`](koncepcje-v2.md), sekcje 0 i „Koncepcja A".

### 10.3 Priorytet 2 (stany i warianty)

| Plik | Ekran i stan | „Before" |
|---|---|---|
| [`24-service-stopped-hardware-phone-light.png`](img/proposed/24-service-stopped-hardware-phone-light.png) | Hardware przy zatrzymanym serwisie (`ServiceStoppedState`) | `03b-transports-service-not-running-*` |
| [`25-tokens-empty-phone-light.png`](img/proposed/25-tokens-empty-phone-light.png) | Tokens — pusto | `10-tokens-empty-*` |
| [`26-overview-starting-phone-light.png`](img/proposed/26-overview-starting-phone-light.png) | Overview — Starting (progress, przycisk disabled) | — |
| [`27-overview-lan-phone-light.png`](img/proposed/27-overview-lan-phone-light.png) | Overview — LAN: baner „Reachable from the network" + adresy (starsza wersja) — bez wiersza demo; link LAN prowadzi dziś do Settings → For developers | `02-dashboard-running-lan-*` |
| [`28-plugin-experimental-phone-light.png`](img/proposed/28-plugin-experimental-phone-light.png) | Sunmi Kiosk Mode: baner Experimental, Switch on; | `17-plugin-detail-experimental-plugin-*` |
| [`29-plugin-partial-experimental-phone-light.png`](img/proposed/29-plugin-partial-experimental-phone-light.png) | Sunmi Card Reader, Overview: keyboard filter + wiersz „Experimental methods" (off), **bez banera** | `18-plugin-detail-experimental-methods-collapsed-*` |
| [`30-plugin-unsupported-phone-light.png`](img/proposed/30-plugin-unsupported-phone-light.png), [`-phone-dark.png`](img/proposed/30-plugin-unsupported-phone-dark.png) | Sunmi NFC: baner Not supported | `19-plugin-detail-unsupported-*` |
| [`31-plugin-not-available-phone-light.png`](img/proposed/31-plugin-not-available-phone-light.png) | Plugin detail — błąd | `21-*`, `21b-*` |
| [`32-interface-methods-printer-phone-light.png`](img/proposed/32-interface-methods-printer-phone-light.png) | Interface Printer, Methods: `printImage` rozwinięta, etykiety „Needs: …" | `22-…-full-*`, `20-plugin-detail-interface-definer-*` |
| [`33-broadcast-events-on-phone-light.png`](img/proposed/33-broadcast-events-on-phone-light.png) | Broadcast events, główny Switch on | `06-broadcasts-*` |
| [`34-server-settings-phone-light.png`](img/proposed/34-server-settings-phone-light.png) | Server settings (DEV): custom port zaznaczony, pole z błędem „Enter a number from 1 to 65535", LAN zaznaczony + baner (starsza wersja) — ekran bez zmian, ale dziś w Settings → For developers (nie w Connections) | `01-dashboard-running-full-*` |
| [`35-signin-key-shown-phone-light.png`](img/proposed/35-signin-key-shown-phone-light.png) | Sign-in: klucz odsłonięty (starsza wersja) — dziś Settings → Security | `14-security-granted-*` |
| [`36-signin-off-phone-light.png`](img/proposed/36-signin-off-phone-light.png) | Sign-in: oba wyłączone (starsza wersja) — dziś Settings → Security | `13-security-not-granted-*` |
| [`37-stop-dialog-phone-light.png`](img/proposed/37-stop-dialog-phone-light.png) | Dialog Stop nad Overview | — |
| [`38-http-endpoints-sheet-phone-light.png`](img/proposed/38-http-endpoints-sheet-phone-light.png) | Bottom sheet HTTP endpoints (starsza wersja) — arkusz usunięty w rundzie 9 | `01-dashboard-running-full-*` |
| [`39-plugins-filter-issues-phone-light.png`](img/proposed/39-plugins-filter-issues-phone-light.png) | Plugins, filtr Issues (4) (starsza wersja) — chip Issues usunięty w rundzie 9 | `08-plugins-expanded-*` |
| [`40-plugin-methods-pos-light.png`](img/proposed/40-plugin-methods-pos-light.png) | List-detail: lista + Sunmi Printer / Methods (jedna rozwinięta) | [`15-…-full-pos-light.png`](img/current/15-plugin-detail-settings-methods-events-full-pos-light.png) |
| [`41-overview-fontscale-phone-light.png`](img/proposed/41-overview-fontscale-phone-light.png) | Overview przy `fontScale = 1.3` (dowód skalowania) | — |
| `42-notifications-phone-light.png` | (opcjonalnie) statyczna makieta dwóch powiadomień jako composable imitujące szablon systemowy — tylko poglądowo | — |

### 10.4 Priorytet 3 — propozycje (B), tylko jeśli właściciel zaakceptuje

| Plik | Propozycja |
|---|---|
| `50-method-tester-phone-light.png` | **Try it** w `MethodCard`: edytowalne parametry (`OutlinedTextField` mono), `Button("Run")`, wynik w `CodeBlock`; tylko DEV; wymaga wewnętrznego wywołania z pominięciem tokenu |
| `51-activity-log-phone-light.png` | **Activity**: log ostatnich wywołań/próśb (klient, metoda, wynik, czas) — `LazyColumn` + `FilterChip`; wymaga backendu |
| `52-revoke-all-dialog-phone-light.png` | **Revoke all** (akcja w menu `more_vert` na Tokens) + grupowanie tokenów po kliencie |
| `53-plugins-search-phone-light.png` | `SearchBar`/`DockedSearchBar` (expanded) dla pluginów i metod — sensowne od ~20 pluginów |
| `54-device-key-rotate-dialog-phone-light.png` | **Regenerate device key** z potwierdzeniem |
| — | Drag-and-drop providerów (`drag_handle`) jako dodatek do strzałek |
| — | Powiadomienie „Request expired" + lista nieodebranych próśb |
| — | Wydłużenie limitu 60 s przy aktywnych usługach dostępności; przycisk „More time" |
| — | QR z adresem (LAN) na Overview do szybkiego podłączenia urządzenia testowego |
| — | Lista aktywnych sesji WebSocket w Connections |

### 10.5 Wskazówki do budowy makiet

- Każdy ekran = stateless `XScreen(state)`; cała rama (`NavigationSuiteScaffold` z wybraną destynacją) jest częścią makiety — dla `phone` `NavigationBar`, dla `pos` `NavigationRail` z kaflem marki i `DevBadge` w nagłówku.
- Wymusić typ nawigacji jawnie (`layoutType = NavigationSuiteType.NavigationBar / NavigationRail`), bo w Robolectric `currentWindowAdaptiveInfo()` bywa niemiarodajne; analogicznie list-detail na `pos` złożyć jawnie z `Row(listPane 360dp, detailPane weight 1f)`, jeśli `ListDetailPaneScaffold` nie wykryje szerokości.
- Dialogi (`04–07`, `18`, `37`) renderować jako `Box(scrim 32%) { Surface(...) }` nad odpowiednim ekranem (grant: nad jednolitym tłem `#000` 60% jak w obecnych zrzutach), nie przez `Dialog()` — Roborazzi nie łapie osobnych okien bez dodatkowej konfiguracji.
- Ikona „Acme Cashier": placeholder — kółko `tertiaryContainer` z literą „A" (w produkcji ikona z `PackageManager`).
- Kolory wziąć z tabel 5.1 (wartości ≈ wystarczą dla makiet); `StatusLabel`, `Banner`, `CodeBlock`, `DevBadge` zbudować raz w `ui/components`.
- Odchylenia przyjęte przy budowie makiet (**zaakceptowane**): `NavigationBar`/`NavigationRail` użyte bezpośrednio z progiem 840dp (w produkcji `NavigationSuiteScaffold`); list-detail jako `Row(360dp | detail)`; dialogi i bottom sheet jako scrim + `Surface`; `CodeBlock` z zawijaniem (wpisane do 5.7, pod warunkiem pretty-printu); kompaktowe wiersze label/value w Token detail; `Revoke access` w nagłówku panelu na `pos`. **Niezaakceptowane**: brak makiety zakładki Interfaces pluginu z „Contract ignored” — dodana jako [`10c`](img/proposed/10c-plugin-interfaces-phone-light.png).
- Brak paska statusu, jak w obecnych zrzutach; nie dodawać sztucznego.


---

## Historia zmian

| Runda | Co się zmieniło |
|---|---|
| 0 | Pierwsza wersja: audyt, IA z 4 destynacjami, system wizualny, specyfikacja ekranów, plan migracji, lista makiet. |
| 1 | Poprawione uzasadnienie kolejności akcji w dialogu zgody (zasada najmniejszych uprawnień, nie wzorzec Androida). Usunięta teza o wersjach Androida na Sunmi. Decyzja kolorystyczna: TonalSpot + nadpisane role `primary*` (`#4C5CF5`). Weryfikacja 2.5/2.6 i 6.3/6.4/6.6 z kodem `PluginDetailActivity` i `InterfaceDetailActivity` (m.in. „Contract ignored", dwie osie stanu providera, `ProviderRef.isDefault`). Katalog makiet `img/proposed/`. |
| 2 | Przegląd 60 makiet (lista poprawek do makiet). Nowa sekcja 2.11 z obserwacjami z FLEX 3. Insety/taskbar Sunmi podniesione do P1. `CodeBlock` zawija i pretty-printuje. Methods: chipy grup, filtr od 10 metod, nazwy względne. Karta filtra klawiatury w stanie On. `*` w dialogu zgody w tonie Warning. Poprawna lista endpointów HTTP. Plugin SS2222 w fake danych (17 pluginów), makiety `10a`/`10b`/`10c`, rendery `flex3`. |
| 3 | Bez zmian w tym pliku. Trzy alternatywne podejścia w [`alternatywy.md`](alternatywy.md) (Settings, Devices, Control room); rekomendacja: zostać przy propozycji głównej i przenieść trzy elementy. |
| 4 | Bez zmian w tym pliku. Dwie koncepcje v2 w [`koncepcje-v2.md`](koncepcje-v2.md); decyzja właściciela: „Needs attention" = same chevrony. |
| 5 | Właściciel wybrał koncepcję A. Wprowadzone tutaj (oznaczenia **[v2/A]**): wiersze attention jako linki z tabelą celów; Overview w 3 kolumnach od 1200dp; status i Stop w app barze od 840dp; nazwy i ikony urządzeń dla interfejsów; język zadania na ekranie providerów („Preferred order"); liczniki w etykietach zakładek; stan w każdym wierszu Summary, Connections i Device setup; nowe stringi; sekcja 10.2a z makietami V2A jako aktualnymi. **Otwarte:** tabela czasowników („Used for printing") — 6.6. Kolejne propozycje: [`usprawnienia.md`](usprawnienia.md). |
| 6 | Bez zmian w treści specyfikacji. Decyzje właściciela do [`usprawnienia.md`](usprawnienia.md) (tam pełna specyfikacja, makiety `I-01…I-08` i kolejność wdrożenia): **przyjęte** — raport diagnostyczny (#1), „Stopped unexpectedly" (#2), języki dialogu zgody i powiadomień: EN, PL, DE, ES, FR, PT (#3), gęstość dotykowa (#5), fokus klawiatury i skaner + Enter (#6), stan aplikacji-pluginów (#7), kafel Quick Settings i skróty (#8; kafel przede wszystkim uruchamia zatrzymany serwis), dialog zgody zawsze na ekranie operatora (#10), historia próśb o dostęp (#11), widżet ekranu głównego w Jetpack Glance (#13, nowy). **Oczekuje:** stan „Restricted" dla zablokowanych ustawień (#4). **Opcjonalne:** „Copy as curl/JS" (#9). **Odłożone:** test urządzenia z panelu (#12). Przyjęte pozycje zmieniają założenia tej specyfikacji w trzech miejscach, do naniesienia przy implementacji: 6.1 (stan Stopped ma wariant „unexpectedly"), 6.7 (trzecia zakładka „Requests" w Access), 7.1 (teksty powiadomień w 6 językach). |
| 7 | Bez zmian w treści specyfikacji. W [`usprawnienia.md`](usprawnienia.md): **przyjęte** — autostart po aktualizacji aplikacji (`MY_PACKAGE_REPLACED`), stan „Restricted" (#4, przyrost 1), widżet 1×1 (ikona z plakietką stanu), krótki tekst awarii „Crashed · Tap to start". Dodana analiza force stop (da się załagodzić wszystko poza force stop; ten przypadek akceptujemy, z opcjonalnym wskaźnikiem wieku informacji) oraz sekcja **„Spike techniczny przed wdrożeniem"** — 25 niezweryfikowanych założeń z tego pliku, `fable-v2.md` i [`usprawnienia.md`](usprawnienia.md), jako przyrost 0 przed wdrożeniem. Z tego pliku do spike'a trafiły m.in.: `ComposeView` w oknie overlay (7.3), insety taskbara Sunmi (5.4), biblioteki adaptacyjne na `minSdk 24` (6, 8), polling statyków (8), `activity-alias` (9), powiadomienie z odliczaniem (7.1). |
| 8 | Runda 9 (poprawki po testach na urządzeniach, [`runda-9.md`](runda-9.md)); sekcje 6.x pozostawały w wersji sprzed rundy 9 (runda 9 miała pierwszeństwo) do synchronizacji opisanej w wierszu 9. Decyzje właściciela: stan zatrzymany jako wyśrodkowany hero (wariant A); Hardware w sekcjach wg dostępności i nowy model ważności Problem / Stan / Nie dotyczy (brak sprzętu nie jest problemem, brak providera jest neutralny); Access z dwiema zakładkami (Tokeny, Prośby), super uprawnienia i device key w Settings → Bezpieczeństwo; arkusz „HTTP endpoints” usunięty, w „Dla programistów” link „Dokumentacja API”; Settings jako hub z 5 grupami; „Wypróbuj w demo” w karcie „Połącz” na Overview plus skrót aplikacji w każdym buildzie; Server settings zostaje osobnym ekranem (wariant z dialogiem odrzucony). **Usunięcie starego UI:** Compose `MainActivity` jest launcherem we wszystkich wariantach przez `activity-alias` `.service.DashboardActivity`; dialog zgody jest w Compose wszędzie, a stary AlertDialog zostaje wyłącznie jako automatyczny fallback runtime dla okna overlay. Wdrożenie w PR #29, wyniki testów na urządzeniach w [`usprawnienia.md`](usprawnienia.md) („Wyniki spike'a”). |
| 9 | **Synchronizacja z wdrożeniem (stan po PR #29).** Sekcje 4 i 6 przepisane do stanu po rundzie 9 i do kodu (`service/hal-service/.../ui/**`, `surface/`, `auth/`), zamiast adnotacji „6.x pozostają w wersji sprzed rundy 9”. **4.1–4.4:** destynacje (Access = Tokens \| Requests, Connections bez serwera i demo), mapowanie stare → nowe, drzewo ekranów (hub Settings z 5 grupami, brak arkusza HTTP), przepływy. **5.1:** statusy Warning / Error / Neutral wg modelu Problem / Stan / Nie dotyczy. **6.1** Overview: wyśrodkowany hero dla stanów Stopped / Starting / Failed / Stopped unexpectedly, tabela „Needs attention” tylko z realnymi problemami, wiersz „Try it in the demo” w karcie Connect i skrót „Open demo”. **6.2** Connections: wiersz HTTP REST z akcją kopiowania, arkusz „HTTP endpoints” usunięty; Server settings (6.2.2) jako osobny ekran w Settings → For developers. **6.3 / 6.5** Hardware: model ważności Problem / Stan / Nie dotyczy; pluginy w sekcjach „Needs attention / Working / Can be connected / Not for this device” (ostatnia zwinięta) i jeden chip „Experimental”; interfejsy „Available / Unavailable on this device”; brak chipa „Problemy”. **6.4 / 6.6:** banery i etykiety „Not supported” neutralne, „Contract ignored” jako Problem, stan aplikacji-pluginu w About, fallback karty filtra klawiatury, brak snackbara Undo przy zmianie kolejności providerów. **6.7:** Access = zakładki Tokens i Requests + wiersz „Access policies”. **6.8:** Sign-in przeniesione do Settings → Security. **6.9:** Settings jako hub 5 grup (Server settings tylko DEV i jako osobny ekran). **9:** adnotacje o zrealizowanym planie; usunięty stary UI, `MainActivity` osiągane przez `activity-alias` `.service.DashboardActivity`, brak pozycji „Try new UI”. **10:** makiety pokazujące układ sprzed rundy 9 oznaczone „(starsza wersja)”. Zaktualizowane też [`keyboard-filter.md`](../spec/keyboard-filter.md) i wzmianki o usuniętych Activity w `docs/spec`. |
