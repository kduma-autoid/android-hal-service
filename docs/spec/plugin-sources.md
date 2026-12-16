# Źródła i kandydaci pluginów

Jeden logiczny plugin (`pluginId`) może być dostępny z kilku źródeł naraz. `PluginRegistry` trzyma dla
każdego `pluginId` **slot** ze wszystkimi wykrytymi kandydatami i aktywuje dokładnie jedną implementację.
Pozostałe są pamiętane (metadane), ale nie utrzymują działającej usługi. Powiązane:
[`plugin-contract.md`](plugin-contract.md) (metadane wydania, AIDL), [`system-methods.md`](system-methods.md)
(obiekt `implementation`, event `system.plugins.changed`).

## Źródła i identyfikatory

| Źródło | Znaczenie | `sourceId` |
|--------|-----------|------------|
| `BUILT_IN` | plugin wkompilowany w HAL Service | `builtin:<nazwa klasy>` |
| `EXTERNAL` | samodzielny bundle APK | `ComponentName.flattenToShortString()` usługi |
| `APP_EMBEDDED` | plugin udostępniony przez aplikację używającą SDK | j.w. |

Kandydat ma stan: `DISCOVERED` → `INSPECTING` → `STANDBY` / `UNSUPPORTED` / `FAILED`, a aktywny jest `ACTIVE`
(`ACTIVATING` — wybrany, ale jeszcze bindowany; `REMOVED` — usunięty, znika ze slotu). Kandydat
niewspierany na urządzeniu (`isSupported() == false`) lub bez żadnego API w tym buildzie jest
`UNSUPPORTED`: nie bierze udziału w wyborze i nie jest trzymany jako binding.

## Metadane w manifeście

Odczytywane przy wykrywaniu, bez bindowania (zastępują odpowiedź usługi tylko do czasu, aż ta odpowie):

| `<meta-data>` | Znaczenie |
|---------------|-----------|
| `plugin.id` | wymagane; usługa bez niego nie jest kandydatem |
| `plugin.source` | `app_embedded` → `APP_EMBEDDED`; każda inna wartość lub brak → `EXTERNAL` |
| `plugin.version` | `HalPlugin.version` (int) |
| `plugin.build.versionCode` | numer wydania biblioteki (long jako tekst) |
| `plugin.build.versionName` | wersja do wyświetlenia |
| `plugin.label` | nazwa do UI; domyślnie etykieta aplikacji |

Inspekcja = bind i odczyt `pluginId`, `version`, `isSupported`, metadanych wydania, wersji kontraktu i
deskryptora — **bez** `initialize`. Gdy usługa odpowie innym `pluginId` niż deklaruje manifest, ufamy
usłudze, a kandydat przechodzi do slotu tego id.

## Ranking

Z kandydatów odpadają niewspierani, niezgodni z kontraktem, niedostępni (`connectable = false`) i w złym
stanie (np. `FAILED`). Pozostałych sortujemy:

1. źródło preferowane przez użytkownika,
2. posiadanie metadanych wydania (przed implementacjami bez nich),
3. wyższy `buildVersionCode` (bez metadanych: wyższe `HalPlugin.version`),
4. źródło: `BUILT_IN` < `EXTERNAL` < `APP_EMBEDDED`,
5. `sourceId` rosnąco.

Przykład (wydania AAR; „—” = brak kandydata):

| HAL | Bundle | POS | Warehouse | Aktywna |
|----:|-------:|----:|----------:|---------|
| 20 | 19 | 18 | 17 | HAL |
| 20 | 21 | 18 | 17 | Bundle |
| 20 | 21 | 22 | 17 | POS |
| 20 | 20 | 20 | 20 | HAL |
| — | 20 | 20 | 20 | Bundle |
| — | — | 20 | 20 | wg `sourceId` (POS) |
| 20 | 19 | 22 | 17 | Bundle, gdy ręcznie preferowany |

Wynik jest taki sam niezależnie od kolejności wykrycia, rejestracji i zakończenia bindowania.

## Preferencje

Ręczny wybór implementacji jest trwały (`SharedPreferences` `implementation_preferences`: `pluginId` →
`sourceId`). Jeżeli preferowane źródło zniknie, HAL wybiera najlepszą dostępną alternatywę, a gdy źródło
wróci — automatycznie do niego wraca. Ustawienie preferencji na kandydata w stanie `FAILED` ponawia go raz
(→ `INSPECTING`), więc użytkownik może go odzyskać bez reinstalacji.

`setPluginAvailable(false)` dotyczy *logicznego* pluginu (wyklucza go z wyboru interfejsu) i nie zmienia
implementacji.

## Przełączanie, awarie, timeout, śmierć procesu

- Zmiana implementacji najpierw zwalnia poprzednią (unieważnienie tokenu inicjalizacji, `dispose`,
  zdjęcie z indeksów), potem inicjalizuje następną. Spóźnione callbacki starej są odrzucane. Dla kopii spoza
  procesu HAL (bundle, aplikacja z SDK) samo `dispose` odłącza tylko callback, więc zwolnienie urządzenia jest
  **potwierdzane** (kontrakt v3, [`plugin-contract.md`](plugin-contract.md)): HAL woła
  `releaseForHandover` na poprzedniej kopii (wątek pomocniczy, nie główny) i inicjalizuje następcę dopiero po
  potwierdzeniu — `RELEASED`, albo gdy proces providera zniknął (nic nie trzyma urządzenia). Dotyczy każdej
  zmiany z zewnętrzną poprzednią kopią, także zewnętrzna → wbudowana; wbudowana → zewnętrzna zwalnia się
  synchronicznie w procesie. W trakcie zwalniania slot nic nie obsługuje, a kolejne `reselect` nic nie
  aktywuje; po zakończeniu slot wybiera ponownie, więc następca to *aktualnie* najlepszy kandydat (może to
  być znów poprzednia kopia, jeśli np. użytkownik ją przypiął albo następca zniknął).
  Świadomy koszt: w tym oknie logiczny plugin i jego interfejsy nie są routowane (wywołania dostają
  `not_found`/niedostępność, a `system.describe` go nie wymienia), dopóki następca nie zostanie zainicjalizowany;
  okno trwa zwykle milisekundy, a co najwyżej `handoverTimeoutMs`.
- **Starsze bundle (kontrakt < 3)** nie umieją potwierdzić: HAL odpina je (`unbindService`) przed inicjalizacją
  następcy. To best effort (zwolnienie jest tylko zainicjowane); bundle bez `releaseForHandover` zwalnia
  urządzenie dopiero po zniszczeniu swojego Service.
- **Timeout zwolnienia** (`handoverTimeoutMs`, 7 s; provider dostaje o 0,5 s mniej, a hostowany czeka do 5 s na
  wykonania w toku): HAL **nie** blokuje się na zawsze. Po terminie poprzednia kopia dostaje
  `lastError = "release not confirmed after N ms"`, jest odpinana (`unbindService` to ostatnia deska
  ratunku), a następca startuje mimo to (*fail open*: zawieszonego procesu providera HAL nie zabije, a martwy
  slot byłby gorszy). Wyjątek od litery §5.4 jest świadomy; jeśli urządzenie naprawdę nadal jest zajęte,
  `initialize` następcy kończy się błędem i raport inicjalizacji (zob. wyżej) przełącza na kopię, która je
  trzyma. Odpowiedź providera `2` (jego własny timeout) jest traktowana tak samo.
- **Wyjątek providera i zdarzenia starej kopii.** `RuntimeException` (np. `SecurityException`) z
  `releaseForHandover` providera jest traktowany jak zwolnienie (fail-open, jak timeout). Zdarzenia emitowane
  przez starą kopię w oknie hand-overu (np. z wykonań, które jeszcze się kończą, do 5 s u hostowanych) są
  odrzucane, bo jej kontekst nie jest już bieżący.
- **Nieudana inicjalizacja** przechodzi przez to samo potwierdzone zwolnienie: kopia, której `initialize` się
  nie powiodło, zachowuje powiązanie do czasu hand-overu, więc starsza kopia startuje dopiero po jej
  zwolnieniu (tak samo gdy aktywny kandydat przestaje się kwalifikować, a jego proces żyje). Martwy provider
  liczy się jako zwolniony od razu.
- **Ogłoszenia** (`system.plugins.changed`) pozostają bez zmian: `implementation` jest emitowane raz, po
  aktywacji następcy; oczekiwanie na zwolnienie wstrzymuje `disconnected` tak jak oczekiwanie na bind
  zastępcy, a przerwana zmiana (następca zniknął, a poprzednia wraca) nie emituje nic.
- **Poza zasięgiem HAL** (dokumentowane, nie do zamknięcia po stronie HAL): HAL nie widzi lokalnej kopii aplikacji
  działającej offline; kopia hostowana może po hand-oferze zostać odzyskana przez lokalny `execute` aplikacji
  z nieaktualnym katalogiem (zob. [`android-client-sdk.md`](android-client-sdk.md)).
- Bundle wybrany, ale odpięty, jest bindowany z wyprzedzeniem (poprzednia implementacja obsługuje, aż
  nowa się połączy). Gdy w tym czasie nikt nie obsługuje pluginu (np. aktywny bundle padł), tymczasowo
  obsługuje go najlepszy kandydat, który jest już połączony (zwykle wbudowany z rezerwy).
- Odmowa bindowania, `SecurityException`, pusty binding, `onBindingDied`, wyjątek samego pluginu w
  `initialize`/odczycie → `FAILED` z `lastError`; wybierany jest następny kandydat. Dotyczy to także
  `initialize()` wykonywanego asynchronicznie u providera (hostowany SHARED, wątek główny bundla): jego
  porażka dociera do HAL jako `IPluginContext.onInitialized(false, powód)` (kontrakt v3, zob.
  [`plugin-contract.md`](plugin-contract.md)), a kandydat dostaje `FAILED` z
  `lastError = "initialization failed: <powód>"`. To co innego niż brak sprzętu: plugin, który się
  zainicjalizował i woła `setPluginAvailable(false)`, nie przełącza kopii (wyżej). Reguła dla autora:
  `initialize()` rzuca = błąd startu (przełączenie); brak sprzętu = `setPluginAvailable(false)` i normalny
  powrót. `FAILED` jest lepki (do zmiany pakietu albo ponowienia w preferencjach). Zdarzenia: gdy nowsza
  kopia pada zaraz po aktywacji, klienci dostają `implementation(nowsza)`, a po przełączeniu
  `implementation(starsza)` (HAL nie wstrzymuje ogłoszenia do czasu raportu). `FAILED` jest ponawiany
  po zmianie pakietu (instalacja, aktualizacja, włączenie) albo przez wybór go w preferencjach.
- **Timeout**: kandydat `INSPECTING`/`ACTIVATING`, którego usługa nie odpowiada w `bindTimeoutMs`
  (domyślnie 10 s), dostaje `FAILED` z `lastError = "bind timeout"`, a slot wybiera ponownie.
- **Śmierć procesu**: `onServiceDisconnected` oraz wyjątek `RemoteException` / `DeadObjectException` w trakcie
  inspekcji, `getCapabilities` lub `initialize` to nie awaria pluginu. Binding zostaje (Android połączy
  ponownie), kandydat dostaje `connectable = false`, a pluginu obsługuje następny. Po ponownym połączeniu
  kandydat jest sprawdzany/aktywowany od nowa i — jeśli jest najlepszy — wraca (plan §5.5).
- Usunięcie pakietu usuwa kandydata; aktualizacja pakietu sprawdza wszystkich jego kandydatów ponownie.
  Wyłączenie HAL (`disconnectAll`) w trakcie zwalniania kasuje hand-over i nie ogłasza niczego.

## Zmiana zachowania: starsze bundle bez metadanych

Dawniej bundle `EXTERNAL` zawsze wygrywał z wbudowanym pluginem o tym samym id. Teraz o wyniku decyduje
wydanie. Bundle zbudowany **bez** nowych metadanych (starszy `hal-contract`, brak `HalBuildInfo`) przegrywa
z wbudowanym pluginem, który metadane ma, a przy remisie wersji (`HalPlugin.version`) wygrywa wbudowany.

Autor bundla odzyskuje pierwszeństwo, budując go na nowym `hal-contract`: generuje on klasę
`<namespace>.HalBuildInfo` (z `projectVersionCode` / `projectVersion`), którą wtyczka zgłasza przez
`getMetadataJson()` (kontrakt AIDL v2). Wystarczy wtedy podnosić `projectVersionCode` przy każdym wydaniu —
nowszy bundle wygrywa niezależnie od źródła. Wersja aplikacji hosta nie ma znaczenia.
