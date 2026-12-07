# HAL Service — runda 9: propozycje po testach na urządzeniach

> **Status: zaakceptowana (z jedną odrzuconą propozycją).** Decyzje właściciela do poszczególnych punktów:
>
> | Pkt | Temat | Decyzja |
> |---|---|---|
> | 1 | Stan zatrzymany | **wariant A** (wyśrodkowany hero); dodatki z rekomendacji: karta „Wymaga uwagi” tylko z pozycjami niezależnymi od serwisu, stan „zatrzymany nieoczekiwanie” |
> | 2 | Sprzęt i model ważności | **sekcje** (Pluginy: Działa / Można podłączyć / Nie dla tego urządzenia; Interfejsy: Dostępne / Niedostępne) oraz nowy model ważności **Problem / Stan / Nie dotyczy**; brak sprzętu nie jest już „problemem”, brak providera jest neutralny |
> | 3 | Dostęp | **wariant A**: dwie zakładki (Tokeny, Prośby); super uprawnienia i klucz urządzenia przeniesione do Ustawienia → Bezpieczeństwo |
> | 4 | Arkusz „Endpointy HTTP” | **usunięty**; link „Dokumentacja API” w „Dla programistów” (A + B) |
> | 5 | Ustawienia serwera jako modal | **odrzucone**: Ustawienia serwera zostają osobnym ekranem. Makiety `R9-09` i `R9-10` (dialog) są nieaktualne |
> | 6 | Web demo | **wariant A**: wiersz „Wypróbuj w demo” w karcie „Połącz” na Przeglądzie, plus skrót aplikacji „Otwórz demo” w każdym buildzie |
> | 7 | Ustawienia | **wariant A**: hub z pięcioma grupami (Urządzenie i uprawnienia, Bezpieczeństwo, Widżet i kafel, Dla programistów, O aplikacji) |
>
> Poniższy tekst to oryginalna propozycja projektowa (z wariantami, także odrzuconymi). Stan wdrożenia: PR #29 (`feature/ui-compose`), sprawdzone na Sunmi FLEX 3, L3 i CPad, zob. [README](README.md#na-urządzeniach-wdrożona-aplikacja).

Odpowiedź na uwagi właściciela po testach realnej aplikacji na telefonie L3 (ok. 360×800dp), tablecie CPad (ok. 1280×800dp) i FLEX 3. Obejrzane zrzuty (identyfikatory zrzutów właściciela): `5c353433` (Przegląd, zatrzymany), `f0e1fcaf` (Przegląd, 4 ostrzeżenia), `a0855c7a` (Sprzęt/Pluginy, filtr Problemy), `225fac0d` (Interfejsy), `98753927` i `61586145` (Dostęp na tablecie), `8e54e221` (arkusz endpointów), `62cc7212` (Połączenia), `b093e4ae` (Ustawienia serwera), `1caf463c` (wiersz demo), `26ed4ea9` (Ustawienia).

Poza zakresem (robione osobno): ikona stop, znak marki zamiast kafla „H", łamanie słów w wierszach, ucięty widżet.

Teksty UI w makietach po polsku (tak działa aplikacja na urządzeniach właściciela), motyw ciemny. Dane realne ze zrzutów: 25 pluginów (7 aktywnych, 3 niepodłączone, 7 nieobsługiwanych, 8 eksperymentalnych), 6 interfejsów, port 8400, wersja `0.0.14-ui-preview8 (24)`, „Sunmi · Development". Ze zrzutów znam tylko część nazw — w makietach resztę trzeba wziąć z danych urządzenia (zaznaczam, gdzie).

---

## 1. Stan zatrzymany

**Problem** (`5c353433`). Na telefonie stan zatrzymany to karta statusu u góry i ~500dp pustego ekranu. Karta wygląda jak w stanie działającym, tylko szara; przycisk jest w prawym dolnym rogu karty, daleko od kciuka. Pusty ekran nie mówi, czy to stan zamierzony, czy coś się nie załadowało.

### Wariant A — wyśrodkowany stan pusty (hero)

Cały ekran Przeglądu to jeden `EmptyState`: duża ikona, tytuł, jedno zdanie, przycisk filled na środku, pod nim linia z przyczyną i czasem (z #2: `stoppedBy`/`stoppedAt`).

```
┌────────────────────────────┐   tablet: ta sama kolumna, max 480dp,
│ HAL Service [DEV]        ⚙ │   wyśrodkowana w obszarze treści
│                            │
│                            │
│            (■)             │   ikona 64dp w kółku 96dp surfaceContainerHigh
│   Serwis jest zatrzymany   │   headlineSmall
│  Aplikacje nie mają dostępu│   bodyMedium, onSurfaceVariant
│  do sprzętu, dopóki go nie │
│       uruchomisz.          │
│    [ ▶ Uruchom serwis ]    │   Button (filled), min 56dp wysokości
│  Zatrzymany przez Ciebie   │   bodySmall
│       dziś o 16:12         │
│                            │
├────────────────────────────┤
│ ▣Przegląd ▢Sprzęt ▢Poł ▢Dos│
└────────────────────────────┘
```
- Plusy: jednoznaczne, akcja w zasięgu kciuka, zgodne z wzorcem pustych stanów M3; ten sam komponent co `ServiceStoppedState` w Sprzęcie i Połączeniach.
- Minusy: znikają sprawy niezależne od serwisu (brak uprawnień) — trzeba je dodać pod spodem (patrz rekomendacja).

### Wariant B — karta statusu + „co działa bez serwisu"

Karta zostaje u góry, a pod nią lista tego, co nadal ma sens: ostatni znany stan („Ostatnio: port 8400 · 25 pluginów"), skróty do Dostęp → Tokeny, Ustawienia → Bezpieczeństwo, Raport diagnostyczny.

```
┌────────────────────────────┐
│┌──────────────────────────┐│
││ (■) Zatrzymany            ││
││     Aplikacje nie mają…   ││
││        [▶ Uruchom serwis] ││
│└──────────────────────────┘│
│ Ostatnio                   │
│ Port 8400 · 25 pluginów    │
│ Dostępne bez serwisu       │
│ ⚿ Tokeny                 › │
│ 🛡 Bezpieczeństwo         › │
│ ▤ Raport diagnostyczny   › │
└────────────────────────────┘
```
- Plusy: ekran nie jest pusty; układ nie „skacze" między stanami.
- Minusy: wypełnianie ekranu linkami, których nikt nie szuka w tej chwili; „ostatnio" wymaga zapisu migawki; stan zatrzymany nadal wygląda jak wyszarzony stan działający.

### Wariant C — hero z kontekstem autostartu

Jak A, ale z dodatkową sekcją informacyjną pod przyciskiem: „Serwis uruchamia się sam: po restarcie urządzenia · po aktualizacji aplikacji" i linkiem „Dlaczego się zatrzymał?" → Raport diagnostyczny (dla stanu „zatrzymany nieoczekiwanie" hero ma ton błędu).

- Plusy: odpowiada na „czy muszę to robić po każdym restarcie".
- Minusy: więcej tekstu na ekranie, który ma jedną funkcję.

### Rekomendacja

**Wariant A**, z dwoma dodatkami: (1) pod hero zostaje karta „Wymaga uwagi", ale tylko z pozycjami niezależnymi od serwisu (uprawnienia, filtr klawiatury) — jeśli pusta, nic; (2) dla stanu „zatrzymany nieoczekiwanie" ten sam układ z ikoną błędu, tytułem „Serwis zatrzymał się nieoczekiwanie", komunikatem błędu w mono i linkiem „Raport diagnostyczny ›". Jedno zdanie o autostarcie z wariantu C jako `bodySmall` pod przyczyną („Po restarcie urządzenia uruchomi się sam."). Na tablecie: status w app barze już pokazuje „Zatrzymany" + „Uruchom serwis", więc hero w treści jest jedynym elementem — bez 3 kolumn.

---

## 2. Zakładka Sprzęt i model ważności

**Problem** (`a0855c7a`, `225fac0d`, `f0e1fcaf`). Aplikacja traktuje brak sprzętu jak awarię:
- filtr „Problemy 10" = 3 niepodłączone + 7 nieobsługiwanych — na telefonie bez szuflady kasowej i ekranu klienta to nie są problemy, tylko opis urządzenia;
- 4 z 6 interfejsów mają czerwoną etykietę „Brak dostawcy";
- Przegląd pokazuje 4 ostrzeżenia „…nie ma działającego dostawcy" i przez to nie ma już miejsca na nic innego.

To moja wina z poprzednich rund: w specyfikacji „interfejs bez providera" trafił do „Needs attention", a „Not supported" dostał kolor błędu. Na jednym urządzeniu z fake danymi wyglądało to rozsądnie; na realnym urządzeniu bez peryferiów zamienia się w szum.

### Nowy model ważności

| Poziom | Znaczenie | Przykłady | Jak pokazujemy |
|---|---|---|---|
| **Problem** (ostrzeżenie, trafia do „Wymaga uwagi") | Coś, co *powinno* działać na tym urządzeniu i nie działa, a użytkownik może coś zrobić | aplikacja-plugin zainstalowana, ale się nie połączyła; kontrakt interfejsu odrzucony; wszyscy *gotowi* dostawcy interfejsu wyłączeni przełącznikiem; filtr klawiatury wyłączony przy podłączonym czytniku; brak uprawnień Androida; serwis zatrzymany nieoczekiwanie | ikona `warning`, ton Warning, wiersz-link w Przeglądzie |
| **Stan** (neutralny) | Opis tego, co jest podłączone | plugin niepodłączony (peryferium można dopiąć); interfejs bez gotowego dostawcy | etykieta neutralna „Niepodłączony" / „Niedostępny", bez czerwieni, bez wpisu w Przeglądzie |
| **Nie dotyczy** (wyciszony) | Tego sprzętu to urządzenie nie ma i mieć nie będzie | plugin nieobsługiwany | sekcja zwinięta domyślnie, tekst `onSurfaceVariant`, etykieta neutralna „Nie dla tego urządzenia" |

**Kiedy podnosić „brak dostawcy"?** Trzy możliwości, od najtańszej:
1. **Nigdy sam z siebie** — to stan neutralny. Wyjątek bez backendu: istnieje gotowy dostawca, ale użytkownik go wyłączył („Drukarka: jedyny gotowy dostawca jest wyłączony") — to jest naprawialne jednym przełącznikiem, więc jest problemem.
2. **Gdy ktoś ma do niego uprawnienie** — bez nowego backendu: istnieje aktywny token z uprawnieniem obejmującym ten interfejs (np. `printer.*`), z wyłączeniem tokenów `*` (inaczej każdy pełny dostęp podniósłby wszystko). Tekst: „pos-frontend ma dostęp do Drukarki, ale nic jej nie obsługuje".
3. **Gdy aplikacja faktycznie próbowała go wywołać** — najtrafniejsze, ale **wymaga backendu**: licznik/znacznik ostatniego nieudanego wywołania per interfejs. Tekst: „Acme Cashier próbowała drukować dziś o 09:12 — brak drukarki".

Rekomendacja: 1 od razu, 2 jako tanie rozszerzenie, 3 gdy powstanie dziennik wywołań.

### Wariant A — filtry wg dostępności, „Problemy" tylko gdy są

Zakładki Pluginy | Interfejsy zostają. Chipy: „Na tym urządzeniu 7" (domyślny), „Można podłączyć 3", „Nie dla tego urządzenia 7", „Eksperymentalne 8". Chip „Problemy N" pojawia się tylko, gdy N > 0 (wg nowego modelu).

```
┌────────────────────────────┐
│ Sprzęt [DEV]             ⚙ │
│  Pluginy 25   Interfejsy 6 │
│ [✓Na tym urządzeniu 7][Moż…│
│ (▣) Sunmi: Scanner (Built… │
│     sunmi.scanner.inner    │
│ (▣) [Demo] Alpha           │
│ …                          │
└────────────────────────────┘
```
- Plusy: najmniejsza zmiana; domyślny widok pokazuje tylko to, co działa.
- Minusy: reszta jest schowana za chipami — wracamy do „ukrytych pluginów" z pierwotnej aplikacji; chipy przewijane poziomo na 360dp.

### Wariant B — sekcje wg obecności, bez filtra „Problemy"

Jedna lista w trzech sekcjach; trzecia zwinięta. Prawdziwe problemy to karta nad listą (rzadko widoczna).

```
┌────────────────────────────┐   tablet: ta sama lista w panelu 360dp,
│ Sprzęt [DEV]             ⚙ │   szczegóły po prawej
│  Pluginy 25   Interfejsy 6 │
│ Działa · 7                 │
│ (▣) Sunmi: Scanner (Built… │
│     sunmi.scanner.inner    │
│ (▣) [Demo] Alpha (upperc…  │
│ …                          │
│ Można podłączyć · 3        │
│ (▢) Dymo M10: USB Scale    │
│     Waga USB · niepodłącz. │
│ (▢) MSR605X: Magnetic Card…│
│ (▢) Sunmi: Status Light    │
│ Nie dla tego urządzenia · 7⌄│  ← zwinięte; tap rozwija
│ [Eksperymentalne 8]        │  ← jedyny chip, pod listą lub w menu filtra
└────────────────────────────┘
```
- „Działa" = aktywne (w tym eksperymentalne włączone, z etykietą).
- „Można podłączyć" = niepodłączone; supporting mówi, *co* podłączyć (z nazwy/capabilities), etykieta neutralna.
- „Nie dla tego urządzenia" = nieobsługiwane; zwinięte, licznik w nagłówku.
- Plusy: wszystko widać bez filtrów, a ważność wynika z kolejności i zwinięcia, nie z koloru; słowo „problem" znika z miejsca, gdzie problemów nie ma.
- Minusy: dłuższa lista; eksperymentalne są przekrojem (osobny chip/filtr).

### Wariant C — Interfejsy jako pierwsza zakładka

Sprzęt otwiera się na „Co mogą używać aplikacje" (interfejsy pogrupowane: „Dostępne · 2", „Niedostępne na tym urządzeniu · 4"), a Pluginy są drugą zakładką — spisem.

```
┌────────────────────────────┐
│  Interfejsy 6   Pluginy 25 │
│ Dostępne · 2               │
│ (▥) Skaner kodów kreskowych│
│     Sunmi: Scanner (Built…)│
│ (⚗) Demo                   │
│ Niedostępne na tym urz. · 4│
│ (▭) Czytnik kart magnet.   │
│     Podłącz MSR605X, aby…  │
│ (🖨) Drukarka               │
│ (⚖) Waga  · (💡) Światło   │
└────────────────────────────┘
```
- Plusy: odpowiada na pytanie integratora („czego mogę użyć") zamiast inwentarza; blisko odrzuconego wcześniej „Devices", ale bez udawania encji urządzenia.
- Minusy: zmiana kolejności zakładek, do której właściciel się przyzwyczaił; pluginy bez interfejsu (szuflada, ekran klienta) schodzą na drugi plan.

### Rekomendacja

**Wariant B dla Pluginów + neutralne grupowanie Interfejsów z wariantu C (bez zmiany kolejności zakładek).** Konkretnie:
- Pluginy: sekcje „Działa / Można podłączyć / Nie dla tego urządzenia (zwinięte)"; chip „Problemy" znika, w jego miejsce karta nad listą tylko przy realnych problemach.
- Interfejsy: grupy „Dostępne" i „Niedostępne na tym urządzeniu"; etykieta „Brak dostawcy" (czerwona) → brak etykiety, a w supporting neutralne „Niedostępny · podłącz MSR605X lub Sunmi Card Reader" (nazwy niepodłączonych dostawców) albo „Niedostępny na tym urządzeniu" (gdy wszyscy nieobsługiwani).
- Przegląd: „Wymaga uwagi" tylko poziom Problem. Zamiast 4 ostrzeżeń — jeden wiersz podsumowania w karcie Sprzęt: „2 z 6 interfejsów dostępne · 7 pluginów działa".
- Kolory: czerwień (`error`) zostaje dla awarii i ryzyka bezpieczeństwa; „nieobsługiwany" i „brak dostawcy" przechodzą na neutralne.
- Widżet i kafle urządzeń (#13b): plakietka ośmiokąt ✕ tylko dla Problemu; „niedostępny" = szara kreska (—), nie błąd.

---

## 3. Zakładka Dostęp

**Problem** (`98753927`, `61586145`). Trzy zakładki: Tokeny (list-detail, dwa panele), Logowanie (jedna kolumna na całą szerokość, dwa przełączniki), Prośby (dwa panele). Przełączanie zakładek zmienia układ — treść „skacze". Do tego Logowanie to nie dane, tylko zasady (uprawnienia super, klucz urządzenia) — ustawiane raz.

### Wariant A — dwie zakładki danych; zasady do Ustawień

Dostęp = **Tokeny | Prośby**, obie list-detail. „Logowanie" znika; jego treść trafia do Ustawienia → Bezpieczeństwo (punkt 7). W nagłówku panelu listy wiersz-link „Zasady przyznawania dostępu ›" → Ustawienia → Bezpieczeństwo, żeby zasady były osiągalne z kontekstu.

```
tablet                                              telefon
┌────┬──────────────────┬─────────────────────┐    ┌────────────────────────┐
│    │ Dostęp           │   [✔Działa][Zatrz.]⚙│    │ Dostęp [DEV]         ⚙ │
│ ▢  │ Tokeny 0  Prośby │                     │    │  Tokeny 0     Prośby   │
│ ▢  │ ━━━━━━           │        (⚿)          │    │ 🛡 Zasady przyznawania │
│ ▢  │ 🛡 Zasady przyzn. ›│  Wybierz token      │    │    dostępu           › │
│ ▣  │ ──────────────── │  aby zobaczyć, do   │    │ ──────────────────────│
│    │       (⚿)        │  kogo należy.       │    │         (⚿)            │
│    │ Brak aktywnych   │                     │    │ Brak aktywnych tokenów │
│    │ tokenów          │                     │    │ Aplikacje pojawią się… │
└────┴──────────────────┴─────────────────────┘    └────────────────────────┘
```
- Plusy: układ identyczny w obu zakładkach; Dostęp = „kto ma i kto prosił", Ustawienia = „na jakich zasadach".
- Minusy: klucz urządzenia jest o jeden ekran dalej dla dewelopera (łagodzi to wiersz-link).

### Wariant B — jedna lista z przełącznikiem, zasady jako pozycja listy

Bez zakładek. W panelu listy `SingleChoiceSegmentedButtonRow` „Tokeny / Prośby" i przypięty wiersz „Zasady dostępu" — jego wybór pokazuje przełączniki w panelu szczegółów. Wszystko w jednym układzie list-detail.

```
┌────┬──────────────────┬─────────────────────┐
│    │ Dostęp           │ Zasady dostępu      │
│    │ [Tokeny│Prośby ] │ Zezwalaj na super…  │
│    │▐🛡 Zasady dostępu▌│               (━○)  │
│    │ ──────────────── │ Logowanie kluczem   │
│    │ (lista tokenów)  │ urządzenia    (━○)  │
└────┴──────────────────┴─────────────────────┘
```
- Plusy: zero skakania; zasady zostają w Dostępie.
- Minusy: właściciel lubi zakładki — tu ich nie ma; segmented buttons w roli nawigacji to naciągnięcie wzorca; na telefonie zasady stają się pod-ekranem.

### Wariant C — jedna strona (bez list-detail)

Dostęp jako przewijana strona: karta „Zasady" (dwa przełączniki), „Aktywne tokeny" (lista), „Ostatnie prośby" (5 + „Zobacz wszystkie"). Na tablecie dwie kolumny: zasady + tokeny | prośby. Szczegóły tokenu w `ModalBottomSheet`.
- Plusy: wszystko naraz; dobre na telefonie przy małej liczbie tokenów.
- Minusy: nie skaluje się przy wielu tokenach/prośbach; traci spójność z list-detail w Sprzęcie.

### Rekomendacja

**Wariant A.** Usuwa skakanie przez usunięcie jedynej zakładki o innym układzie i porządkuje znaczenia. Wiersz-link do zasad w panelu listy zostaje (chevron, zgodnie z przyjętą zasadą linków).

---

## 4. Arkusz „Endpointy HTTP"

**Pytanie właściciela: po co to jest i komu służy?** Uczciwie: prawie nikomu.
- Jedyny odbiorca to deweloper integrujący przez REST, który chce przypomnieć sobie ścieżki. Ale lista jest **stała** — identyczna na każdym urządzeniu i w każdej wersji — więc to dokumentacja, nie stan urządzenia; jej miejsce jest w dokumentacji i w `GET /api/describe`.
- Serwisant i operator nic z niej nie mają.
- W obecnej formie (`8e54e221`) ścieżek nie da się nawet skopiować pojedynczo.
- Wprowadziłem ją w rundzie 0, żeby nie zgubić treści z dawnego Dashboardu („Endpoints"). To był zły powód: przeniosłem treść bez pytania, czy jest potrzebna.

Jedyna rzecz z tego arkusza zależna od urządzenia to **adres bazowy** — i ona jest już w wierszu „HTTP REST".

### Wariant A — usunąć arkusz

Wiersz „HTTP REST" przestaje być linkiem: adres w supporting + `IconButton(content_copy)` zamiast chevronu, etykieta „Działa" jak przy pozostałych transportach.
- Plusy: jeden ekran i jeden wzorzec mniej; wiersze transportów stają się jednolite.
- Minusy: deweloper traci ściągę (ma ją w dokumentacji).

### Wariant B — przenieść jako link do dokumentacji

Jak A, a w Ustawienia → Dla programistów wiersz „Dokumentacja API" (`open_in_new`) → strona dokumentacji lub `http://127.0.0.1:8400/api/describe` otwarte w przeglądarce (żywy opis z tego urządzenia).
- Plusy: zawsze aktualne, bez utrzymywania kopii w aplikacji.
- Minusy: zależy od tego, czy `describe` jest czytelny w przeglądarce i dostępny bez tokenu — **nie sprawdziłem**; adres dokumentacji musi podać właściciel.

### Wariant C — zostawić i dopracować

Arkusz zostaje, ale każda pozycja dostaje kopiowanie pełnego URL i przykład `curl`.
- Plusy: użyteczne dla dewelopera na miejscu.
- Minusy: koszt utrzymania dokumentacji w aplikacji dla jednej persony.

### Rekomendacja

**A + B**: usunąć arkusz, wiersz HTTP REST z kopiowaniem adresu, link „Dokumentacja API" w sekcji dla programistów. Jeśli `describe` wymaga tokenu — link prowadzi do dokumentacji w sieci.

---

## 5. Ustawienia serwera (DEV) jako modal

**Problem** (`b093e4ae`). Osobny pełny ekran dla dwóch checkboxów i pola portu; na telefonie 2/3 ekranu puste, na tablecie byłby prawie pusty.

To formularz z zapisem i skutkiem ubocznym (restart serwera), więc potrzebuje jawnego „Zapisz" i „Anuluj".

### Wariant A — full-screen dialog (compact) / dialog (medium, expanded)

Wzorzec M3 dla formularzy: na telefonie full-screen dialog (✕ po lewej, tytuł, „Zapisz" w app barze); od 600dp zwykły dialog (max 560dp) z akcjami „Anuluj / Zapisz i uruchom ponownie" na dole.

```
telefon (full-screen dialog)         tablet (dialog 560dp na scrimie)
┌────────────────────────────┐      ╭──────────────────────────────────╮
│ ✕ Ustawienia serwera Zapisz│      │ Ustawienia serwera [DEV]         │
│ ☐ Użyj własnego portu      │      │ ☐ Użyj własnego portu            │
│   Domyślnie 8400           │      │ ┌ Port ────────────────────────┐ │
│ ┌ Port ──────────────────┐ │      │ │ 8400                         │ │
│ │ 8400                   │ │      │ └──────────────────────────────┘ │
│ └────────────────────────┘ │      │ ☐ Zezwalaj na połączenia z sieci │
│ ☐ Zezwalaj na połączenia   │      │ Zapis restartuje serwer…         │
│   z sieci                  │      │        Anuluj  Zapisz i uruchom… │
│ Zapis restartuje serwer.…  │      ╰──────────────────────────────────╯
└────────────────────────────┘
```
- Plusy: kanoniczny wzorzec M3 dla edycji z zapisem; klawiatura nie zasłania pola; jasne anulowanie.
- Minusy: na telefonie wizualnie niewiele różni się od dzisiejszego ekranu (różnica jest w modelu: ✕ = porzuć zmiany).

### Wariant B — `ModalBottomSheet` na wszystkich rozmiarach

Arkusz z formularzem i przyciskiem „Zapisz i uruchom ponownie" na dole.
- Plusy: lekki, spójny z tym, co właściciel zasugerował; kontekst pod spodem widoczny.
- Minusy: pole tekstowe w arkuszu + klawiatura na ekranie 800dp zostawia mało miejsca (baner ostrzeżenia o sieci się nie zmieści bez przewijania); przesunięcie w dół zamyka arkusz i gubi niezapisane zmiany — M3 odradza arkusze dla formularzy z zapisem; na tablecie arkusz na dole szerokiego ekranu jest daleko od wiersza, który go otworzył.

### Wariant C — rozwinięcie w miejscu

Wiersz „Ustawienia serwera" rozwija formularz w sekcji dla programistów (bez nawigacji), z przyciskiem „Zapisz".
- Plusy: zero przejść.
- Minusy: niezapisane zmiany giną przy przewinięciu/wyjściu bez ostrzeżenia; wydłuża stronę ustawień.

### Rekomendacja

**Wariant A.** To jest dokładnie przypadek, dla którego M3 ma full-screen dialog. Arkusz (B) zostawiłbym dla treści tylko do odczytu. Przy zamknięciu z niezapisanymi zmianami: dialog „Odrzucić zmiany?".

---

## 6. Web demo — bliżej

**Problem** (`62cc7212`, `26ed4ea9`). „Otwórz demo w przeglądarce" jest w dwóch miejscach, oba daleko: na samym dole Połączeń (pod oznaczeniem DEV, choć demo nie jest funkcją deweloperską — to dziś jedyny sposób przetestowania sprzętu) i w Ustawieniach pod „O aplikacji". Najkrótsza droga: 2 tapnięcia + przewinięcie.

### Wariant A — wiersz w karcie „Połącz" na Przeglądzie

Pod adresami WebSocket/HTTP wiersz-link „Wypróbuj w demo" (`open_in_new`), widoczny tylko przy działającym serwisie. 1 tap z ekranu startowego.
```
│┌ Połącz ──────────────────┐│
││ ws://127.0.0.1:8400/ws  ⧉││
││ http://127.0.0.1:8400/… ⧉││
││ ↗ Wypróbuj w demo       › ││
││   hal.duma.dev            ││
│└──────────────────────────┘│
```
- Plusy: jest tam, gdzie adresy, których demo używa; nie dodaje nowego elementu nawigacji.
- Minusy: wydłuża kartę; na telefonie karta „Połącz" bywa pod zgięciem, gdy jest dużo ostrzeżeń (po punkcie 2 będzie ich mało).

### Wariant B — akcja w app barze Przeglądu

`IconButton(open_in_new)` z etykietą dostępności „Otwórz demo" obok zębatki; na szerokim ekranie `TextButton("Demo")`.
- Plusy: zawsze widoczne, 1 tap.
- Minusy: ikona bez tekstu jest nieczytelna na telefonie; app bar na tablecie ma już status, Stop i zębatkę.

### Wariant C — „Testuj" w kontekście sprzętu

W szczegółach interfejsu/pluginu przycisk „Testuj w demo" otwierający demo od razu na danym urządzeniu.
- Plusy: najtrafniejsze — test tam, gdzie się o nim myśli.
- Minusy: wymaga, by demo przyjmowało parametr (deep link do metody/interfejsu) — **nie wiem, czy przyjmuje**; do sprawdzenia.

### Rekomendacja

**Wariant A teraz**, plus skrót aplikacji „Otwórz demo" (długie przytrzymanie ikony) i przycisk w dużym widżecie zamiast drugiego wiersza w Ustawieniach. Wiersz w Połączeniach i w „O aplikacji" usunąć (duplikaty). Wariant C później, jeśli demo obsłuży parametr. Demo zostaje dostępne także poza buildem DEV — to narzędzie testowe, nie deweloperskie.

---

## 7. Ustawienia

**Problem** (`26ed4ea9`). Jedna strona miesza cztery różne rzeczy: jednorazową konfigurację urządzenia (uprawnienia), preferencję (widżet), informacje (wersja, kompilacja) i akcje (demo, raport). Właściciel: „uprawnienia miały być pogrupowane gdzie indziej".

**Gdzie naprawdę należą uprawnienia?** Mają trzy punkty wejścia i jedno miejsce stałe:
- **Onboarding** — pierwsze nadanie.
- **„Wymaga uwagi"** — gdy czegoś brakuje; wiersz-link.
- **Miejsce stałe** — tam prowadzą oba powyższe i tam się wraca, żeby sprawdzić stan. To musi być osobny, nazwany ekran („Urządzenie i uprawnienia"), nie pierwsza sekcja wspólnej strony — bo linki z Przeglądu potrzebują konkretnego celu, a strona zbiorcza będzie rosła (filtr klawiatury, stan „Zablokowane", język, kafel).

### Wariant A — hub z podstronami

Ustawienia to krótka lista grup; każda grupa ma podsumowanie stanu w wierszu (zasada z koncepcji A) i otwiera podstronę. Na tablecie dwa panele: lista grup | wybrana grupa.

```
telefon                               tablet (dwa panele)
┌────────────────────────────┐       ┌──────────────────┬───────────────────────────┐
│ ← Ustawienia               │       │ Ustawienia       │ Bezpieczeństwo            │
│ 📱 Urządzenie i uprawnienia│       │ 📱 Urządzenie i… │ Prośby o dostęp           │
│    Wszystko przyznane      │       │▐🛡 Bezpieczeństwo▌│ Zezwalaj na uprawnienia   │
│ 🛡 Bezpieczeństwo          │       │ ▦ Widżet i kafel │ super w prośbach    (━○)  │
│    Super: wył. · Klucz: wył│       │ ‹› Dla programis…│ Klucz urządzenia          │
│ ▦ Widżet i kafel           │       │ ⓘ O aplikacji    │ Logowanie kluczem   (━○)  │
│    Prośby na widżecie: wł. │       │                  │                           │
│ ‹› Dla programistów [DEV]  │       │                  │                           │
│    Port 8400 · tylko lokal.│       │                  │                           │
│ ⓘ O aplikacji              │       │                  │                           │
│    0.0.14-ui-preview8 (24) │       │                  │                           │
└────────────────────────────┘       └──────────────────┴───────────────────────────┘
```
Zawartość grup:
- **Urządzenie i uprawnienia**: Powiadomienia, Wyświetlanie nad innymi aplikacjami, Filtr klawiatury (gdy dotyczy), Język próśb o dostęp (#3).
- **Bezpieczeństwo**: Zezwalaj na uprawnienia super w prośbach; Logowanie kluczem urządzenia + klucz (zamaskowany). Przeniesione z Dostęp → Logowanie.
- **Widżet i kafel**: Pokazuj ostatnie prośby na widżecie; (później) dodaj widżet / kafel.
- **Dla programistów** (tylko DEV, plakietka): Ustawienia serwera (dialog z punktu 5), Dokumentacja API (punkt 4).
- **O aplikacji**: wersja, kompilacja, Raport diagnostyczny, licencje. Raport jest tu, a nie w „Dla programistów", bo służy wsparciu także w buildzie stable.
- Plusy: każda grupa ma jedno znaczenie i stały adres dla linków; stan widać bez wchodzenia; na tablecie dwa panele wykorzystują ekran.
- Minusy: jeden tap więcej do każdego ustawienia na telefonie; pięć wierszy dla ~10 ustawień to dużo struktury.

### Wariant B — jedna strona, uporządkowane sekcje

Jak dziś, ale w kolejności i z nagłówkami z wariantu A; bez podstron.
- Plusy: najtańsze; wszystko na jednym ekranie.
- Minusy: strona urośnie po przeniesieniu Bezpieczeństwa i sekcji dla programistów (ok. 14 wierszy); linki z Przeglądu muszą przewijać do sekcji; na tablecie jedna wąska kolumna.

### Wariant C — uprawnienia poza Ustawieniami, na Przeglądzie

Stała karta „Konfiguracja urządzenia" na Przeglądzie (zwinięta do jednego wiersza „Wszystko przyznane ✓", rozwijana), Ustawienia bez uprawnień.
- Plusy: stan konfiguracji zawsze na ekranie głównym.
- Minusy: stały element dla czegoś, co robi się raz; dubluje „Wymaga uwagi"; Przegląd znowu rośnie.

### Rekomendacja

**Wariant A.** Współgra z punktami 3–6: Logowanie ma dokąd trafić (Bezpieczeństwo), serwer i dokumentacja mają sekcję (Dla programistów), demo wychodzi na Przegląd, a „Wymaga uwagi" dostaje stałe cele. Na telefonie koszt jednego tapnięcia jest akceptowalny dla ustawień jednorazowych.

Uwaga do nawigacji: Ustawienia zostają za zębatką (nie piąta destynacja) — po tych zmianach to nadal miejsce odwiedzane rzadko.

---

## Łączna rekomendowana architektura

| Obszar | Dziś | Po zmianach |
|---|---|---|
| **Przegląd** | karta statusu; „Wymaga uwagi" z 4 ostrzeżeniami o interfejsach; Połącz; podsumowania | zatrzymany → wyśrodkowany hero (1A); „Wymaga uwagi" tylko realne problemy (2); karta Połącz z wierszem „Wypróbuj w demo" (6A); podsumowanie Sprzętu „2 z 6 interfejsów dostępne · 7 pluginów działa" |
| **Sprzęt** | Pluginy 25 \| Interfejsy 6; chipy Aktywne / Problemy 10 / Eksperymentalne; czerwone „Brak dostawcy" | te same zakładki; Pluginy w sekcjach Działa / Można podłączyć / Nie dla tego urządzenia (zwinięte); Interfejsy: Dostępne / Niedostępne na tym urządzeniu; bez czerwieni dla braku sprzętu (2B+C) |
| **Połączenia** | Polecenia, Zdarzenia, Programistyczne (serwer, demo); arkusz endpointów | tylko transporty: Polecenia i Zdarzenia; wiersz HTTP REST z kopiowaniem adresu; bez arkusza (4A), bez sekcji Programistyczne |
| **Dostęp** | Tokeny \| Logowanie \| Prośby | Tokeny \| Prośby, obie list-detail; wiersz-link „Zasady przyznawania dostępu" (3A) |
| **Ustawienia** | jedna strona: uprawnienia, widżet, o aplikacji, demo, raport | hub: Urządzenie i uprawnienia · Bezpieczeństwo · Widżet i kafel · Dla programistów (DEV) · O aplikacji; dwa panele na tablecie (7A); Ustawienia serwera jako full-screen dialog / dialog (5A) |

Cele linków „Wymaga uwagi" po zmianach: uprawnienia i filtr klawiatury → Ustawienia → Urządzenie i uprawnienia; sieć LAN → Ustawienia → Dla programistów → Ustawienia serwera; aplikacja-plugin nie połączyła się → Sprzęt → Pluginy; wszyscy gotowi dostawcy wyłączeni → Sprzęt → Interfejsy → interfejs.

**Co wymaga backendu:** tylko poziom 3 z punktu 2 (podnoszenie „brak dostawcy" po faktycznej próbie wywołania). Poziom 2 (tokeny z uprawnieniem do interfejsu) korzysta z danych, które UI już ma.

**Do sprawdzenia przed wdrożeniem:** czy `/api/describe` otwiera się w przeglądarce bez tokenu (4B); czy demo przyjmuje parametr interfejsu/metody (6C); adres dokumentacji API.

**Wpływ na wcześniejsze dokumenty** (sekcje 6.x specyfikacji zostają w wersji sprzed rundy 9; runda 9 ma pierwszeństwo, zob. „Historia zmian”): `specyfikacja.md` 6.1 (lista pozycji attention i stan Stopped), 6.2 (arkusz endpointów, sekcja Development), 6.3/6.5 (sekcje i etykiety), 6.7–6.9 (zakładki Dostępu, Ustawienia), tabela statusów w 5.1 („Not supported" z Error na neutralny); `usprawnienia.md` #13b (plakietki kafli urządzeń) i tabela celów deep linków.

---

## Makiety do wyrenderowania

Telefon 360×800dp, tablet 1280×800dp, motyw ciemny. Dane realne: 25 pluginów — 7 działa, 3 niepodłączone (Dymo M10: USB Scale `dymo.m10`; MSR605X: Magnetic Card Reader/Writer `msr605x`; Sunmi: Status Light (FLEX 3) `sunmi.statuslight`), 7 nieobsługiwanych (ze zrzutu znam: Sunmi: Cash Drawer `sunmi.printerx.drawer`, Sunmi: Customer Screen `sunmi.screen`; pozostałe 5 i listę 7 działających wziąć z danych urządzenia), 8 eksperymentalnych. Interfejsy: Skaner kodów kreskowych `barcodeScanner` (domyślny Sunmi: Scanner (Built In), 1 z 3 gotowy), Demo `demo` (domyślny [Demo] Alpha (uppercase), 2 z 2), Czytnik kart magnetycznych `magneticCardReader` (0 z 2; MSR605X niepodłączony), Drukarka `printer` (0 z 1; nic jej nie dostarcza na tym urządzeniu), Waga `scale` (0 z 1; Dymo M10 niepodłączona), Światło `light` (0 z 2; Sunmi: Status Light niepodłączony). Tokenów 0. Uprawnienia przyznane. Wersja `0.0.14-ui-preview8 (24)`, „Sunmi · Development".

| Plik | Co pokazuje |
|---|---|
| [`R9-01-overview-stopped-phone-dark.png`](img/round9/R9-01-overview-stopped-phone-dark.png) | 1A: hero na środku — ikona stop w kółku 96dp, „Serwis jest zatrzymany", zdanie, przycisk „Uruchom serwis", „Zatrzymany przez Ciebie dziś o 16:12", „Po restarcie urządzenia uruchomi się sam."; brak karty attention |
| [`R9-02-overview-stopped-tablet-dark.png`](img/round9/R9-02-overview-stopped-tablet-dark.png) | 1A na tablecie: rail, app bar z „Zatrzymany" + „Uruchom serwis", hero w kolumnie 480dp na środku |
| [`R9-03-overview-running-phone-dark.png`](img/round9/R9-03-overview-running-phone-dark.png) | 2 + 6A: karta „Działa · 127.0.0.1:8400"; **bez** karty „Wymaga uwagi" (nic nie spełnia nowej definicji problemu); karta Połącz z wierszem „Wypróbuj w demo · hal.duma.dev"; podsumowania: Sprzęt „2 z 6 interfejsów dostępne · 7 pluginów działa", Dostęp „Brak tokenów", Połączenia |
| [`R9-04-hardware-plugins-phone-dark.png`](img/round9/R9-04-hardware-plugins-phone-dark.png) | 2B: zakładki „Pluginy 25 \| Interfejsy 6"; sekcje „Działa · 7" (2–3 wiersze widoczne), „Można podłączyć · 3" z etykietą neutralną „Niepodłączony", nagłówek zwinięty „Nie dla tego urządzenia · 7 ⌄"; chip „Eksperymentalne 8"; bez chipu Problemy |
| [`R9-05-hardware-interfaces-phone-dark.png`](img/round9/R9-05-hardware-interfaces-phone-dark.png) | 2C: „Dostępne · 2" (Skaner kodów kreskowych, Demo) i „Niedostępne na tym urządzeniu · 4" z neutralnym supporting („Podłącz MSR605X: Magnetic Card Reader/Writer", „Nic jej nie dostarcza na tym urządzeniu", „Podłącz Dymo M10: USB Scale", „Podłącz Sunmi: Status Light (FLEX 3)"); bez czerwonych etykiet |
| [`R9-06-access-tokens-tablet-dark.png`](img/round9/R9-06-access-tokens-tablet-dark.png) | 3A: zakładki „Tokeny 0 \| Prośby"; w panelu listy wiersz „Zasady przyznawania dostępu ›" i stan pusty; panel szczegółów „Wybierz token" |
| [`R9-07-settings-hub-phone-dark.png`](img/round9/R9-07-settings-hub-phone-dark.png) | 7A: pięć wierszy z podsumowaniami („Wszystko przyznane", „Super: wył. · Klucz: wył.", „Prośby na widżecie: wł.", „Port 8400 · tylko lokalne" + DEV, „0.0.14-ui-preview8 (24)") |
| [`R9-08-settings-security-tablet-dark.png`](img/round9/R9-08-settings-security-tablet-dark.png) | 7A dwa panele: lista grup z zaznaczonym „Bezpieczeństwo"; po prawej dwa przełączniki (oba wyłączone) z opisami z obecnej zakładki Logowanie |
| [`R9-09-server-settings-phone-dark.png`](img/round9/R9-09-server-settings-phone-dark.png) | 5A: full-screen dialog — ✕, „Ustawienia serwera" + DEV, „Zapisz" (nieaktywne); checkbox „Użyj własnego portu / Domyślnie 8400", pole Port (wyłączone, 8400), checkbox „Zezwalaj na połączenia z sieci", tekst o restarcie |
| [`R9-10-server-settings-tablet-dark.png`](img/round9/R9-10-server-settings-tablet-dark.png) | 5A: dialog 560dp na scrimie nad Ustawienia → Dla programistów (dwa panele), akcje „Anuluj / Zapisz i uruchom ponownie" |

---

## Makiety: podgląd

Makiety zaakceptowanych rozwiązań (telefon 360×800dp, tablet 1280×800dp, motyw ciemny).

<table>
<tr><th>1A Zatrzymany</th><th>1A Zatrzymany nieoczekiwanie</th><th>2 + 6A Przegląd, działa</th><th>2B Sprzęt, Pluginy</th><th>2C Sprzęt, Interfejsy</th><th>7A Hub Ustawień</th></tr>
<tr>
<td><img src="img/round9/R9-01-overview-stopped-phone-dark.png" width="160"></td>
<td><img src="img/round9/R9-V-stopped-A-unexpected-phone-dark.png" width="160"></td>
<td><img src="img/round9/R9-03-overview-running-phone-dark.png" width="160"></td>
<td><img src="img/round9/R9-04-hardware-plugins-phone-dark.png" width="160"></td>
<td><img src="img/round9/R9-05-hardware-interfaces-phone-dark.png" width="160"></td>
<td><img src="img/round9/R9-07-settings-hub-phone-dark.png" width="160"></td>
</tr>
</table>

| Zatrzymany, tablet | Dostęp, dwie zakładki (3A) | Dostęp, pusto | Ustawienia → Bezpieczeństwo (7A) |
|---|---|---|---|
| <img src="img/round9/R9-02-overview-stopped-tablet-dark.png" width="300"> | <img src="img/round9/R9-06-access-tokens-tablet-dark.png" width="300"> | <img src="img/round9/R9-06b-access-tokens-empty-tablet-dark.png" width="300"> | <img src="img/round9/R9-08-settings-security-tablet-dark.png" width="300"> |

### Warianty niewybrane (do porównania)

| Stopped B | Stopped C | Hardware A (filtry) | Hardware C (Interfejsy pierwsze) |
|---|---|---|---|
| <img src="img/round9/R9-V-stopped-B-phone-dark.png" width="160"> | <img src="img/round9/R9-V-stopped-C-phone-dark.png" width="160"> | <img src="img/round9/R9-V-hardware-A-phone-dark.png" width="160"> | <img src="img/round9/R9-V-hardware-C-phone-dark.png" width="160"> |

| Access B (jedna lista) | Access C (jedna strona) | Ustawienia serwera jako dialog, telefon (odrzucone) | Ustawienia serwera jako dialog, tablet (odrzucone) |
|---|---|---|---|
| <img src="img/round9/R9-V-access-B-tablet-dark.png" width="240"> | <img src="img/round9/R9-V-access-C-tablet-dark.png" width="240"> | <img src="img/round9/R9-09-server-settings-phone-dark.png" width="160"> | <img src="img/round9/R9-10-server-settings-tablet-dark.png" width="240"> |
