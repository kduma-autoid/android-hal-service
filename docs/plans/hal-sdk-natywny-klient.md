# HAL SDK — natywny klient, integracje mobilne i hybrydowa architektura pluginów

## 1. Cel projektu

Budujemy uniwersalne SDK do komunikacji z HAL Service dla aplikacji Android, Expo i Capacitor.

SDK umożliwi tworzenie aplikacji działających w trzech konfiguracjach:

- **Remote** — wszystkie operacje wykonywane przez zainstalowany HAL Service.
- **Standalone** — aplikacja posiada wkompilowane pluginy sprzętowe i działa samodzielnie.
- **Hybrid** — aplikacja korzysta zarówno z własnych pluginów, jak i urządzeń udostępnianych przez HAL Service.

Dodatkowo aplikacja będzie mogła udostępniać swoje wkompilowane pluginy innym aplikacjom za pośrednictwem HAL Service.

Kod korzystający z SDK pozostanie taki sam niezależnie od miejsca wykonania komendy.

### Obsługiwane platformy

| Platforma | Komendy | Zdarzenia | Wbudowane pluginy | Udostępnianie pluginów |
|---|---|---|---|---|
| Android Kotlin | AIDL | AIDL | Tak | Tak |
| Android Java | AIDL | AIDL | Tak | Tak |
| Expo Android | AIDL | AIDL | Tak | Tak |
| Expo Web | HTTP | WebSocket | — | — |
| Capacitor Android | AIDL | AIDL | Tak | Tak |
| Capacitor Web | HTTP | WebSocket | — | — |

### Poza zakresem

- Nowe typowane wrappery poszczególnych urządzeń.
- Natywne SDK dla iOS.
- System podpisywania i autoryzacji źródeł pluginów.
- Dynamiczne pobieranie i instalowanie bibliotek AAR.
- Kompatybilność z dotychczasowym klienckim AIDL v1.
- Trwałe kolejkowanie komend i zdarzeń.

Istniejące fasady TypeScript pozostają dostępne i powinny współpracować z nowymi transportami.

---

## 2. Architektura systemu

```mermaid
flowchart TB
    subgraph Applications["Aplikacje klienckie"]
        Kotlin["Android Kotlin"]
        Java["Android Java"]
        Expo["Expo"]
        Capacitor["Capacitor"]
    end

    subgraph JS["TypeScript SDK"]
        TS["HalClient"]
        NT["Native Transport"]
        WT["Web Transport"]
        TS --> NT
        TS --> WT
    end

    subgraph Android["Android SDK"]
        Bridge["Expo / Capacitor Bridge"]
        SDK["HalClient"]
        Router["Provider Resolver"]
        AIDL["AIDL Client"]
        Host["Embedded Plugin Host"]
        Export["Plugin Service"]
        Local["Wkompilowane pluginy AAR"]

        Bridge --> SDK
        SDK --> Router
        Router --> AIDL
        Router --> Host
        Host --> Local
        Export --> Host
    end

    subgraph HAL["HAL Service"]
        Server["AIDL v2 / HTTP / WS"]
        Registry["Plugin Registry"]
        Selection["Implementation Resolver"]
        BuiltIn["Built-in Plugins"]
        External["External Bundles"]

        Server --> Registry
        Registry --> Selection
        Selection --> BuiltIn
        Selection --> External
    end

    Kotlin --> SDK
    Java --> SDK
    Expo --> TS
    Capacitor --> TS
    NT --> Bridge
    WT --> Server
    AIDL --> Server
    Selection --> Export
```

### Główne zasady

1. Jeden wspólny silnik natywny Android dla wszystkich integracji.
2. Jedna implementacja Web współdzielona przez Expo i Capacitor.
3. Oddzielenie wyboru urządzenia od wyboru implementacji sterownika.
4. Jedna aktywna implementacja danego pluginu w HAL.
5. Możliwość działania lokalnego bez instalacji HAL Service.
6. Automatyczne wykrywanie zmian dostępności urządzeń.
7. Zachowanie istniejącego protokołu komend i zdarzeń JSON.

---

## 3. Struktura modułów

### Android

```text
clients/
└── android/
    ├── hal-client-contract/
    ├── hal-client-core/
    ├── hal-client-aidl/
    ├── hal-client-routing/
    ├── hal-client-embedded/
    ├── hal-client-provider/
    ├── hal-client/
    └── example/

shared/
└── hal-routing-core/
```

| Moduł | Odpowiedzialność |
|---|---|
| `hal-client-contract` | Kontrakt AIDL v2 i modele przesyłane przez Binder |
| `hal-client-core` | Publiczne interfejsy, modele, błędy, sesje i autoryzacja |
| `hal-client-aidl` | Połączenie z usługą, wykonywanie komend, callbacki i reconnect |
| `hal-client-routing` | Routing lokalny i zdalny oraz scalanie katalogów |
| `hal-client-embedded` | Środowisko uruchamiania lokalnych `HalPlugin` |
| `hal-client-provider` | Eksport pluginów przez Android Service |
| `hal-client` | Gotowe API Kotlin i Java |
| `hal-routing-core` | Wspólne dla usługi i SDK algorytmy wyboru providerów |

Biblioteki publikujemy w grupie Maven `dev.duma.android.hal`.

Podstawowy klient nie wymaga dołączenia środowiska pluginów ani bibliotek producentów. Obsługa wbudowanych pluginów będzie opcjonalna.

### TypeScript

Rozszerzamy istniejące monorepozytorium.

```text
clients/ts/
├── packages/
│   ├── common/
│   ├── hal-client/
│   ├── transport-http/
│   ├── transport-ws/
│   ├── transport-native/         [nowy]
│   ├── hal-client-expo/          [nowy]
│   ├── hal-client-capacitor/     [nowy]
│   └── ...
├── example/
├── example-expo/                 [nowy]
└── example-capacitor/            [nowy]
```

Nowe pakiety npm:

- `@kduma-autoid/hal-client-transport-native`
- `@kduma-autoid/hal-client-expo`
- `@kduma-autoid/hal-client-capacitor`

Zachowujemy obecne interfejsy `IHalClient`, `ICommandTransport`, `IEventTransport`, `IAuthTransport` oraz `IConnectable`. Rozszerzamy je tam, gdzie wymagają tego routing hybrydowy i zarządzanie sesjami.

---

## 4. Model pluginów i implementacji

Wprowadzamy trzy niezależne poziomy identyfikacji.

| Poziom | Identyfikator | Przykład |
|---|---|---|
| Interfejs sprzętowy | `interfaceId` | `printer` |
| Logiczny plugin | `pluginId` | `sunmi.printerx.printer` |
| Konkretna implementacja | `sourceId` | `com.example.pos/.PrinterService` |

Jeden interfejs może posiadać wiele pluginów. Jeden plugin może występować w wielu aplikacjach i wersjach.

```mermaid
flowchart TD
    Printer["printer"]

    Printer --> Sunmi["sunmi.printerx.printer"]
    Printer --> Epson["epson.printer"]
    Printer --> USB["generic.usb.printer"]

    Sunmi --> S1["HAL Service · v17"]
    Sunmi --> S2["Sunmi Bundle · v19"]
    Sunmi --> S3["POS App · v21"]
    Sunmi --> S4["Warehouse App · v18"]

    Epson --> E1["Epson Bundle · v12"]
    USB --> U1["HAL Service · v20"]

    style S3 fill:#15803d,color:#fff
    style E1 fill:#15803d,color:#fff
    style U1 fill:#15803d,color:#fff
```

Każdy logiczny plugin posiada maksymalnie jedną aktywną implementację w HAL Service.

### Źródła implementacji

```kotlin
enum class PluginSource {
    BUILT_IN,
    EXTERNAL,
    APP_EMBEDDED
}
```

| Źródło | Znaczenie |
|---|---|
| `BUILT_IN` | Plugin wkompilowany w HAL Service |
| `EXTERNAL` | Plugin dostarczony w samodzielnym bundle APK |
| `APP_EMBEDDED` | Plugin udostępniony przez aplikację kliencką |

Prywatne pluginy aplikacji pozostają wyłącznie w lokalnym rejestrze SDK.

### Wersjonowanie

Każda biblioteka pluginu otrzymuje automatycznie metadane wydania podczas budowania AAR.

```json
{
  "pluginId": "sunmi.printerx.printer",
  "version": 1,
  "build": {
    "versionCode": 20,
    "versionName": "0.0.17"
  }
}
```

- `version` — dotychczasowa wersja deklarowana przez plugin.
- `build.versionCode` — rosnący numer wydania implementacji.
- `build.versionName` — wersja prezentowana użytkownikowi.

Metadane generujemy na podstawie `projectVersionCode` i `projectVersion`.

Aplikacja kompilowana z daną biblioteką zachowuje oryginalną wersję AAR. Wersja aplikacji właściciela nie wpływa na ranking implementacji.

Starsze pluginy pozbawione nowych metadanych porównujemy według dotychczasowego `HalPlugin.version`. Implementacje z nowymi metadanymi mają pierwszeństwo przed starszym formatem.

---

## 5. Wybór aktywnej implementacji pluginu

### 5.1. Rejestr kandydatów

Obecną implementację przechowującą aktywny plugin i pojedynczą wypartą implementację wbudowaną zastępujemy rejestrem wszystkich wykrytych kandydatów.

```kotlin
data class PluginCandidate(
    val pluginId: String,
    val sourceId: String,
    val source: PluginSource,
    val packageName: String?,
    val componentName: String?,
    val pluginVersion: Int,
    val buildVersionCode: Long?,
    val buildVersionName: String?,
    val supported: Boolean,
    val state: CandidateState
)

data class PluginSlot(
    val pluginId: String,
    val candidates: List<PluginCandidate>,
    val activeSourceId: String?,
    val preferredSourceId: String?
)
```

Przechowujemy metadane również tych implementacji, które przegrały wybór.

### 5.2. Algorytm wyboru

Najpierw odrzucamy implementacje nieobsługiwane, niezgodne z kontraktem, niedostępne do połączenia oraz posiadające aktywny błąd inicjalizacji.

Pozostałe sortujemy według następujących kryteriów:

| Kolejność | Kryterium |
|---:|---|
| 1 | Źródło preferowane przez użytkownika |
| 2 | Najwyższy numer wydania AAR |
| 3 | `BUILT_IN` |
| 4 | `EXTERNAL` |
| 5 | `APP_EMBEDDED` |
| 6 | Stabilna kolejność alfabetyczna `sourceId` |

Rodzaj źródła rozstrzyga remis wersji.

### Przykłady

| HAL | Bundle | POS | Warehouse | Aktywna implementacja |
|---:|---:|---:|---:|---|
| 20 | 19 | 18 | 17 | HAL |
| 20 | 21 | 18 | 17 | Bundle |
| 20 | 21 | 22 | 17 | POS |
| 20 | 20 | 20 | 20 | HAL |
| — | 20 | 20 | 20 | Bundle |
| — | — | 20 | 20 | Według `sourceId` |
| 20 | 19 | 22 | 17 | Bundle, jeśli ręcznie preferowany |

Wynik wyboru musi być niezależny od kolejności wykrywania, instalacji i zakończenia asynchronicznych połączeń Binder.

### 5.3. Preferencje użytkownika

W szczegółach pluginu w HAL Dashboard dodajemy sekcję wyboru implementacji.

```text
Sunmi Printer
sunmi.printerx.printer

Źródło implementacji

◉ Automatycznie — najnowsza wersja

○ POS App                         v21
  com.example.pos
  Wbudowany w aplikację
  ● Aktualnie używany

○ Sunmi Bundle                    v19
  Zewnętrzny plugin

○ Warehouse App                   v18
  Wbudowany w aplikację

○ HAL Service                     v17
  Wbudowany w usługę
```

Preferencja jest przechowywana trwale według `pluginId` i `sourceId`.

Jeżeli preferowana implementacja zniknie, HAL wybiera najlepszą dostępną alternatywę. Po odzyskaniu preferowanej implementacji automatycznie do niej wraca.

Dashboard pokazuje również powód wyboru, stan implementacji oraz błędy inicjalizacji.

### 5.4. Cykl życia

```mermaid
stateDiagram-v2
    [*] --> Discovered
    Discovered --> Inspecting
    Inspecting --> Unsupported
    Inspecting --> Standby
    Standby --> Activating
    Activating --> Active
    Activating --> Failed
    Active --> Standby
    Active --> Failed
    Failed --> Inspecting
    Active --> Removed
    Standby --> Removed
    Removed --> [*]
```

- Kandydaci rezerwowi nie utrzymują stale uruchomionych usług Android.
- Odczyt metadanych odbywa się bez inicjalizacji sprzętu.
- Aktywacja następuje po wyborze zwycięzcy.
- Zmiana źródła zwalnia poprzednią implementację przed inicjalizacją następnej.
- Spóźnione callbacki są odrzucane na podstawie generacji aktywnej implementacji.
- Błąd inicjalizacji powoduje wybór następnego sprawnego kandydata.
- HAL ponownie ocenia kandydatów po instalacji, aktualizacji, odinstalowaniu i zmianie dostępności aplikacji.

### 5.5. Awaria implementacji a brak sprzętu

| Sytuacja | Reakcja HAL |
|---|---|
| Odinstalowanie aplikacji dostawcy | Wybór kolejnej kopii pluginu |
| Śmierć procesu dostawcy | Przejście na sprawną kopię i próba odzyskania poprzedniej |
| Błąd inicjalizacji | Wybór kolejnej kopii |
| `setPluginAvailable(false)` | Wykluczenie logicznego pluginu z wyboru interfejsu |
| Odłączenie urządzenia USB | Wybór innego urządzenia |
| Błąd wykonania komendy | Zwrócenie błędu klientowi |

Brak fizycznego urządzenia nie powoduje przeszukiwania starszych wersji tego samego sterownika.

---

## 6. Wybór providera interfejsu

Po wybraniu aktywnej implementacji każdego logicznego pluginu następuje wybór urządzenia obsługującego dany interfejs.

Zachowujemy obecny model `InterfaceContract`, `InterfaceBinding`, funkcje opcjonalne i preferencje użytkownika.

### Algorytm

1. Jawny selektor `@providerId` wskazuje konkretny logiczny plugin.
2. Odrzucamy providerów niedostępnych, wyłączonych i nieuprawnionych.
3. Uwzględniamy funkcje wymagane przez wywoływaną metodę.
4. Stosujemy ręczną kolejność ustawioną w HAL.
5. Preferujemy standardowych providerów HAL i dedykowane bundle APK.
6. Następnie uwzględniamy providerów dostarczanych wyłącznie przez aplikacje klienckie.
7. W obrębie grupy stosujemy `InterfaceBinding.priority`, dotychczasowe pierwszeństwo external, wersję i stabilną kolejność `pluginId`.

Provider posiadający również standardową implementację pozostaje w grupie standardowych providerów, nawet gdy jego najnowszą kopię dostarczy aplikacja kliencka.

Sama aktualizacja sterownika nie powinna zmieniać preferowanego urządzenia.

### Przykład

| Provider | Źródło | Priority | Domyślny |
|---|---|---:|---|
| USB Printer | EXTERNAL | 50 | Tak |
| Sunmi Printer | APP_EMBEDDED | 100 | Nie |

Po ręcznej zmianie kolejności:

| Provider | Źródło | Priority | Domyślny |
|---|---|---:|---|
| Sunmi Printer | APP_EMBEDDED | 100 | Tak |
| USB Printer | EXTERNAL | 50 | Nie |

Wszyscy klienci HAL korzystają z tych samych preferencji urządzenia, z uwzględnieniem swoich uprawnień.

### Istniejące selektory

```text
printer.print
printer.print@sunmi.printerx.printer

barcodeScanner.trigger
barcodeScanner.trigger@sunmi.scanner.inner
```

Jawne wskazanie niedostępnego providera zwraca `unavailable`.

Wywołanie bez selektora może zostać obsłużone przez kolejnego providera udostępniającego wymaganą funkcję.

---

## 7. Wbudowane pluginy Android

SDK obsłuży dwa warianty dołączenia biblioteki do aplikacji.

| Wariant | Dostęp lokalny | Dostęp przez HAL |
|---|---|---|
| `PRIVATE` | Tak | Nie |
| `SHARED` | Tak | Tak |

Domyślnym wariantem jest `PRIVATE`.

### Konfiguracja natywna

```kotlin
HalEmbeddedPlugins.install(application) {
    register(
        factory = { DemoAlphaPlugin() },
        exposure = PluginExposure.SHARED
    )

    register(
        factory = { MyInternalPlugin() },
        exposure = PluginExposure.PRIVATE
    )
}
```

Rejestracja odbywa się na poziomie aplikacji i nie wymaga utworzenia klienta, uruchomienia Activity ani środowiska JavaScript.

### Embedded Plugin Host

Wspólny host zapewni:

- Jedną instancję pluginu na proces i `pluginId`.
- Implementację `PluginContext`.
- Inicjalizację i zwalnianie zasobów.
- Lokalną komunikację między pluginami.
- Dystrybucję zdarzeń.
- Obsługę lokalnych interfejsów i deskryptorów.
- Dynamiczną dostępność sprzętu.
- Ochronę przed zapętleniem delegowanych wywołań.

Host zarządza lokalnym i zdalnym wykorzystaniem tej samej instancji sterownika.

```mermaid
flowchart LR
    Client["Lokalny klient"] --> Host["Embedded Plugin Host"]
    HAL["HAL Service"] --> Service["IHardwarePlugin"]
    Service --> Host

    Host --> Instance["Jedna instancja HalPlugin"]
    Instance --> Device["Sprzęt"]
```

Odłączenie lokalnego klienta nie zwalnia pluginu nadal wykorzystywanego przez HAL. Odłączenie HAL nie przerywa pracy aktywnego klienta lokalnego.

### Udostępnianie pluginów

Plugin `SHARED` otrzymuje wygenerowaną deklarację Android Service zgodną z istniejącym mechanizmem wykrywania `dev.duma.android.hal.HARDWARE_PLUGIN`.

Manifest zawiera identyfikator pluginu, rodzaj źródła i metadane potrzebne do wstępnego wykrywania.

Rozszerzamy obecny mechanizm `PluginServiceWrapper`, aby delegował zarządzanie instancją i zdarzeniami do wspólnego hosta.

HAL może uruchomić proces dostawcy pluginu bez otwierania aplikacji użytkownika.

System zaufania do dostawców pozostaje zgodny z dotychczasowym zachowaniem HAL. Projekt podpisywania i zatwierdzania źródeł będzie realizowany oddzielnie.

---

## 8. Routing hybrydowy

Router w SDK ustala najpierw logicznego providera, a następnie miejsce wykonania komendy.

```mermaid
flowchart TD
    Request["execute(method, params)"] --> Private{"Jawna trasa prywatna?"}

    Private -->|Tak| Local["Embedded Plugin Host"]
    Private -->|Nie| Online{"Autoryzowana sesja HAL?"}

    Online -->|Nie| Offline["Lokalny katalog"]
    Offline --> Local

    Online -->|Tak| Resolve["Wybór providera według HAL"]
    Resolve --> Owner{"HAL wybrał komponent tej aplikacji?"}

    Owner -->|Tak| Local
    Owner -->|Nie| Remote["AIDL v2"]
```

### Zachowanie klienta

| Stan | Routing |
|---|---|
| HAL niezainstalowany | Lokalny |
| HAL zainstalowany bez autoryzacji | Lokalne pluginy dostępne samodzielnie |
| HAL autoryzowany | Wspólny katalog i kolejność HAL |
| HAL chwilowo niedostępny | Automatyczny powrót do lokalnych providerów |
| HAL ponownie dostępny | Przywrócenie wspólnego rankingu |
| Własny współdzielony plugin wyłączony w HAL | Niedostępny w autoryzowanym trybie online |

### Lokalna optymalizacja wykonania

Klient korzysta bezpośrednio z lokalnej instancji współdzielonego pluginu, gdy HAL wybrał dokładnie jego `sourceId`.

Jeżeli HAL wybrał inną kopię tego samego pluginu, klient korzysta z AIDL.

Pozwala to zachować spójność wersji sterownika i uniknąć równoczesnego otwierania tego samego sprzętu przez dwie implementacje.

Przejście z trybu offline do online wymaga skoordynowanego przekazania własności sterownika. Host zwalnia nieaktywną lokalną implementację przed rozpoczęciem pracy przez wybraną kopię zdalną.

### Prywatne reguły routingu

Dla metod natywnych umożliwiamy przypisanie lokalnego wykonawcy przez:

- Dokładną nazwę metody.
- Najdłuższy pasujący prefiks.
- Domyślną trasę zdalną.

Wkompilowanie providera interfejsu automatycznie dodaje go do listy kandydatów. Nie wymaga przypisywania wszystkich jego metod ręcznie.

---

## 9. AIDL v2

Projektujemy nowy kontrakt komunikacji klient–usługa. Dotychczasowy kliencki AIDL zostaje zastąpiony.

Kontrakt komunikacji HAL z pluginami sprzętowymi pozostaje osobnym mechanizmem.

### 9.1. Interfejsy

```aidl
interface IHalService {
    int getProtocolVersion();
    IHalSession openSession(IHalCallback callback);
}
```

```aidl
interface IHalSession {
    oneway void requestToken(
        long requestId,
        in HalPayload request
    );

    oneway void authenticate(
        long requestId,
        String token
    );

    oneway void execute(
        long requestId,
        String method,
        in HalPayload params
    );

    oneway void subscribe(
        long requestId,
        in String[] events
    );

    oneway void unsubscribe(
        long requestId,
        in String[] events
    );

    oneway void cancel(long requestId);
    oneway void close();
}
```

```aidl
oneway interface IHalCallback {
    void onResult(
        long requestId,
        in HalResponse response
    );

    void onEvent(
        String name,
        in HalPayload data,
        String source
    );

    void onSessionInvalidated(String reason);
}
```

`HalResponse` zawiera wynik lub błąd oraz opcjonalne metadane wykonawcy.

### 9.2. Niezależne sesje

Każde `openSession()` tworzy niezależną sesję posiadającą:

- Tożsamość wywołującego.
- Token i uprawnienia.
- Callback.
- Subskrypcje.
- Rejestr aktywnych operacji.
- Cykl życia.

Usuwamy obecne współdzielenie tokenów i subskrypcji wyłącznie po UID.

Jedna aplikacja może utworzyć wiele klientów z różnymi tokenami i zakresami uprawnień.

### 9.3. Współbieżność

- Operacje są identyfikowane przez `requestId`.
- Komendy mogą wykonywać się równolegle.
- Zmiany autoryzacji i subskrypcji zachowują kolejność.
- Długie operacje nie blokują obsługi pozostałych żądań.
- Anulowanie zwalnia oczekiwanie klienta oraz przerywa operację po stronie serwera, jeśli implementacja pluginu to umożliwia.
- Zamknięcie sesji i śmierć procesu zwalniają wszystkie zasoby sesji.

### 9.4. Duże dane

Wprowadzamy `HalPayload` z dwoma mechanizmami przesyłania JSON UTF-8.

| Rozmiar | Mechanizm |
|---|---|
| Do 64 KiB | Bezpośrednia transakcja Binder |
| Powyżej 64 KiB | Strumień przez `ParcelFileDescriptor` |

Obsługujemy w ten sposób parametry, odpowiedzi i zdarzenia.

Mechanizm obejmie również przekazywanie dużych danych do nowych implementacji zewnętrznych pluginów. Starsze implementacje pozostaną objęte ograniczeniami swojego kontraktu.

Strumienie otrzymują kontrolę rozmiaru, timeout oraz deterministyczne zamykanie deskryptorów.

---

## 10. Połączenie i autoryzacja

### 10.1. Zarządzanie połączeniem

Pierwsza operacja wymagająca usługi automatycznie inicjuje połączenie przez jawny komponent Android i `BIND_AUTO_CREATE`.

```mermaid
stateDiagram-v2
    [*] --> Disconnected
    Disconnected --> Connecting
    Connecting --> Connected
    Connecting --> Unavailable
    Connected --> Reconnecting
    Reconnecting --> Connected
    Reconnecting --> Unavailable
    Unavailable --> Connecting
    Connected --> Disconnected
    Disconnected --> Disposed
    Connected --> Disposed
```

Po utracie połączenia klient:

1. Odtwarza połączenie Binder.
2. Otwiera nową sesję.
3. Przywraca autoryzację.
4. Pobiera aktualny katalog.
5. Odtwarza aktywne subskrypcje.
6. Informuje aplikację o gotowości.

Ponawianie połączenia wykorzystuje rosnące odstępy do 30 sekund.

Brak instalacji HAL, niezgodna wersja protokołu, niedostępność usługi i ograniczenia uruchamiania usług z tła otrzymują odrębne błędy.

Jawne `disconnect()` zatrzymuje automatyczne ponowienia do czasu kolejnego połączenia. `dispose()` ostatecznie zamyka klienta.

### 10.2. Autoryzacja

Przyjmujemy zarządzaną sesję z domyślnym przechowywaniem tokenu w pamięci.

SDK obsługuje:

- `requestToken()` z prośbą o zgodę użytkownika.
- Statyczny `serviceKey`.
- Dynamiczny provider `serviceKey`.
- Istniejący token.
- Opcjonalny magazyn tokenów dostarczony przez aplikację.
- Automatyczne odnawianie.
- Powiadomienia o zmianie stanu autoryzacji.

Brak tokenu i klucza nie wyświetla automatycznie dialogu. Aplikacja jawnie wywołuje `requestToken()` albo włącza `autoRequestToken`.

Operacje lokalne nie wymagają tokenu HAL.

### 10.3. Poprawki po stronie usługi

- `authenticate()` rzeczywiście sprawdza ważność i powiązanie tokenu.
- Zmiana tokenu usuwa poprzednie subskrypcje.
- Cofnięcie lub wygaśnięcie tokenu zatrzymuje dystrybucję zdarzeń.
- Równoległe prośby o zgodę użytkownika są kolejkowane.
- Tożsamość klienta jest weryfikowana przy operacjach sesji.
- Równoległe operacje jednej sesji współdzielą trwające odnowienie tokenu.

### 10.4. Timeouty i ponowienia

| Operacja | Domyślny timeout |
|---|---:|
| Komenda | 30 s |
| Uzyskanie tokenu | 75 s |
| Maksymalny odstęp reconnect | 30 s |

SDK może jednokrotnie ponowić komendę po jednoznacznym odrzuceniu autoryzacji przed wykonaniem.

Timeout, zerwanie połączenia lub niejednoznaczny wynik wykonania nie powodują automatycznego ponowienia komendy. Jest to szczególnie istotne dla drukowania i innych operacji wywołujących fizyczne skutki.

---

## 11. Zdarzenia i dynamiczna dostępność

Zachowujemy istniejący mechanizm subskrypcji.

```typescript
await client.on('barcodeScanner.onScan', handler);

await client.on('barcodeScanner.*', handler);

await client.on(
  'barcodeScanner.onScan@sunmi.scanner.inner',
  handler,
);

await client.on('*', handler);
```

### Reguły

- Pierwszy słuchacz rozpoczyna subskrypcję.
- Ostatni ją usuwa.
- Równoległe rejestracje współdzielą operację subskrypcji.
- Zdarzenia zachowują `source` poza treścią JSON.
- Zamknięcie klienta usuwa wszystkie jego nasłuchy.
- Ponowne połączenie odtwarza aktywne subskrypcje.

### Subskrypcje hybrydowe

Wzorzec obejmujący lokalne i zdalne zdarzenia rozpoczyna nasłuch lokalny natychmiast. Część zdalna zostaje dołączona po uzyskaniu połączenia i autoryzacji.

Klient informuje o częściowej dostępności oraz odmowie uprawnień.

Własne zdarzenia aktywnej lokalnej implementacji są dostarczane przez host. SDK pomija ich powtórną dostawę przez HAL.

Deduplikacja bazuje na tożsamości aktywnego źródła i generacji implementacji. Dwa identyczne zdarzenia sprzętowe pozostają odrębnymi zdarzeniami.

### Zmiana providera

SDK obserwuje:

- `system.plugins.changed`
- `system.interfaces.changed`
- Zmiany aktywnej implementacji.
- Zmiany lokalnej dostępności sprzętu.
- Zmiany autoryzacji i połączenia.
- Instalację i usunięcie HAL Service.

Nowe nieprzypięte operacje używają aktualnego wyboru.

Istniejące uchwyty urządzeń, subskrypcje z `@source` i fasady przypięte do konkretnego providera pozostają związane z jego `pluginId`. Aplikacja otrzymuje powiadomienie umożliwiające ich bezpieczne odtworzenie.

---

## 12. Wspólny katalog urządzeń

SDK zapewnia scalony widok:

- `system.describe`
- `system.status`
- Dostępnych interfejsów.
- Dostępnych providerów.
- Obsługiwanych funkcji.
- Aktywnych implementacji.

### Przykładowe rozszerzenie deskryptora

```json
{
  "pluginId": "sunmi.printerx.printer",
  "version": 1,
  "implementation": {
    "source": "app_embedded",
    "sourceId": "com.example.pos/.PrinterService",
    "packageName": "com.example.pos",
    "buildVersionCode": 21,
    "buildVersionName": "0.0.18"
  }
}
```

### Zasady scalania

- Jeden wpis dla każdego `pluginId`.
- Jeden wspólny kontrakt dla zgodnych definicji interfejsu.
- Zachowanie ograniczeń wynikających z uprawnień klienta.
- Uwzględnienie statusu `enabled`, funkcji oraz dostępności.
- `isDefault` zgodne z faktycznym routingiem.
- Lokalny katalog dostępny offline.
- Odświeżenie po zmianie urządzeń, implementacji, tokenu i połączenia.

Niezgodne wersje kontraktów nie są automatycznie scalane. Klient raportuje konflikt diagnostyczny i nie reklamuje operacji, których nie może wykonać.

Operacje administracyjne `system.interface.setOrder` oraz `system.interface.setEnabled` pozostają realizowane przez HAL Service.

---

## 13. Publiczne API Android SDK

### Kotlin

```kotlin
val client = HalClient.builder(context)
    .clientId("my-pos-app")
    .requestedPermissions("printer", "barcodeScanner")
    .build()

client.requestToken()

val result = client.execute(
    "printer.print",
    paramsJson
)

println(result.body)
println(result.provider)

client.events("barcodeScanner.onScan").collect { event ->
    println(event.name)
    println(event.data)
    println(event.source)
}
```

API Kotlin wykorzystuje:

- `suspend` dla operacji asynchronicznych.
- `Flow<HalEvent>` dla zdarzeń.
- `StateFlow` dla stanów połączenia i autoryzacji.
- Parametry JSON jako tekst lub struktury JSON.
- `AutoCloseable` do zwalniania zasobów.

### Java

```java
HalClient client = HalClient.builder(context)
    .clientId("my-pos-app")
    .requestedPermissions("printer", "barcodeScanner")
    .build();

client.requestTokenAsync(
    token -> {
        client.executeAsync(
            "printer.print",
            paramsJson,
            result -> Log.d("HAL", result.getProvider()),
            error -> Log.e("HAL", error.getMessage())
        );
    },
    error -> Log.e("HAL", error.getMessage())
);

Subscription subscription = client.on(
    "barcodeScanner.onScan",
    event -> Log.d("HAL", event.getData()),
    error -> Log.e("HAL", error.getMessage())
);

subscription.close();
client.close();
```

API Java zapewnia równorzędną funkcjonalność przez callbacki, konfigurowalny `Executor`, uchwyty anulowania i subskrypcji.

Oba API korzystają z jednego silnika.

### Wspólne operacje

| Operacja | Przeznaczenie |
|---|---|
| `connect()` | Wcześniejsze zestawienie połączenia |
| `requestToken()` | Uzyskanie tokenu |
| `authenticate()` | Użycie istniejącego tokenu |
| `execute()` | Wykonanie dowolnej komendy |
| `on()` / `events()` | Nasłuchiwanie zdarzeń |
| `getStatus()` | Stan systemu |
| `getDescribe()` | Katalog urządzeń i interfejsów |
| `disconnect()` | Rozłączenie z możliwością ponownego użycia |
| `close()` | Zwolnienie klienta |

---

## 14. Expo i Capacitor

### Wspólne API TypeScript

```typescript
import {
  createExpoHalClient,
} from '@kduma-autoid/hal-client-expo';

const client = createExpoHalClient({
  clientId: 'my-pos-app',
  requestedPermissions: ['printer', 'barcodeScanner'],
});

await client.requestToken();

const result = await client.execute(
  'printer.print',
  params,
  {
    onMeta: meta => console.log(meta.provider),
  },
);

const unsubscribe = await client.on(
  'barcodeScanner.onScan',
  (name, data, meta) => {
    console.log(name, data, meta?.source);
  },
);

await unsubscribe();

client.dispose();
```

Capacitor udostępnia analogiczną fabrykę.

```typescript
import {
  createCapacitorHalClient,
} from '@kduma-autoid/hal-client-capacitor';
```

Oba pakiety eksportują także niskopoziomowe transporty do samodzielnego składania klienta.

### Most natywny

Każda instancja klienta JS posiada niezależną natywną sesję identyfikowaną przez `clientId` instancji mostu, odrębną od biznesowego identyfikatora klienta używanego podczas autoryzacji.

Most obsługuje:

- Tworzenie i zamykanie klientów.
- Operacje asynchroniczne.
- Tokeny i autoryzację.
- Komendy i metadane.
- Subskrypcje i zdarzenia.
- Zmiany stanu połączenia.
- Anulowanie operacji.
- Sprzątanie po zniszczeniu środowiska JavaScript.

W JS właścicielem polityki odnawiania tokenu pozostaje istniejący `TokenManager`. Most natywny zarządza techniczną sesją Binder.

Rozszerzamy `HalClient` o możliwość ustalenia wymagań autoryzacyjnych przed wykonaniem operacji, aby lokalne trasy nie były blokowane przez brak tokenu.

### Expo

Implementujemy Expo Module oraz config plugin.

```typescript
export default {
  expo: {
    plugins: [
      [
        '@kduma-autoid/hal-client-expo',
        {
          embeddedPlugins: [
            {
              artifact: 'plugin-generic-demo-lib',
              pluginClass:
                'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
              exposure: 'shared',
            },
          ],
        },
      ],
    ],
  },
};
```

Config plugin podczas `prebuild` konfiguruje repozytorium Maven, zależności, manifest i rejestr fabryk pluginów.

Obsługa natywna wymaga własnego development build lub produkcyjnego APK.

### Capacitor

Implementujemy natywny plugin Android oraz integrację z procesem synchronizacji projektu.

```typescript
const config = {
  plugins: {
    HalClient: {
      embeddedPlugins: [
        {
          artifact: 'plugin-generic-demo-lib',
          pluginClass:
            'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
          exposure: 'shared',
        },
      ],
    },
  },
};
```

Integracja podczas przygotowania projektu Android generuje analogiczne zależności i deklaracje jak Expo.

Żaden framework nie ładuje dowolnych bibliotek wskazanych dynamicznie przez JS. Lista dostępnych pluginów jest ustalana podczas kompilacji.

---

## 15. Implementacja Web

Wspólna fabryka `createWebHalClient()` wykorzystuje istniejące transporty TypeScript.

```mermaid
flowchart LR
    Client["HalClient"] --> Token["TokenManager"]
    Client --> HTTP["HttpCommandTransport"]
    Client --> Events["WsEventTransport"]

    Token --> HTTP
    Token --> Session["WsSession"]

    Session --> WS["WsConnection"]
    Events --> WS

    HTTP --> HAL["HAL Service"]
    WS --> HAL
```

| Funkcja | Transport |
|---|---|
| Uzyskanie tokenu | HTTP |
| Wykonywanie komend | HTTP |
| Odczyt katalogu | HTTP |
| Autoryzacja sesji zdarzeń | WebSocket |
| Subskrypcje | WebSocket |
| Zdarzenia | WebSocket |

Wydzielamy autoryzację sesji WebSocket z obecnego `WsCommandTransport`. Dzięki temu kanał zdarzeń może działać niezależnie od transportu komend.

Połączenie WebSocket otwieramy przy pierwszej subskrypcji lub jawnym `connect()`.

Oba kanały współdzielą konfigurację, token, mechanizm odnawiania i obsługę błędów autoryzacji.

Niedostępność WebSocket nie blokuje działających komend HTTP.

---

## 16. Dystrybucja i migracja paczek

### Rejestry

| Przeznaczenie | Adres |
|---|---|
| Publikacja i dostęp prywatny | `https://registry.caston.pl/` |
| Publiczny katalog | [hal-registry.duma.dev](https://hal-registry.duma.dev/) |
| Publiczny Maven | `https://hal-registry.duma.dev/maven` |
| Publiczny npm | `https://hal-registry.duma.dev/npm/` |

Adres głównego rejestru konfigurujemy przez `REGISTRY_URL`.

Wszystkie paczki przesyłamy do własnego rejestru. Ustawienia publicznej widoczności pozostają po stronie właściciela rejestru.

### 16.1. Migracja historii

Inwentaryzacja wykonana przez lokalne `gh` na Macu potwierdziła obecnie:

| Ekosystem | Liczba paczek | Liczba wersji |
|---|---:|---:|
| Maven | 8 | 46 |
| npm | 17 | 154 |
| **Łącznie** | **25** | **200** |

Przygotujemy jednorazowe narzędzie migracyjne uruchamiane na Macu z wykorzystaniem uprawnień lokalnego `gh`.

Proces migracji:

1. Ponowna inwentaryzacja wszystkich paczek.
2. Pobranie oryginalnych artefaktów.
3. Utworzenie manifestu migracji i sum kontrolnych.
4. Weryfikacja w trybie `dry-run`.
5. Import wszystkich wersji Maven i npm.
6. Odtworzenie metadanych, klasyfikatorów i npm dist-tags.
7. Porównanie źródła z rejestrem docelowym.
8. Wygenerowanie raportu kompletności.

Migracja obejmuje również biblioteki producentów urządzeń.

Proces będzie wznawialny i nie nadpisze istniejącej wersji o innej zawartości. Dotychczasowe paczki w GitHub Packages pozostają zachowane.

### 16.2. Nowe wydania

Aktualizujemy GitHub Actions.

- GitHub OIDC do autoryzacji publikacji.
- `sreg` do przesyłania paczek.
- Lokalne repozytorium Maven jako etap przygotowania artefaktów.
- Rozwiązanie zależności `workspace:*` przed publikacją npm.
- Publikacja wszystkich bibliotek podczas wydania oznaczonego tagiem.
- Zakończenie workflow błędem w przypadku nieudanej publikacji.
- Zachowanie obecnego mechanizmu wersjonowania projektu.
- Zachowanie dystrybucji APK przez GitHub Releases.

Przed przełączeniem procesu wydawniczego sprawdzamy dostępność wymaganych paczek i wszystkich zależności przechodnich.

---

## 17. Aplikacje demonstracyjne

Przygotujemy trzy minimalne aplikacje testowe.

| Aplikacja | Zakres |
|---|---|
| Android | Przykłady Kotlin i Java |
| Expo | Android i Web |
| Capacitor | Android i Web |

Każda aplikacja Android będzie zawierała możliwość demonstracji trybu Remote, Standalone i Hybrid.

### Funkcje demonstracyjne

- Stan połączenia i autoryzacji.
- Uzyskiwanie tokenu.
- Lista dostępnych pluginów i providerów.
- Informacja o aktywnej implementacji.
- Wykonywanie dowolnej komendy JSON.
- Monitor zdarzeń.
- Wybór konkretnego providera.
- Prezentacja zmian po instalacji i odinstalowaniu dostawcy.

Wykorzystamy istniejące `DemoInterface`, `DemoAlphaPlugin` oraz `DemoBetaPlugin`.

`DemoAlphaPlugin` zostanie wkompilowany do przykładowych aplikacji. `DemoBetaPlugin` otrzyma niezależny demonstracyjny bundle APK umożliwiający testowanie instalacji dodatkowego providera.

Przygotujemy warianty testowe pozwalające niezależnie kontrolować wersję implementacji i miejsce jej dostarczenia.

---

## 18. Testy i kryteria akceptacji

### 18.1. Rejestr pluginów

- Identyczny wynik wyboru niezależnie od kolejności rejestracji.
- Nowsza implementacja wygrywa niezależnie od źródła.
- Przy remisie wersji zachowana jest kolejność źródeł.
- Ręczna preferencja wygrywa z automatycznym rankingiem.
- Usunięcie zwycięzcy aktywuje najlepszą pozostałą kopię.
- Ponowna instalacja preferowanego źródła przywraca jego wybór.
- Odłączenie przegrywającego kandydata nie wpływa na zwycięzcę.
- Brak urządzenia nie aktywuje starszej wersji tego samego pluginu.
- Wbudowane definicje kontraktów pozostają chronione przed zastąpieniem przez zewnętrzne definicje.

### 18.2. AIDL i sesje

- Kilka niezależnych klientów w jednej aplikacji.
- Rozdzielenie uprawnień i subskrypcji.
- Równoległe komendy i anulowanie.
- Cofnięcie tokenu podczas subskrypcji.
- Automatyczny reconnect po restarcie usługi.
- Poprawna obsługa dużych parametrów, wyników i zdarzeń.
- Brak wycieków Binder, callbacków i deskryptorów.
- Brak automatycznego powtórzenia niejednoznacznej operacji.

### 18.3. Klienci

- Kompilacja niezależnych konsumentów Kotlin i Java.
- Testy zgodności transportów TypeScript.
- Testy istniejących fasad sprzętowych.
- Expo Android i Web.
- Capacitor Android i Web.
- Czyszczenie zasobów po przeładowaniu JS.
- Współdzielenie tokenu HTTP i WebSocket.

### 18.4. Główny scenariusz integracyjny

1. Instalujemy aplikację POS z wbudowanym `DemoAlphaPlugin`.
2. Bez HAL wykonujemy `demo.echo` i odbieramy `demo.notice`.
3. Instalujemy HAL Service.
4. HAL wykrywa plugin dostarczony przez POS.
5. Druga aplikacja oraz Web korzystają z udostępnionego pluginu.
6. Instalujemy aplikację zawierającą nowszą kopię Alpha.
7. HAL przełącza aktywną implementację bez zmiany logicznego `pluginId`.
8. POS respektuje wybór nowszej kopii.
9. Instalujemy niezależny bundle z `DemoBetaPlugin`.
10. Beta staje się domyślnym providerem interfejsu.
11. Zmieniamy preferencję urządzenia w HAL na Alpha.
12. Ręcznie wskazujemy starszą implementację Alpha dostarczaną przez POS.
13. POS korzysta lokalnie ze swojej instancji, a druga aplikacja korzysta z niej przez HAL.
14. Odinstalowujemy preferowaną implementację i sprawdzamy automatyczne przełączenie.
15. Odinstalowujemy HAL i potwierdzamy samodzielne działanie pozostałej aplikacji z lokalnym pluginem.

### 18.5. Dystrybucja

- Zgodność sum kontrolnych historycznych artefaktów.
- Kompletność wszystkich dostępnych wersji.
- Instalacja SDK w czystych projektach Android, Expo i Capacitor.
- Weryfikacja dostępu do publicznych paczek bez poświadczeń GitHub, po ustawieniu ich widoczności.
- Weryfikacja rozwiązywania prywatnych zależności w CI.

---

## 19. Harmonogram implementacji

| Etap | Zakres | Rezultat |
|---|---|---|
| **01** | Dystrybucja i migracja rejestru | Własna infrastruktura Maven i npm |
| **02** | Metadane wersji AAR | Automatyczne porównywanie wydań sterowników |
| **03** | Rejestr kandydatów | Deterministyczny wybór aktywnej implementacji |
| **04** | Preferencje źródeł i Dashboard | Ręczny wybór implementacji i diagnostyka |
| **05** | Wspólne reguły routingu | Jeden algorytm wyboru providerów dla HAL i SDK |
| **06** | AIDL v2 | Asynchroniczne IPC, niezależne sesje i duże dane |
| **07** | Android Client Core | Autoryzacja, lifecycle, komendy i zdarzenia |
| **08** | Publiczne Android SDK | Gotowe API Kotlin i Java |
| **09** | Embedded Plugin Host | Samodzielne uruchamianie pluginów |
| **10** | Udostępnianie pluginów | Aplikacja jako klient i provider HAL |
| **11** | Routing hybrydowy | Scalony katalog i przekazywanie własności sterownika |
| **12** | TypeScript SDK | Wspólny transport natywny i fabryka Web |
| **13** | Expo | Moduł Android, Web i config plugin |
| **14** | Capacitor | Plugin Android, Web i integracja konfiguracji |
| **15** | Aplikacje demonstracyjne | Trzy kompletne przykłady integracji |
| **16** | Testy end-to-end | Weryfikacja całego ekosystemu |
| **17** | Dokumentacja i wydanie | SDK gotowe do wykorzystania przez aplikacje |

Etapy dotyczące dystrybucji, kontraktów AIDL i TypeScript mogą być przygotowywane równolegle. Każdy etap powinien zawierać własne testy i aktualizację dokumentacji.

## 20. Założenia końcowe

- Minimalna wersja Android SDK — API 24.
- Bazowe projekty integracyjne — Expo SDK 58 i Capacitor 9.
- Wspólny numer wydania bibliotek HAL.
- Jeden logiczny `pluginId` niezależnie od liczby zainstalowanych kopii.
- Jedna aktywna implementacja w HAL i spójny wybór dla autoryzowanych klientów.
- Automatyczny wybór najnowszej wersji z możliwością ręcznego nadpisania.
- Pełna niezależność wbudowanych pluginów w trybie offline.
- Centralne zarządzanie współdzielonym sprzętem przez HAL Service.
- Osobny przyszły projekt dotyczący zaufania, podpisów i autoryzacji dostawców pluginów.

Docelowo aplikacja będzie mogła rozpocząć działanie jako samodzielny APK ze wsparciem jednego urządzenia, a następnie rozszerzać możliwości sprzętowe przez instalację HAL Service i dodatkowych providerów, bez przebudowy aplikacji i bez zmian w kodzie biznesowym.
