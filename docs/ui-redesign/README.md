# Propozycja redesignu interfejsu HAL Service (Material 3)

Ten katalog zawiera przegląd obecnego interfejsu aplikacji HAL Service (Android) i propozycję jego przeprojektowania w Material 3 / Jetpack Compose. **Ten PR nie zmienia kodu aplikacji**: zawiera wyłącznie dokumentację i obrazy. Ma posłużyć do decyzji, czy i w jakim zakresie wdrażać zmiany.

## Status

- **Projekt zaakceptowany.** Koncepcja A („Main v2”) wybrana, runda 9 (poprawki po testach na urządzeniach) rozstrzygnięta: zob. [`runda-9.md`](runda-9.md) i sekcja „Runda 9” poniżej.
- **Wdrożenie:** w PR #29 (gałąź `feature/ui-compose`, ułożony na tym PR). Ten PR nadal zawiera wyłącznie dokumentację.
- **Przetestowane na trzech urządzeniach Sunmi:** FLEX 3, L3 (telefon) i CPad (OrderPAD 3). Wyniki weryfikacji założeń technicznych: sekcja „Wyniki spike'a” w [`usprawnienia.md`](usprawnienia.md); zrzuty: sekcja „Na urządzeniach”.
- **Stary UI (Views) został usunięty.** Launcherem we wszystkich wariantach jest Compose `MainActivity` (przez `activity-alias` o starej nazwie `.service.DashboardActivity`, więc skróty na terminalach działają). Dialog zgody jest w Compose wszędzie; stary AlertDialog zostaje wyłącznie jako automatyczny fallback runtime dla okna overlay.
- Obrazy „Przed” w galeriach poniżej pokazują UI sprzed redesignu, którego już nie ma w aplikacji. Makiety zastąpione decyzjami rundy 9 są oznaczone jako nieaktualne.

**Dlaczego.** Obecny UI to programowo budowane widoki (Views) w motywie Material 2 (`Theme.MaterialComponents`) z paletą z szablonu Android Studio (fiolet `#6200EE`, teal `#03DAC5`), niezwiązaną z indygo marki. Kolory statusów są zahardkodowane (zielony, czerwony, szary z alfą 50%), więc w ciemnym motywie część tekstów ma kontrast poniżej 3:1, a stan bywa przekazywany wyłącznie kolorem. Nawigacja to modalna szuflada z siedmioma pozycjami bez ikon, ekrany nie adaptują się do szerokich terminali POS (na 1280dp przyciski mają ok. 600dp), a unieważnienie tokenu jest możliwe tylko gestem swipe. Dialog zgody, czyli najczęstsza interakcja człowieka z aplikacją, ma dwie niespójne wersje (overlay zawsze w jasnym motywie frameworka, Activity w motywie aplikacji), a „Deny” potrafi wypaść między dwiema opcjami zgody.

**Decyzje.** Właściciel wybrał **koncepcję A („Main v2”)**; jest ona częścią [specyfikacji](specyfikacja.md) (zmiany oznaczone **[v2/A]**) i makiety V2A są w tym README aktualną propozycją. Rozstrzygnięte do tej pory: zakładki zostają (jedna długa lista jako ekran startowy odrzucona), wiersze „Needs attention” to same linki ze strzałką (chevron) bez przycisków akcji, a długiej listy w stylu S1 nie wprowadzamy. Otwarte pozostaje m.in. pytanie, czy tabela czasowników („Used for printing”…) ma nadpisywać ogólny szablon tekstu na ekranie providerów (sekcja 6.6).

**Co zawiera PR.**

| Plik / katalog | Zawartość |
|---|---|
| [`README.md`](README.md) | ten dokument: streszczenie, galeria „przed i po”, założenia do potwierdzenia, plan migracji |
| [`specyfikacja.md`](specyfikacja.md) | pełna specyfikacja (audyt, architektura informacji, system wizualny, specyfikacja ekranów, plan migracji, lista makiet) |
| [`img/current/`](img/current/INDEX.md) | 94 zrzuty obecnego UI (Roborazzi, fałszywe dane) |
| [`img/proposed/`](img/proposed/) | 69 makiet proponowanego UI |
| [`img/v2/`](img/v2/) | makiety koncepcji A (aktualne) i B |
| [`img/spikes/`](img/spikes/) | makiety trzech alternatywnych podejść |
| [`img/device/`](img/device/INDEX.md) | zrzuty z prawdziwego Sunmi FLEX 3 |
| [`koncepcje-v2.md`](koncepcje-v2.md), [`alternatywy.md`](alternatywy.md) | opis koncepcji v2 oraz alternatywnych podejść |
| [`runda-9.md`](runda-9.md), [`img/round9/`](img/round9/) | runda 9: poprawki po testach na urządzeniach (decyzje właściciela, 18 makiet) |
| [`img/device-impl/`](img/device-impl/) | zrzuty wdrożonej aplikacji z urządzeń Sunmi |

## Jak powstał przegląd

Przegląd wykonano wspólnie z modelem projektowym (Claude Fable) w roli recenzenta UX/UI, na podstawie briefu produktu, kodu aplikacji i trzech źródeł obrazów:

1. **Zrzuty obecnego UI** wyrenderowane w Robolectric/Roborazzi na fałszywych danych (telefon 411×891dp i POS 1280×800dp, motyw jasny i ciemny; 31 ekranów i stanów). Nie zawierają paska statusu ani insetów systemowych.
2. **Zrzuty z prawdziwego urządzenia**: Sunmi FLEX 3 (Android 13, 1920×1080 px, ok. 1506×847dp), z realnymi pluginami i danymi. Ujawniły problemy niewidoczne w symulacji, np. taskbar Sunmi zasłaniający dół treści i realne identyfikatory dłuższe niż w fałszywych danych.
3. **Makiety proponowanego UI** zbudowane jako ekrany Compose Material 3 i wyrenderowane na JVM na tych samych fałszywych danych co obecne zrzuty, więc porównanie jest 1:1. Makiety nie są kodem produkcyjnym.

Priorytety w audycie: **P1** blokuje zadanie lub jest błędem dostępności/bezpieczeństwa, **P2** wyraźnie utrudnia, **P3** to kosmetyka. Heksy kolorów oznaczone „≈” w specyfikacji są przybliżone i przy wdrożeniu trzeba je wygenerować narzędziem (Material Theme Builder lub `material-color-utilities`).

## Najważniejsze zmiany

1. **Cztery destynacje zamiast siedmiu sekcji szuflady**: Overview, Hardware, Connections, Access w `NavigationSuiteScaffold` (bottom bar na telefonie, rail na szerokich ekranach). Settings jako akcja w top app barze, od rundy 9 hub z pięcioma grupami.
2. **Overview odpowiada na „czy działa i co wymaga uwagi”**: jedna karta statusu z jednym przyciskiem zależnym od stanu, adresy z kopiowaniem, lista „Needs attention” (od rundy 9 tylko realne problemy). Po zatrzymaniu serwisu ekran to wyśrodkowany hero z przyciskiem „Uruchom serwis” (runda 9, wariant A).
3. **Dialog zgody jako jeden komponent Compose** dla overlay i Activity: czytelna tożsamość klienta, ostrzeżenie dla `*`, pasek upływu czasu, kolejność „Allow for today → Always allow → Don't allow” (najwęższa zgoda pierwsza), odmowa zawsze ostatnia.
4. **Statusy jako role semantyczne** (`ok / warning / error / neutral`): tonal container, ikona i tekst, bez rozróżniania samym kolorem i alfą.
5. **Motyw M3 z seeda marki `#4C5CF5`**, light i dark z jednego źródła, dynamic color wyłączony.
6. **List-detail na szerokich ekranach** (POS, FLEX 3): lista po lewej, szczegóły po prawej, max-width treści 840dp.
7. **Szczegóły pluginu i interfejsu w zakładkach** (od rundy 9 listy w sekcjach wg dostępności, bez „problemów” dla braku sprzętu): to, co się konfiguruje (Overview, Providers), jest pierwsze; dokumentacja API to zwijane karty metod.
8. **Tokeny z jawną akcją Revoke** (Access ma dwie zakładki: Tokeny i Prośby); swipe tylko jako skrót, dialog opisuje skutek, `*` to „Full access”.
9. **Onboarding uprawnień** zamiast wyrzucania do ustawień systemowych: kroki z wyjaśnieniem, po co, do pominięcia, dostępne później w Settings.
10. **Powiadomienia**: monochromatyczny znak marki, przejście do aplikacji, akcja Stop; powiadomienie o prośbie z odliczaniem oraz akcjami Review i Deny.

Dodatkowo: `Snackbar` zamiast `Toast`, wszystkie stringi w zasobach z `plurals` (koniec z „1 methods”), edge-to-edge, device key domyślnie zamaskowany, oznaczenie wariantu DEV w UI.

## Nowa architektura informacji

| Stara sekcja | Nowe miejsce |
|---|---|
| Dashboard: status, Start/Stop, adresy | Overview (karta statusu, karta Endpoints) |
| Dashboard: lista REST | Connections → wiersz „HTTP REST” z kopiowaniem adresu; arkusz „HTTP endpoints” usunięty (runda 9), w Settings → Dla programistów link „Dokumentacja API” |
| Dashboard: Server (development) | Settings → Dla programistów (DEV) → Server settings (osobny ekran; wariant z dialogiem odrzucony) |
| Transports, Broadcasts | Connections (sekcje Commands / Events) → Broadcast events |
| Plugins, Interfaces | Hardware (zakładki Plugins \| Interfaces) → szczegóły |
| Tokens, Requests | Access → zakładki Tokeny \| Prośby |
| Security: Super Permissions, Device Key | Settings → Bezpieczeństwo (runda 9; zakładka Sign-in w Access znika) |
| Security: uprawnienia Androida (overlay, powiadomienia) | Settings → Device setup, skrót w „Needs attention”, onboarding |
| Drawer: Open Web Demo, wersja | Overview → karta „Połącz” → „Wypróbuj w demo” (także poza DEV) i skrót aplikacji „Otwórz demo”; wersja w Settings → O aplikacji |

Starsze wersje tej tabeli (Access z trzema zakładkami, arkusz endpointów, demo w Settings) zastępuje runda 9. Cztery cele mieszczą się w dolnym pasku z etykietami na 360dp i odpowiadają czterem pytaniom użytkownika: czy działa, jaki sprzęt jest obsługiwany, którędy łączą się klienci i kto ma dostęp. Pełne drzewo ekranów i przepływy najważniejszych zadań są w sekcjach 4.3 i 4.4 [specyfikacji](specyfikacja.md).

## System wizualny

**Kolor.** Schemat powstaje z seeda `#4C5CF5` stylem **TonalSpot** (`material-kolor`), ale role `primary*` są nadpisane dokładnymi wartościami marki. Sam TonalSpot obcina chromę primary i daje szaro-fioletowe indygo, a style `Fidelity`/`Content` dają zbyt nasycone kontenery, które kłócą się z kolorami statusów. **Dynamic color jest wyłączony**: marka ma być rozpoznawalna niezależnie od tapety, dialog zgody powinien wyglądać zawsze tak samo (rozpoznawalność to element bezpieczeństwa), testy screenshotowe są stabilne, a na Androidzie poniżej 12 dynamic color i tak nie istnieje. **Statusy** (`ok`, `warning`, `error`, `neutral`) to semantyczne role w light i dark, zawsze z ikoną i tekstem. Chip DEV używa żółci marki. Typografia, kształty, siatka i komponenty wspólne są opisane w sekcji 5 specyfikacji.

<table>
<tr><th>Light</th><th>Dark</th><th>Statusy i etykiety (dark)</th></tr>
<tr>
<td align="center"><img src="img/proposed/01-overview-running-phone-light.png" width="240"></td>
<td align="center"><img src="img/proposed/01-overview-running-phone-dark.png" width="240"></td>
<td align="center"><img src="img/proposed/08-plugins-phone-dark.png" width="240"></td>
</tr>
</table>

## Przed i po

Po lewej UI sprzed redesignu (zrzuty z Roborazzi lub z urządzenia; ten UI został już usunięty z aplikacji), po prawej propozycja. Wszystkie obrazy to małe podglądy; po kliknięciu otwiera się pełny rozmiar.

### Overview (dawniej Dashboard)

Jedna karta statusu z jedną akcją zależną od stanu (Start albo Stop), adresy z kopiowaniem i lista „Needs attention”. Po zatrzymaniu serwisu nieaktualne adresy znikają. Wiersze „Needs attention” są linkami ze strzałką do ekranu, na którym problem się naprawia. Makieta V2A jest bazą; **stan zatrzymany z wcześniejszej makiety jest nieaktualny**: po rundzie 9 to wyśrodkowany hero (zob. „Runda 9”).

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja, koncepcja A)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/01-dashboard-running-phone-light.png" width="200"><br><sub>Dashboard, działa</sub></td><td align="center" valign="top"><img src="img/current/03-dashboard-stopped-phone-light.png" width="200"><br><sub>Dashboard po Stop: nadal pokazuje adres</sub></td><td align="center" valign="top"><img src="img/v2/V2A-01-overview-phone-light.png" width="220"><br><sub>Overview, działa (koncepcja A)</sub></td><td align="center" valign="top"><img src="img/proposed/02-overview-stopped-phone-light.png" width="200"><br><sub>Overview, zatrzymany (starsza makieta, <b>nieaktualna</b>: zastąpiona przez hero z rundy 9)</sub></td></tr>
</table>

### Overview w ciemnym motywie

Obecny dark mode ma toolbar `#BB86FC` z białym tytułem (kontrast ok. 2,6:1) i statusy w zahardkodowanych kolorach. Nowy motyw generuje light i dark z tego samego źródła.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja, koncepcja A)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/01-dashboard-running-phone-dark.png" width="240"><br><sub>Dashboard, dark</sub></td><td align="center" valign="top"><img src="img/current/07-plugins-collapsed-phone-dark.png" width="240"><br><sub>Plugins, dark</sub></td><td align="center" valign="top"><img src="img/v2/V2A-05-overview-flex3-dark.png" width="420"><br><sub>Overview, dark, FLEX 3 (koncepcja A)</sub></td><td align="center" valign="top"><img src="img/proposed/08-plugins-phone-dark.png" width="200"><br><sub>Plugins, dark</sub></td></tr>
</table>

### Lista pluginów (częściowo nieaktualne)

Wiersze 1–3 liniowe ze statusem jako etykieta z ikoną (nie sam kolor), filtr chipami (All / Issues…) i zerowe liczniki pomijane. Diagnostyka dawniej schowana za przyciskiem jest teraz na wierzchu. Po rundzie 9 lista jest w sekcjach (Działa / Można podłączyć / Nie dla tego urządzenia) i nie ma chipu „Problemy” (zob. „Runda 9”).

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/07-plugins-collapsed-phone-light.png" width="240"><br><sub>Plugins, zwinięte</sub></td><td align="center" valign="top"><img src="img/current/08-plugins-expanded-phone-light.png" width="240"><br><sub>Plugins, rozwinięte</sub></td><td align="center" valign="top"><img src="img/proposed/08-plugins-phone-light.png" width="240"><br><sub>Hardware → Plugins</sub></td><td align="center" valign="top"><img src="img/proposed/39-plugins-filter-issues-phone-light.png" width="240"><br><sub>Filtr Issues</sub></td></tr>
</table>

### Szczegóły pluginu: Sunmi Printer

Jeden przewijany dokument (ok. 7700 px) zamieniony na zakładki Overview / Methods / Events / Interfaces; ustawienia na początku, API jako zwijane karty metod.

<table>
<tr><th colspan="1">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/15-plugin-detail-settings-methods-events-phone-light.png" width="220"><br><sub>Plugin detail, dziś</sub></td><td align="center" valign="top"><img src="img/proposed/10-plugin-overview-printer-phone-light.png" width="220"><br><sub>Zakładka Overview</sub></td><td align="center" valign="top"><img src="img/proposed/11-plugin-methods-printer-phone-light.png" width="220"><br><sub>Zakładka Methods</sub></td><td align="center" valign="top"><img src="img/proposed/10c-plugin-interfaces-phone-light.png" width="220"><br><sub>Zakładka Interfaces</sub></td></tr>
</table>

### Plugin SS2222 USB Scanner: najtrudniejszy realny przypadek

Filtr klawiatury, opt-in experimental, dwa długie opisy ustawień i 11 metod w grupach. Wyżej realny ekran z FLEX 3 (opisy na całą szerokość, przycisk ok. 1450dp), niżej propozycja w rozmiarze FLEX 3 (max-width, karta filtra zwinięta do jednego wiersza).

<table>
<tr><td align="center"><img src="img/device/14-plugin-detail-settings.png" width="640"><br><sub>FLEX 3: obecny ekran</sub></td></tr>
<tr><td align="center"><img src="img/proposed/10a-plugin-overview-ss2222-flex3-light.png" width="640"><br><sub>Propozycja, render 1506×847dp</sub></td></tr>
</table>

### SS2222 na telefonie

Overview w light i dark oraz zakładka Methods (chipy grup i filtr metod); po lewej obecny ekran pluginu z filtrem klawiatury.

<table>
<tr><th colspan="1">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/16-plugin-detail-keyboard-filter-external-phone-light.png" width="200"><br><sub>Obecny plugin z filtrem klawiatury</sub></td><td align="center" valign="top"><img src="img/proposed/10a-plugin-overview-ss2222-phone-light.png" width="200"><br><sub>SS2222, Overview</sub></td><td align="center" valign="top"><img src="img/proposed/10a-plugin-overview-ss2222-phone-dark.png" width="200"><br><sub>SS2222, dark</sub></td><td align="center" valign="top"><img src="img/proposed/10b-plugin-methods-ss2222-phone-light.png" width="200"><br><sub>SS2222, Methods</sub></td></tr>
</table>

### Szczegóły interfejsu i kolejność providerów

Edytowalna kolejność providerów jest dziś na samym dole, pod pięcioma blokami JSON. W propozycji (koncepcja A) zakładka Providers jest pierwsza, tytuł ma ikonę urządzenia, tekst opisuje zadanie („Apps that use Printer…”, „Preferred order”), a niedostępne providery mają wyłączone kontrolki.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja, koncepcja A)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/22-interface-detail-printer-implementors-phone-light.png" width="240"><br><sub>Interface detail, dziś</sub></td><td align="center" valign="top"><img src="img/device/11b-interface-detail-barcodescanner-implementors.png" width="240"><br><sub>FLEX 3: implementors (na dole dokumentu)</sub></td><td align="center" valign="top"><img src="img/v2/V2A-04-interface-providers-phone-light.png" width="220"><br><sub>Providers (koncepcja A)</sub></td><td align="center" valign="top"><img src="img/proposed/14-interface-providers-printer-phone-dark.png" width="200"><br><sub>Providers, dark (starsza makieta)</sub></td></tr>
</table>

### Tokeny i unieważnianie

Jawny przycisk Revoke access (swipe zostaje jako skrót), `*` oznaczone jako „Full access”, dialog mówi, co się stanie.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/11-tokens-list-phone-light.png" width="200"><br><sub>Tokens, dziś</sub></td><td align="center" valign="top"><img src="img/current/12-tokens-revoke-dialog-phone-light.png" width="200"><br><sub>Dialog revoke, dziś</sub></td><td align="center" valign="top"><img src="img/proposed/15-tokens-phone-light.png" width="200"><br><sub>Access → Tokens</sub></td><td align="center" valign="top"><img src="img/proposed/16-token-detail-full-access-phone-light.png" width="200"><br><sub>Token detail</sub></td><td align="center" valign="top"><img src="img/proposed/18-revoke-dialog-phone-light.png" width="200"><br><sub>Dialog revoke</sub></td></tr>
</table>

### Security → Sign-in i Settings (częściowo nieaktualne)

Po rundzie 9 „Sign-in” to Settings → Bezpieczeństwo (nie zakładka Access), a Settings jest hubem z pięcioma grupami; makiety poniżej pokazują wcześniejszy układ. Device key domyślnie zamaskowany; uprawnienia Androida przeniesione do Settings → Device setup z wyjaśnieniem, po co są.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/14-security-granted-phone-light.png" width="200"><br><sub>Security, dziś</sub></td><td align="center" valign="top"><img src="img/current/13-security-not-granted-phone-light.png" width="200"><br><sub>Security, bez uprawnień</sub></td><td align="center" valign="top"><img src="img/proposed/21-signin-key-hidden-phone-light.png" width="200"><br><sub>Access → Sign-in</sub></td><td align="center" valign="top"><img src="img/proposed/35-signin-key-shown-phone-light.png" width="200"><br><sub>Klucz odsłonięty</sub></td><td align="center" valign="top"><img src="img/proposed/23-settings-phone-light.png" width="200"><br><sub>Settings</sub></td></tr>
</table>

### Dialog zgody (Grant request)

Najwęższa zgoda pierwsza („Allow for today”), odmowa zawsze ostatnia, czytelna tożsamość klienta, pasek upływu czasu zamiast licznika w etykiecie, ostrzeżenie dla `*`. Ten sam komponent w overlay i w Activity.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/25-grant-dialog-package-phone-light.png" width="240"><br><sub>Obecny dialog (Activity)</sub></td><td align="center" valign="top"><img src="img/device/13-grant-dialog-overlay.png" width="240"><br><sub>FLEX 3: overlay</sub></td><td align="center" valign="top"><img src="img/proposed/04-grant-request-app-phone-light.png" width="240"><br><sub>Zwykła aplikacja</sub></td><td align="center" valign="top"><img src="img/proposed/05-grant-request-full-access-phone-light.png" width="240"><br><sub>Full access (`*`)</sub></td></tr>
</table>

### Dialog zgody: ciemny motyw i nieznana aplikacja

Overlay jest dziś zawsze jasny. W propozycji jest spójny z motywem.

<table>
<tr><th colspan="1">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/28-grant-overlay-dialog-phone-dark.png" width="220"><br><sub>Overlay, dziś</sub></td><td align="center" valign="top"><img src="img/proposed/07-grant-request-overlay-phone-dark.png" width="220"><br><sub>Overlay, dark</sub></td><td align="center" valign="top"><img src="img/proposed/06-grant-request-unknown-app-phone-light.png" width="220"><br><sub>Unknown app</sub></td><td align="center" valign="top"><img src="img/proposed/04-grant-request-app-phone-dark.png" width="220"><br><sub>Zwykła aplikacja, dark</sub></td></tr>
</table>

### Connections (Transports i Broadcasts) (częściowo nieaktualne)

Transporty i eventy broadcast (ustawienia serwera przeniesione do Settings → Dla programistów, arkusz endpointów usunięty w rundzie 9; makieta poniżej pokazuje wcześniejszy układ). Wyłączony transport blokuje listę eventów (główny przełącznik).

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/05-transports-phone-light.png" width="200"><br><sub>Transports, dziś</sub></td><td align="center" valign="top"><img src="img/current/06-broadcasts-phone-light.png" width="200"><br><sub>Broadcasts, dziś</sub></td><td align="center" valign="top"><img src="img/proposed/19-connections-phone-light.png" width="200"><br><sub>Connections</sub></td><td align="center" valign="top"><img src="img/proposed/20-broadcast-events-phone-light.png" width="200"><br><sub>Broadcast events (off)</sub></td><td align="center" valign="top"><img src="img/proposed/33-broadcast-events-on-phone-light.png" width="200"><br><sub>Broadcast events (on)</sub></td></tr>
</table>

### Onboarding uprawnień (nowy ekran)

Dziś brak: aplikacja wyrzuca do ustawień systemowych. Nowy ekran wyjaśnia po co każde uprawnienie i można go pominąć.

<table>
<tr><th colspan="1">Przed (UI sprzed redesignu)</th><th colspan="2">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/13-security-not-granted-phone-light.png" width="240"><br><sub>Najbliższy dzisiejszy odpowiednik</sub></td><td align="center" valign="top"><img src="img/proposed/22-onboarding-phone-light.png" width="240"><br><sub>Onboarding, light</sub></td><td align="center" valign="top"><img src="img/proposed/22-onboarding-phone-dark.png" width="240"><br><sub>Onboarding, dark</sub></td></tr>
</table>

### Stany puste i błędy

Ikona, tytuł, opis i akcja zamiast szarego tekstu w rogu.

<table>
<tr><th colspan="2">Przed (UI sprzed redesignu)</th><th colspan="3">Po (propozycja)</th></tr>
<tr><td align="center" valign="top"><img src="img/current/10-tokens-empty-phone-light.png" width="200"><br><sub>Tokens, pusto</sub></td><td align="center" valign="top"><img src="img/current/03b-transports-service-not-running-phone-light.png" width="200"><br><sub>Service not running</sub></td><td align="center" valign="top"><img src="img/proposed/25-tokens-empty-phone-light.png" width="200"><br><sub>Tokens, pusto</sub></td><td align="center" valign="top"><img src="img/proposed/24-service-stopped-hardware-phone-light.png" width="200"><br><sub>Hardware, serwis zatrzymany</sub></td><td align="center" valign="top"><img src="img/proposed/30-plugin-unsupported-phone-light.png" width="200"><br><sub>Plugin unsupported</sub></td></tr>
</table>

## POS i Sunmi FLEX 3

POS jest urządzeniem docelowym, więc to tu różnica jest największa. Zrzuty z urządzenia (obecny UI) zestawiono z makietami w rozmiarze FLEX 3 (1506×847dp, sufiks `flex3`) oraz w bazowym rozmiarze POS 1280×800dp (sufiks `pos`), który jest dolną granicą szerokich terminali.

### Overview: FLEX 3 vs propozycja

Na realnym urządzeniu taskbar Sunmi zasłania dół treści, a przyciski rozciągają się na całą szerokość. Propozycja (koncepcja A) ma rail, trzy kolumny od 1200dp, status i Stop w app barze oraz dolny inset.

<table>
<tr><td align="center"><img src="img/device/00-launch.png" width="640"><br><sub>FLEX 3: obecny Dashboard</sub></td></tr>
<tr><td align="center"><img src="img/v2/V2A-02-overview-flex3-light.png" width="640"><br><sub>Propozycja (koncepcja A), render 1506×847dp: Overview w 3 kolumnach</sub></td></tr>
</table>

### Lista pluginów i szczegóły (list-detail)

Dziś lista na pełną szerokość, a szczegóły to osobna Activity. W propozycji lista jest po lewej, szczegóły po prawej.

<table>
<tr><td align="center"><img src="img/device/04-plugins.png" width="640"><br><sub>FLEX 3: obecna lista pluginów</sub></td></tr>
<tr><td align="center"><img src="img/device/10-plugin-detail-printer.png" width="640"><br><sub>FLEX 3: obecne szczegóły Sunmi Printer</sub></td></tr>
<tr><td align="center"><img src="img/proposed/09-plugins-detail-flex3-light.png" width="640"><br><sub>Propozycja, 1506×847dp</sub></td></tr>
</table>

### Interfejsy i providerzy

Providery z priorytetami i przełącznikami w panelu po prawej.

<table>
<tr><td align="center"><img src="img/device/11b-interface-detail-barcodescanner-implementors.png" width="640"><br><sub>FLEX 3: obecne implementors</sub></td></tr>
<tr><td align="center"><img src="img/v2/V2A-03-hardware-interfaces-flex3-light.png" width="640"><br><sub>Propozycja (koncepcja A), 1506×847dp: Hardware list-detail, Printer / Providers</sub></td></tr>
</table>

### Pozostałe makiety POS (1280×800dp)

Dialog zgody, tokeny z panelem szczegółów, Connections, onboarding i ciemny list-detail.

<table>
<tr><td align="center"><img src="img/proposed/04-grant-request-app-pos-light.png" width="640"><br><sub>Dialog zgody</sub></td></tr>
<tr><td align="center"><img src="img/proposed/17-tokens-detail-pos-light.png" width="640"><br><sub>Access: lista + szczegóły</sub></td></tr>
<tr><td align="center"><img src="img/proposed/19-connections-pos-light.png" width="640"><br><sub>Connections</sub></td></tr>
<tr><td align="center"><img src="img/proposed/22-onboarding-pos-light.png" width="640"><br><sub>Onboarding</sub></td></tr>
<tr><td align="center"><img src="img/proposed/09-plugins-detail-pos-dark.png" width="640"><br><sub>Hardware, dark</sub></td></tr>
</table>

## Runda 9: poprawki po testach na urządzeniach

Po testach prawdziwej aplikacji na L3, CPad i FLEX 3 właściciel zgłosił uwagi, a projekt rozstrzygnięto w [`runda-9.md`](runda-9.md). Decyzje:

| Temat | Decyzja |
|---|---|
| Stan zatrzymany | wariant A: wyśrodkowany hero (ikona, tytuł, „Uruchom serwis”, przyczyna i czas zatrzymania) |
| Hardware | sekcje wg dostępności oraz nowy model ważności **Problem / Stan / Nie dotyczy**: brak sprzętu nie jest już problemem, brak providera jest neutralny (bez czerwieni) |
| Access | dwie zakładki (Tokeny, Prośby); super uprawnienia i device key przeniesione do Settings → Bezpieczeństwo |
| Endpointy HTTP | arkusz usunięty; link „Dokumentacja API” w „Dla programistów” |
| Settings | hub z 5 grupami (Urządzenie i uprawnienia, Bezpieczeństwo, Widżet i kafel, Dla programistów, O aplikacji) |
| Demo | „Wypróbuj w demo” w karcie „Połącz” na Overview oraz skrót aplikacji w każdym buildzie |
| Server settings | zostaje osobnym ekranem; wariant z dialogiem odrzucony |

<table>
<tr><th>Zatrzymany (A)</th><th>Overview, działa</th><th>Hardware: Pluginy</th><th>Hardware: Interfejsy</th><th>Settings, hub</th></tr>
<tr>
<td align="center"><img src="img/round9/R9-01-overview-stopped-phone-dark.png" width="180"></td>
<td align="center"><img src="img/round9/R9-03-overview-running-phone-dark.png" width="180"></td>
<td align="center"><img src="img/round9/R9-04-hardware-plugins-phone-dark.png" width="180"></td>
<td align="center"><img src="img/round9/R9-05-hardware-interfaces-phone-dark.png" width="180"></td>
<td align="center"><img src="img/round9/R9-07-settings-hub-phone-dark.png" width="180"></td>
</tr>
</table>

<table>
<tr><th>Access: dwie zakładki (tablet)</th><th>Settings → Bezpieczeństwo (tablet)</th></tr>
<tr>
<td align="center"><img src="img/round9/R9-06-access-tokens-tablet-dark.png" width="420"></td>
<td align="center"><img src="img/round9/R9-08-settings-security-tablet-dark.png" width="420"></td>
</tr>
</table>

Makiety `R9-09` i `R9-10` (Server settings jako dialog) są **nieaktualne**: wariant odrzucony.

## Na urządzeniach: wdrożona aplikacja

Zrzuty z PR #29 uruchomionego na Sunmi (CPad, L3, FLEX 3). Poza zakresem rundy 9 wdrożono m.in.: kafel Quick Settings („Tap to start”; długie przytrzymanie otwiera ustawienia aplikacji), widżety Glance (1×1, 2×1, 1×2, 2×2 i duży, z deep linkami i przełącznikiem prywatności ostatnich próśb), Compose dialog zgody w overlay (scrim 50%), historię próśb o dostęp, stan „zatrzymany nieoczekiwanie”, restart po aktualizacji aplikacji, stan aplikacji-pluginów, raport diagnostyczny, sześć języków dla dialogu zgody i powiadomień oraz bramkę Enter dla klawiatury/skanera.

<table>
<tr><td align="center"><img src="img/device-impl/p10-sheet.png" width="640"><br><sub>FLEX 3 (preview10): Hardware list-detail, Overview, Interfejsy z providerami, Access i Settings w układzie dwupanelowym</sub></td></tr>
<tr><td align="center"><img src="img/device-impl/cpad-3.png" width="640"><br><sub>CPad (OrderPAD 3): Hardware, rail i list-detail</sub></td></tr>
<tr><td align="center"><img src="img/device-impl/cpad-2.png" width="640"><br><sub>CPad: Overview w trzech kolumnach (starszy build, sprzed rundy 9: jeszcze z czerwonym „Brak dostawcy” i kartą „Wymaga uwagi” dla braku sprzętu)</sub></td></tr>
</table>

<table>
<tr>
<td align="center" valign="top"><img src="img/device-impl/l3-p10.png" width="240"><br><sub>L3 (telefon): Overview z „Wypróbuj w demo”</sub></td>
<td align="center" valign="top"><img src="img/device-impl/t34-grant-compose.png" width="520"><br><sub>FLEX 3: dialog zgody w Compose (Activity)</sub></td>
</tr>
</table>

<table>
<tr><td align="center"><img src="img/device-impl/t51-overlay-compose.png" width="640"><br><sub>FLEX 3: dialog zgody w oknie overlay nad launcherem (Compose, scrim 50%)</sub></td></tr>
<tr><td align="center"><img src="img/device-impl/w7on.png" width="640"><br><sub>FLEX 3: widżety Glance 2×1, 1×1, 2×2, 1×2 i duży</sub></td></tr>
</table>

Najważniejsze obserwacje z urządzeń (pełna tabela weryfikacji założeń w [`usprawnienia.md`](usprawnienia.md)):

- Compose w oknie overlay działa; dialog zostaje na ekranie operatora na urządzeniach z drugim wyświetlaczem.
- Taskbar Sunmi raportuje insety (`navigationBars` / `tappableElement`); wcześniejsze zasłanianie treści było naszym błędem (brak paddingu), już poprawionym.
- Na FLEX 3 wiersz siatki widżetów ma ok. 133 dp, więc widżet 4×2 jest na tym launcherze niemożliwy; limit 10 elementów potomnych kontenera w RemoteViews został osiągnięty i naprawiony.
- Systemowa usługa NFC na CPad (`nfc_pn72xx`) zawiesza się po starcie HAL (problem istniał wcześniej; wymaga osobnego badania).
- Uprawnienia USB są per urządzenie, przyznawane w runtime i należą do pluginów, nie do aplikacji; powstaje osobne zgłoszenie.
- Bramka Enter sprawdzona symulacją przez adb; test z prawdziwym skanerem jeszcze przed nami.

## Założenia do potwierdzenia przez właściciela

Specyfikacja przyjmuje poniższe założenia (pełna lista w sekcji 3). Do świadomej decyzji:

- **Device key domyślnie zamaskowany** (Show / Copy, schowek z flagą sensitive). To zmiana zachowania, więc wymaga wzmianki w release notes, żeby nie zepsuć procedur wdrożeniowych. Rotacja klucza to propozycja (B). Wykorzystanie `FLAG_SECURE` przy odsłoniętym kluczu jest do decyzji.
- **Kolejność akcji w dialogu zgody**: „Allow for today” pierwsze, odmowa ostatnia. To świadome odejście od kolejności systemowego dialogu Androida (zasada najmniejszych uprawnień).
- **Opóźnienie przycisków zgody 800 ms** po pokazaniu dialogu (ochrona przed przypadkowym tapnięciem).
- **Akcja Stop w powiadomieniu bez potwierdzenia**; alternatywa: akcja Open zamiast Stop w buildzie stable (stable używa już nowego UI, tego samego co pozostałe warianty). Sam Stop w aplikacji wymaga potwierdzenia, Start nie.
- **Narzędzie dla deweloperów i serwisantów**: pierwsza warstwa w języku ludzkim, surowe id i JSON zawsze dostępne jako treść drugorzędna. Nic nie jest usuwane.
- **Język**: UI po angielsku, wszystkie stringi w zasobach; `values-pl` w drugim kroku, zaczynając od dialogu zgody i powiadomień (to jedyne treści widziane przez kasjera; rynek wdrożeń polski, założenie).
- **Ukrywanie pluginów**: z listy znikają tylko „czyste” definery interfejsów (są w Interfaces); plugin z odrzuconym kontraktem zostaje na liście.
- **Filtrowanie listy pluginów chipami** traktowane jako część rdzenia (A), bo to tylko prezentacja istniejących danych.
- **Dostępność**: cel WCAG 2.1 AA (kontrast 4,5:1, cele 48dp, alternatywy dla gestów, brak informacji samym kolorem).
- **Kiosk, landscape, D-pad**: landscape 1280×800dp pierwszoplanowo, fokus tylko w zakresie domyślnym dla komponentów M3.
- **Dynamic color wyłączony** i chip DEV w żółci marki.
- Rdzeń (A) nie wymaga nowego backendu poza reaktywną warstwą stanu, akcją Stop i Deny z powiadomienia.

## Propozycje poza rdzeniem (B)

Tylko jeśli właściciel je zaakceptuje; część wymaga zmian backendu. Makiet tych propozycji nie dołączono do `img/proposed/`, opisano je w sekcji 10.4 specyfikacji:

- tester metod („Try it”) w karcie metody, tylko DEV, z wewnętrznym wywołaniem z pominięciem tokenu,
- log aktywności (ostatnie wywołania i prośby),
- „Revoke all” i grupowanie tokenów po kliencie,
- wyszukiwarka pluginów i metod (sensowna od ok. 20 pluginów),
- rotacja device key z potwierdzeniem,
- drag-and-drop providerów jako dodatek do strzałek,
- powiadomienie „Request expired” i lista nieodebranych próśb,
- „More time” przy aktywnych usługach dostępności (limit 60 s),
- QR z adresem LAN na Overview,
- lista aktywnych sesji WebSocket w Connections.

## Plan migracji

Zasada: aplikacja działa po każdym etapie, stary i nowy UI współistnieją, a każdy etap to osobny PR ze zrzutami before/after. **Stan faktyczny:** etapy 0–6 wdrożono w PR #29; stary UI jest usunięty, nowy to jedyny UI we wszystkich wariantach (poniższa tabela to plan pierwotny).

| Etap | Zakres | Uwagi |
|---|---|---|
| 0. Fundament | Compose + M3 w Gradle, `HalTheme`, komponenty wspólne, `PreviewData`, harness Roborazzi dla Compose. Szybka wygrana bez Compose: motyw XML starych Activity na `Theme.Material3.DayNight.NoActionBar` z paletą indygo (naprawia kolory i kontrast w dark). | APK większy o ok. 2–3 MB po R8; sprawdzić 4 warianty buildu; zrzuty obecnego harnessu jako regresja |
| 1. Dialog zgody i powiadomienia | `GrantRequestContent`, Compose w `GrantPermissionActivity` i overlay, `NotificationCompat`, ikona `ic_stat_hal`, akcje | Największy zysk bezpieczeństwa, kod izolowany; overlay `ComposeView` na Android 7–9/Sunmi testować na urządzeniu; flaga do szybkiego wyłączenia |
| 2. Warstwa stanu i szkielet | `HalStateRepository`, `MainActivity` z `NavigationSuiteScaffold`, Overview, onboarding, Settings | Stary `DashboardActivity` zostaje launcherem (pierwotny plan; ostatecznie Compose `MainActivity` jest launcherem wszędzie przez `activity-alias` `.service.DashboardActivity`); nie zmieniać nazwy komponentu launchera (skróty na terminalach), docelowo alias o starej nazwie |
| 3. Connections | Transporty, Broadcast events, Server settings (DEV; ostatecznie w Settings), HTTP sheet (usunięty w rundzie 9) | Proste listy, weryfikują wzorce komponentów |
| 4. Hardware | Listy, list-detail, Plugin detail, Interface detail | Największy ekran; testy mapperów deskryptorów; wydajność długich JSON w `LazyColumn` |
| 5. Access | Tokens (DAO → `Flow`), Token detail, revoke, Sign-in | Maskowanie klucza wymaga komunikatu w release notes; ostatecznie Tokens + Requests, a Sign-in w Settings → Bezpieczeństwo |
| 6. Przełączenie i sprzątanie | `MainActivity` domyślna we wszystkich wariantach, usunięcie starych Activity, `values-pl` dla zgody i powiadomień | Trampoliny dla zewnętrznych intencji na jedno wydanie |
| 7. (opcjonalnie) Backend reaktywny | `HalService` publikuje `StateFlow` | Poza zakresem UI |

Ryzyka ogólne: Robolectric + Compose + okna overlay (testować composable, nie okno), terminale z nietypową gęstością i `fontScale` (preview z `fontScale = 1.3`), tryb kiosk blokujący systemowe ustawienia (obsłużyć `ActivityNotFoundException` komunikatem w Snackbarze). Szczegóły: sekcja 9 [specyfikacji](specyfikacja.md).

## Dalsze usprawnienia (po wyborze A)

Kolejne propozycje z priorytetami, kosztem, decyzjami właściciela i kolejnością wdrożenia są w [`usprawnienia.md`](usprawnienia.md).

- **Przyjęte:** raport diagnostyczny, „Stopped unexpectedly”, dialog zgody i powiadomienia w kilku językach (EN, PL, DE, ES, FR, PT-BR; tłumaczenia poza EN/PL do weryfikacji przez native speakerów), większe pola dotyku, fokus klawiatury i D-pad (skaner z Enterem nie zatwierdza dialogu), stan aplikacji-pluginów, kafel Quick Settings (głównie „Tap to start” dla zatrzymanego serwisu) i skróty, **widżet na ekran główny** (Glance, 1×1, 2×1 i 4×2), restart serwisu po aktualizacji aplikacji, tryb kiosk („Restricted”), dialog zgody zawsze na ekranie operatora, historia próśb o dostęp.
- **Przed wdrożeniem:** spike techniczny (przyrost 0) weryfikujący 25 niesprawdzonych założeń, opisany w [`usprawnienia.md`](usprawnienia.md). **Opcjonalne:** „Copy as curl/JS”. **Odłożone:** testowanie urządzenia z panelu (na razie wystarcza web demo).

<table><tr>
<td><img src="img/improvements/I-02-overview-stopped-unexpectedly-phone-light.png" width="200"></td>
<td><img src="img/improvements/I-03-grant-request-pl-phone-light.png" width="200"></td>
<td><img src="img/improvements/I-06-widget-small-states-phone-light.png" width="200"></td>
<td><img src="img/improvements/I-05-quick-settings-tile-phone-dark.png" width="200"></td>
</tr></table>

## Koncepcje v2 (po feedbacku): wybrano A

Na podstawie feedbacku (zakładki zostają, w „Needs attention” same strzałki) powstały dwie koncepcje, które wdrażają rekomendacje z alternatyw: **A „Main v2”** (zachowawcza, **wybrana przez właściciela**) i **B „Devices”** (Hardware z zakładkami „Devices | Plugins”, kafelki urządzeń, liczniki problemów na pasku nawigacji). **Koncepcja A została wybrana i jest częścią specyfikacji**; B pozostaje jako opisana alternatywa. Szczegóły i porównanie są w [`koncepcje-v2.md`](koncepcje-v2.md).

<table><tr>
<td><img src="img/v2/V2A-02-overview-flex3-light.png" width="420"><br>A (wybrana): Overview na FLEX 3</td>
<td><img src="img/v2/V2B-03-hardware-devices-flex3-light.png" width="420"><br>B (nie wybrana): Hardware → Devices na FLEX 3</td>
</tr></table>

## Alternatywne podejścia (spike'i)

Po akceptacji kierunku głównego powstały trzy alternatywne kierunki, każdy z dwiema makietami. Szczegóły, ocena i porównanie są w [`alternatywy.md`](alternatywy.md).

| Podejście | Teza | Koszt |
|---|---|---|
| **S1 „System settings”** | panel jako jeden przewijany ekran ustawień w stylu systemowym, bez dolnej nawigacji | S |
| **S2 „Devices”** | obiektem głównym jest fizyczne urządzenie (drukarka, skaner, czytnik); pluginy i interfejsy to jego szczegół | M (backend nie ma encji „urządzenie”) |
| **S3 „Control room”** | wszystko na jednym ekranie dużego terminala, w siatce kart bez nawigacji | M jako dodatek / L samodzielnie |

<table><tr>
<td><img src="img/spikes/S1-01-settings-home-phone-light.png" width="220"></td>
<td><img src="img/spikes/S2-02-devices-supporting-pane-flex3-light.png" width="420"></td>
<td><img src="img/spikes/S3-01-control-room-flex3-light.png" width="420"></td>
</tr></table>

Rekomendacja: zostać przy propozycji głównej i przenieść do niej trzy elementy: z S3 trzykolumnowe Overview na ekranach od 1200dp, z S2 nazwy i ikony urządzeń zamiast surowych `interfaceId`, z S1 podsumowanie stanu w każdym wierszu nawigacyjnym.

## Pełna galeria i materiały

- [Pełna specyfikacja](specyfikacja.md): audyt (sekcja 2), założenia (3), architektura informacji (4), system wizualny (5), specyfikacja ekranów (6), notyfikacje (7), architektura Compose (8), plan migracji (9), lista makiet (10).
- [Dalsze usprawnienia](usprawnienia.md) i makiety w [`img/improvements/`](img/improvements/).
- [Runda 9](runda-9.md) i makiety w [`img/round9/`](img/round9/); zrzuty wdrożonej aplikacji w [`img/device-impl/`](img/device-impl/).
- [Koncepcje v2](koncepcje-v2.md) i makiety w [`img/v2/`](img/v2/).
- [Alternatywne podejścia](alternatywy.md) i makiety w [`img/spikes/`](img/spikes/).
- [`img/proposed/`](img/proposed/): wszystkie 69 makiet; nazwy `NN-nazwa-{phone|pos|flex3}-{light|dark}.png` odpowiadają tabelom w sekcji 10 specyfikacji.
- [`img/current/INDEX.md`](img/current/INDEX.md): opis wszystkich 94 zrzutów obecnego UI.
- [`img/device/INDEX.md`](img/device/INDEX.md): opis zrzutów z Sunmi FLEX 3.

**Kod źródłowy makiet i harness.** Moduł Compose z makietami (`design/mockups`) oraz harness do zrzutów (Roborazzi) istnieją na lokalnych gałęziach `claude/ui-redesign-mockups-p1` i `claude/ui-screenshot-harness`. **Nie są częścią tego PR.**
