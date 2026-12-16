# Android Client SDK

Natywna biblioteka kliencka dla aplikacji Android (Kotlin i Java), a przez `hal-client-bridge` także dla
Expo i Capacitora ([`mobile-integrations.md`](mobile-integrations.md)). Jeden obiekt `HalClient`
łączy się z HAL Service przez AIDL v2 ([`protocol-aidl.md`](protocol-aidl.md)) i — opcjonalnie — wykonuje
część poleceń w procesie aplikacji, na pluginach osadzonych w niej
([`embedded-plugins.md`](embedded-plugins.md)).

Źródłem prawdy jest kod (`clients/android/**/src/main`); ten dokument opisuje jego aktualny kształt.
Aplikacja przykładowa: [`clients/android/example`](../../clients/android/example/README.md).

## Moduły

| Moduł Gradle | Rodzaj | Do czego służy |
|---|---|---|
| `:clients:android:hal-client` | AAR | **Publiczna fasada**: `HalClient`, `HalClientBuilder`, `HalMode`, `Cancellable`, `Subscription`. Składa silnik, połączenie AIDL i router. Jedyna zależność większości aplikacji. |
| `:clients:android:hal-client-core` | JVM | Silnik `HalEngine` (sesje, autoryzacja, subskrypcje, odtwarzanie stanu po reconnect), modele (`HalResult`, `HalEvent`, `TokenInfo`, stany), hierarchia błędów, SPI (`RemoteConnection`, `LocalPluginRuntime`, `CommandRouter`, `TokenStore`). Bez zależności od Androida. |
| `:clients:android:hal-client-aidl` | AAR | Implementacja `RemoteConnection` na bound service: bind do HAL Service, handshake wersji protokołu, sesja, reconnect z wykładniczym opóźnieniem, wykrywanie instalacji/usunięcia HAL. |
| `:clients:android:hal-client-contract` | AAR | Kontrakt AIDL v2 (`IHalService`, `IHalSession`, `IHalCallback`), `HalPayload`/`HalResponse`, strumieniowanie dużych danych, `HalProtocol`. Współdzielony z usługą (`transport-aidl`). |
| `:clients:android:hal-client-routing` | JVM | `HybridRouter`, scalanie katalogów (`CatalogMerger`), wykrywanie zmian providerów (`ProviderChangeDetector`), koordynacja własności instancji (`OwnershipCoordinator`). |
| `:clients:android:hal-client-embedded` | AAR | Host pluginów osadzonych: `HalEmbeddedPlugins.install`, `PluginExposure` (`PRIVATE`/`SHARED`), dzierżawy, `EmbeddedPluginHost`. Rejestruje się w `HalRuntimeRegistry`. |
| `:clients:android:hal-client-provider` | AAR | Usługi providera (`HalPluginSlot0`…`HalPluginSlot15`), przez które HAL Service używa pluginów `SHARED` aplikacji; `ProviderManifestGenerator`, `HalProviderDiagnostics`. |
| `:clients:android:hal-client-bridge` | AAR | Most dla Expo i Capacitora (`HalBridge`, `HalBridgeInitProvider`); nie jest przeznaczony do bezpośredniego użycia. |
| `:shared:hal-routing-core` | JVM | Czysta logika współdzielona przez usługę i SDK: `ImplementationSelector` (ranking kandydatów), `ProviderResolver`, selektory metod (`method@provider`) i wzorców zdarzeń, `PluginSource`, `LocalRouteTable`. |

Graf zależności (strzałka = `api`, myślnik = `implementation`):

```
hal-client ──► hal-client-core ──► hal-routing-core
   ├── hal-client-aidl ──► hal-client-core   (− hal-client-contract)
   └── hal-client-routing ──► hal-client-core, hal-routing-core
hal-client-embedded ──► hal-client-core, hal-contract   (− hal-routing-core)
hal-client-provider ──► hal-client-embedded             (− hal-contract)
hal-client-bridge   ──► hal-client
```

`hal-client` **nie** zależy od `hal-client-embedded` ani `hal-client-provider`: moduły opcjonalne wykrywa
w czasie działania przez `HalRuntimeRegistry.localRuntime`, który ustawia `HalEmbeddedPlugins.install`.

Co dodaje aplikacja:

| Scenariusz | Zależności |
|---|---|
| Sam klient HAL Service | `hal-client` |
| Klient + pluginy osadzone (`PRIVATE`) | `hal-client`, `hal-client-embedded` i artefakty pluginów |
| Klient + pluginy współdzielone z HAL (`SHARED`) | j.w. oraz `hal-client-provider` |
| Tylko pluginy lokalne, bez HAL Service | `hal-client`, `hal-client-embedded` i pluginy ([`standalone-sdk.md`](standalone-sdk.md)) |
| Expo / Capacitor | `hal-client-bridge` (dodawane przez generator, zob. [`mobile-integrations.md`](mobile-integrations.md)) |

Moduły `hal-client-core`, `-aidl`, `-contract`, `-routing` i `shared/hal-routing-core` pobierają się
tranzytywnie; aplikacja nie deklaruje ich jawnie.

## Współrzędne i instalacja

- Maven: `dev.duma.android.hal:<artifactId>:<wersja>`, gdzie `artifactId` = nazwa projektu Gradle
  (np. `hal-client`), a wersja = `projectVersion` (aktualnie `0.0.17`).
- Repozytorium: `https://hal-registry.duma.dev/maven` (dostęp prywatny i pozostałe adresy: [`distribution.md`](distribution.md)).
- `minSdk` 24 (wszystkie moduły Androida), `compileSdk` 36.1; Java/Kotlin 11.

Kotlin DSL:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://hal-registry.duma.dev/maven")
            content { includeGroupByRegex("dev\\.duma\\.android\\.hal(\\.vendor)?") }
        }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("dev.duma.android.hal:hal-client:0.0.17")
    // opcjonalnie — pluginy osadzone:
    implementation("dev.duma.android.hal:hal-client-embedded:0.0.17")
    implementation("dev.duma.android.hal:hal-client-provider:0.0.17")   // tylko dla SHARED
    implementation("dev.duma.android.hal:plugin-generic-demo-lib:0.0.17")   // plugin demonstracyjny
}
```

Groovy:

```groovy
// settings.gradle
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url 'https://hal-registry.duma.dev/maven'
            content { includeGroupByRegex 'dev\\.duma\\.android\\.hal(\\.vendor)?' }
        }
    }
}

// app/build.gradle
dependencies {
    implementation 'dev.duma.android.hal:hal-client:0.0.17'
    implementation 'dev.duma.android.hal:hal-client-embedded:0.0.17'
    implementation 'dev.duma.android.hal:hal-client-provider:0.0.17'
    implementation 'dev.duma.android.hal:plugin-generic-demo-lib:0.0.17'   // plugin demonstracyjny
}
```

`plugin-generic-demo-lib` to plugin demonstracyjny (`DemoAlphaPlugin`, `DemoBetaPlugin`, bez sprzętu), użyty w przykładach; własne pluginy dodajesz tak samo, jako artefakty Maven.

Manifest aplikacji nie wymaga ręcznych wpisów dla samego klienta: `hal-client-aidl` dokłada
`<queries>` z pakietem `dev.duma.android.hal.service` i akcją `dev.duma.hal.HAL_SERVICE` (bez tego od
Androida 11 klient nie widziałby HAL Service i zgłaszałby `HalNotInstalledException`).

## API Kotlin

### Budowanie klienta

```kotlin
val client = HalClient.builder(context)
    .clientId("my-pos-app")
    .requestedPermissions("printer", "barcodeScanner")
    .build()
```

`HalClient.builder(context)` zwraca `HalClientBuilder`. Konstrukcja tylko spina obiekty; do HAL Service
klient łączy się leniwie (pierwsza operacja, która go potrzebuje, albo `connect()`). Setter wywołany
ponownie nadpisuje poprzednią wartość; `serviceKey` i `serviceKeyProvider` zastępują się nawzajem.
`build()` rzuca `IllegalArgumentException` (zła wartość) lub `IllegalStateException` (niespójna
kombinacja).

| Opcja | Znaczenie | Domyślnie |
|---|---|---|
| `clientId(id)` | identyfikuje aplikację wobec HAL Service; **wymagane** | — |
| `requestedPermissions(vararg / Collection)` | uprawnienia w prośbie o token; pusta lista = „co użytkownik przyzna” | puste |
| `serviceKey(key)` / `serviceKeyProvider(provider)` | klucz serwisowy, dzięki któremu token powstaje bez dialogu; provider jest pytany przy każdej prośbie, więc odnowienie nie użyje wygasłego klucza | brak |
| `token(token)` | już wydany token, sprawdzany leniwie przy pierwszej sesji | brak |
| `tokenStore(store)` | miejsce trwałego przechowania tokenu (`TokenStore`: `load`/`save`/`clear`) | w pamięci (`InMemoryTokenStore`) |
| `autoRequestToken(enabled)` | sam pokazuje dialog zgody, gdy operacja potrzebuje tokenu, a nie ma żadnego | `false` |
| `commandTimeout(ms)` | limit jednego polecenia | 30 000 |
| `tokenRequestTimeout(ms)` | limit prośby o token (wlicza zgodę użytkownika) | 75 000 |
| `maxReconnectDelay(ms)` | górna granica opóźnienia reconnect | 30 000 |
| `callbackExecutor(executor)` | `Executor` callbacków API Java | wątek główny |
| `mode(mode)` | skład klienta, zob. niżej | `HalMode.AUTO` |
| `localRoute(method, pluginId)` / `localRoutePrefix(prefix, pluginId)` | trasa prywatna: metoda (lub wszystko pod prefiksem) zawsze w procesie, na wskazanym pluginie, także online | brak |
| `servicePackage(pkg)`, `serviceAction(action)` | zaawansowane: pakiet i akcja bindowania HAL Service | `dev.duma.android.hal.service`, `dev.duma.hal.HAL_SERVICE` |

Wartości liczbowe muszą być dodatnie; `token` i wpisy `requestedPermissions` nie mogą być puste.
`localRoute*` mają sens tylko w `HalMode.AUTO` — `build()` odrzuca je w pozostałych trybach, a w `AUTO`
bez zainstalowanego hosta pluginów są ignorowane. Metoda `remoteConnectionFactory(...)` jest
oznaczona `@InternalHalApi` (testy i narzędzia).

### Tryby (`HalMode`)

| Tryb | Zachowanie |
|---|---|
| `AUTO` (domyślny) | gdy w procesie zainstalowano host pluginów osadzonych (`HalEmbeddedPlugins.install`) — routing hybrydowy; w przeciwnym razie jak `REMOTE_ONLY` |
| `REMOTE_ONLY` | wszystko przez HAL Service; zainstalowany host jest ignorowany |
| `LOCAL_ONLY` | wszystko w procesie; HAL Service nigdy nie jest bindowany (`connectionState` = `UNAVAILABLE`). `build()` rzuca `IllegalStateException`, gdy hosta brak |

Host jest odczytywany **raz**, w `build()`. Host zainstalowany później nie trafi do już zbudowanego klienta,
dlatego `HalEmbeddedPlugins.install` wołaj w `Application.onCreate`, przed budowaniem klientów.
`HalClient.mode` zwraca tryb, w jakim klient został złożony.

### Połączenie i zamknięcie

```kotlin
client.connect()        // suspend; bind + sesja teraz (no-op w LOCAL_ONLY)
client.disconnect()     // przestaje się łączyć, aż do następnej operacji lub connect()
client.close()          // ostateczne, idempotentne; HalClient jest AutoCloseable
```

`close()` kończy operacje w toku błędem `HalDisposedException` (w Javie trafia do `onError`), po cichu
zdejmuje listenery i subskrypcje i zamyka silnik. Każda późniejsza operacja kończy się
`HalDisposedException`.

Stany (`StateFlow`):

| Właściwość | Wartości |
|---|---|
| `connectionState` | `ConnectionState`: `DISCONNECTED`, `CONNECTING`, `CONNECTED`, `RECONNECTING`, `UNAVAILABLE`, `DISPOSED`. `CONNECTED` dopiero po odtworzeniu sesji (autoryzacja → katalog → subskrypcje). |
| `authState` | `AuthState`: `UNAUTHENTICATED`, `AUTHENTICATING`, `AUTHENTICATED`, `REFRESHING`, `EXPIRED`, `DENIED` |
| `subscriptionStates` | `Map<String, SubscriptionState>` po wzorcu; `status`: `LOCAL_ONLY`, `PENDING_REMOTE`, `ACTIVE`, `PARTIAL`, `DENIED`; `deniedNames`; `remoteLeg`: `PENDING`, `ACTIVE`, `DENIED`, `UNAVAILABLE` |

### Token i uprawnienia

```kotlin
val token: TokenInfo = client.requestToken()                       // uprawnienia z buildera
val printOnly = client.requestToken(listOf("printer"))             // inna lista
client.authenticate(savedToken)                                    // przyjmij istniejący token
client.clearToken()                                                // zapomnij (i wyczyść TokenStore)
```

- `requestToken()` pokazuje dialog zgody, chyba że skonfigurowano klucz serwisowy
  ([`auth.md`](auth.md)). W `HalMode.LOCAL_ONLY` kończy się `ServiceUnavailableException`.
- `requestToken(list)` wymaga niepustej listy bez pustych wpisów (pusta oznaczałaby w protokole „bez
  ograniczeń”, czyli poszerzenie prośby), inaczej `IllegalArgumentException` — także z wariantu
  `requestTokenAsync`. Duplikaty są usuwane. Automatyczne odnowienia powtarzają listę ostatniej
  *udanej* jawnej prośby; kolejne `requestToken()` bez listy, `authenticate` lub `clearToken` wracają do listy z buildera.
- `TokenInfo(token, permissions, expiresAt)`; `expiresAt` w milisekundach epoki, `null` = bezterminowy.
- Polecenia wykonane lokalnie (trasa lokalna, `executedLocally = true`) tokenu nie potrzebują.

### Polecenia

```kotlin
val r: HalResult = client.execute("printer.print", """{"text":"Hello"}""")
println("${r.body} provider=${r.provider} sourceId=${r.sourceId} local=${r.executedLocally}")

client.execute("light.on@sunmi.tms.led")                  // provider wskazany przez method@provider
client.execute("printer.print", buildJsonObject { put("text", "Hello") })   // JsonElement
```

`HalResult(body, provider, sourceId, executedLocally)`: `body` to wynik jako tekst JSON (lub `null`),
`provider` — id pluginu, który obsłużył wywołanie interfejsu, `sourceId` — komponent providera,
`executedLocally` — wykonano w tym procesie (bez HAL Service). Błędy to `HalException` (zob. niżej).

`getStatus()` i `getDescribe(withSuper = false, withExperimental = false)` zwracają `HalResult` z
`system.status` / `system.describe` ([`system-methods.md`](system-methods.md)). Z hostem pluginów
`getStatus()` dokłada obiekt `"local"` (pluginy aplikacji), a `getDescribe()` zwraca **katalog scalony**
(HAL + pluginy osadzone, po jednym wpisie na `pluginId`, `isDefault` zgodne z routingiem,
niezgodne kontrakty w `conflicts` zamiast w ofercie). Gdy HAL jest nieosiągalny
(`HalNotInstalledException`, `ServiceUnavailableException`, `BackgroundStartRestrictedException`,
`HalUnauthorizedException`, `HalTimeoutException`), obie metody — o ile jest host lokalny — odpowiadają
z katalogu lokalnego: ciało ma `"mode":"offline"`, `executedLocally = true`, a powód w
`"remoteError":{"code","message"}`. Inne błędy propagują się. Bez hosta zwracany jest czysty
wynik HAL.

Surowe `execute("system.describe" | "system.status")` **nie** korzysta z katalogu współdzielonego: idzie
za routerem (`system.*` → HAL, potrzebny token) i zwraca ciało HAL bez zmian. Katalog scalony z fallbackiem
offline dają `getDescribe()` / `getStatus()` oraz — dla JS (Expo, Capacitor) — most natywny
(`hal-client-bridge`): jego `execute("system.describe" | "system.status")` jest obsługiwane przez ten sam
katalog, o ile aplikacja ma host lokalny. Parametry `system.describe` most czyta tak jak HAL
(`withSuper`, `withExperimental`: wartości JSON-owe `true`/`false` albo napisy `"true"`/`"false"`; brak
parametrów, pusty tekst, nie-obiekt, niepoprawny JSON i inne klucze są ignorowane, czyli obie flagi =
`false`). `authRequirement(...)` dla tych dwóch metod zwraca w moście `PARTIAL` ("token używany, jeśli jest;
nigdy wymagany"): klient JS odnawia token tylko wtedy, gdy potrafi to zrobić sam (`serviceKey` lub
`autoRequestToken`; przy `autoRequestToken` i braku tokenu może to pokazać dialog zgody HAL przy pierwszym
wywołaniu katalogu), a nieudane lub odrzucone odnowienie i brak tokenu nie są błędem (wywołanie idzie offline). Po
`disconnect(permanent = true)` te metody dalej działają, ale tylko na widoku lokalnym (`"mode":"offline"`,
bez `remoteError`) i nigdy nie łączą się z HAL ponownie. Gdy HAL odrzuci token (`HalUnauthorizedException`),
odpowiedź degraduje się do `"mode":"offline"` z `remoteError.code = "unauthorized"`, a most zgłasza
`halAuthState` `rejected` dla użytego tokenu, żeby JS go odnowił. Bez hosta lokalnego nic się nie zmienia:
`REQUIRED` i `service_not_installed`.

### Zdarzenia i subskrypcje

```kotlin
scope.launch {
    client.events("barcodeScanner.onScan").collect { ev: HalEvent ->
        println("${ev.name} ${ev.data} z ${ev.source}")
    }
}
```

`events(pattern): Flow<HalEvent>` jest zimny: zebranie subskrybuje, anulowanie ostatniego kolektora
wypisuje. Wzorzec: `nazwa`, `prefiks.*`, `*`, opcjonalnie `@source` (`event@sunmi.scanner.inner`).
`HalEvent(name, data, source, sourceId, buildVersionCode)` — `source` (nadawca, zwykle id pluginu) jest poza JSON-em
`data`; `sourceId` i `buildVersionCode` (opcjonalne, `null` = nieznane) wskazują implementację, która zdarzenie
wyemitowała, i służą deduplikacji (patrz „Routing hybrydowy”).
Flow kończy się błędem tylko wtedy, gdy żadna noga nie może dostarczać (HAL odmówił, a nie ma nogi
lokalnej) i normalnie po `close()`. Stan każdej subskrypcji widać w `subscriptionStates`.

W hybrydzie wzorzec może mieć nogę lokalną (bez tokenu) i zdalną (z tokenem); zdarzenia nogi
lokalnej płyną, nawet gdy zdalna czeka na połączenie lub autoryzację.

**Wzorzec wyłącznie zdalny kończy się błędem połączenia.** Gdy `events()` czeka na HAL (bez nogi lokalnej), a
próba połączenia nie powiedzie się, flow kończy się **tym samym wyjątkiem**, który dostał właściciel próby
(`ServiceUnavailableException`, `HalNotInstalledException`, `ProtocolMismatchException`,
`BackgroundStartRestrictedException`) — także gdy próbę rozpoczęło `connect()`, polecenie zdalne albo start HAL w
tle po poleceniu lokalnym, a subskrypcja tylko na nią czeka. Dotyczy to wszystkich takich wzorców naraz (także
kilku kolektorów jednego wzorca). Gdy połączenie samo zrezygnuje (`RECONNECTING` → `UNAVAILABLE`, bez próby silnika),
oczekujące flow kończą się `ServiceUnavailableException`; silnik nie rozpoczyna wtedy własnej próby. Mieszany wzorzec
(noga lokalna + zdalna) nie kończy się: lokalne zdarzenia płyną dalej, a `subscriptionStates` pokazuje
`PENDING_REMOTE` z `remoteLeg = UNAVAILABLE`; następne udane `connect()` (albo instalacja HAL) dołącza nogę zdalną
tego samego wpisu. Ponowne `events()` po błędzie zaczyna od nowa.

`disconnect()` jest wyjątkiem **z założenia**: stan `DISCONNECTED` po jawnym `disconnect()` nie kończy oczekujących
flow wyłącznie zdalnych — pozostają zarejestrowane i czekają, aż następna operacja lub `connect()` odtworzy sesję
(subskrypcje są wtedy odtwarzane). Błąd dostają dopiero wtedy, gdy połączenie przejdzie w `UNAVAILABLE`.
Most mobilny widzi to jako stan subskrypcji `unavailable`, a kolektor startuje ponownie, gdy łącze wróci
([`mobile-integrations.md`](mobile-integrations.md)).

### Zmiany providerów i katalog

```kotlin
client.providerChanges.collect { change ->          // ProviderChange(reason)
    // reason: REMOTE_CATALOG, LOCAL_CATALOG, CONNECTION, AUTH
    recreatePinnedHandles()
}
val conflicts: List<HalCatalogConflict> = client.catalogConflicts
client.catalogConflictUpdates().collect { /* ... */ }
```

`providerChanges` sygnalizuje, że wybór providera mógł się zmienić (inny domyślny provider lub
implementacja, pojawienie się/zniknięcie providera lub pluginu, przejście online/offline). Operacje bez
przypięcia po prostu użyją nowego wyboru; uchwyty przypięte do providera (`@source`, fasady) należy
utworzyć ponownie. Szum, który nie zmienia scalonego katalogu (samo połączenie, autoryzacja), jest
odfiltrowany. Flow jest zimny — punktem odniesienia jest katalog z chwili zebrania.
`HalCatalogConflict(interfaceId, remoteVersion, localVersion, reason)`; `reason` to
`contract_version_mismatch` lub `contract_method_set_mismatch`.

## API Java

API Java to rodzina `*Async` (funkcje `suspend` nie mają wariantów `@JvmOverloads`). Callbacki to
`java.util.function.Consumer` / `Runnable`.

```java
HalClient client = HalClient.builder(context)
        .clientId("my-pos-app")
        .requestedPermissions("printer")
        .build();

Cancellable op = client.executeAsync("printer.print", "{\"text\":\"Hello\"}",
        result -> Log.i(TAG, "body=" + result.getBody() + " local=" + result.getExecutedLocally()),
        error -> Log.e(TAG, error.getCode() + ": " + error.getMessage()));

Subscription sub = client.on("barcodeScanner.onScan",
        ev -> Log.i(TAG, ev.getName() + " " + ev.getData()),
        err -> Log.w(TAG, "subscription ended: " + err.getCode()));

// później
sub.close();
op.cancel();
client.close();
```

| Operacja | Metody |
|---|---|
| Asynchroniczne (zwracają `Cancellable`) | `connectAsync`, `requestTokenAsync` (także z listą uprawnień), `authenticateAsync`, `executeAsync` (z i bez `paramsJson`), `getStatusAsync`, `getDescribeAsync` |
| Listenery (zwracają `Subscription`) | `on(pattern, listener[, onError])`, `addConnectionStateListener`, `addAuthStateListener`, `addProviderChangeListener` |
| Synchroniczne | `clearToken()`, `disconnect()`, `close()`, `getMode()`, `getCatalogConflicts()` |

Zasady:

- Callbacki idą na `callbackExecutor` buildera (domyślnie wątek główny). Kolejność wywołań zachowana
  tylko dla wykonawcy szeregowego (domyślny taki jest).
- Dla jednej operacji wywoływany jest **dokładnie jeden** z callbacków, chyba że wcześniej wywołano
  `Cancellable.cancel()` — wtedy żaden (także `HalCancelledException` nie trafia do `onError`).
  `cancel()` jest idempotentne i nic nie robi po zakończeniu; `isDone` jest `true` po wyniku, błędzie
  lub anulowaniu. Polecenie zdalne już wysłane jest anulowane w trybie *best effort* — mogło się wykonać.
- Błąd walidacji argumentów (`IllegalArgumentException`, np. pusta lista uprawnień) jest rzucany
  synchronicznie; każdy inny trafia do `onError` jako `HalException`.
- `Subscription.close()` jest idempotentne; po jego powrocie nie dojdzie już żaden callback.
  `on(...)` woła `onError` co najwyżej raz i kończy subskrypcję (np. HAL odmówił uprawnienia).
  Listenery stanu dostają najpierw stan bieżący, potem zmiany.
- Po `close()` klienta nowe operacje kończą się natychmiast `HalDisposedException` w `onError`.

## Wątki

- Metody `suspend` można wołać z dowolnego dyspozytora, także głównego: praca idzie w silniku
  (`Dispatchers.Default`), a bind i handshake AIDL — na `Dispatchers.IO`, nigdy na wątku głównym.
  Callbacki `ServiceConnection` przychodzą na wątku głównym, `IHalCallback` na wątkach Bindera; stan
  połączenia jest chroniony jednym monitorem.
- `Flow` i `StateFlow` zbierasz w dowolnym kontekście; wartości są emitowane w kontekście kolektora.
- API Java: patrz wyżej (`callbackExecutor`).
- Wynik polecenia (JSON) jest tekstem; duże dane (powyżej 64 KiB) idą strumieniem, zob.
  [`protocol-aidl.md`](protocol-aidl.md#przesyłanie-dużych-danych-halpayload).

## Limity czasu

| Limit | Wartość | Uwagi |
|---|---|---|
| Polecenie (`commandTimeout`) | 30 000 ms | `HalTimeoutException`; do usługi wysyłane jest anulowanie. Dotyczy też poleceń lokalnych. |
| Prośba o token (`tokenRequestTimeout`) | 75 000 ms | wlicza dialog zgody; `HalTimeoutException`. Dialog po stronie usługi ma własny limit 60 s ([`error-codes.md`](error-codes.md)). |
| Oczekiwanie na sesję | `commandTimeout` | gdy HAL nie wstał na czas: `ServiceUnavailableException` |
| Bind do HAL Service | 10 000 ms (stałe, wewnętrzne) | brak połączenia: `ServiceUnavailableException` |
| Strumień dużego payloadu | 15 000 ms, maks. 32 MiB | `HalTimeoutException` / `PayloadTooLargeException` |
| Wygaśnięcie tokenu | margines 5 000 ms | token blisko wygaśnięcia jest odnawiany z wyprzedzeniem |

## Polityka ponawiania

Klient ponawia **jedno** polecenie co najwyżej **raz** i tylko po jednoznacznym `HalUnauthorizedException`
(usługa odrzuciła token, zanim cokolwiek wykonała), pod warunkiem że da się mieć nowy token bez udziału
aplikacji: klucz serwisowy albo `autoRequestToken(true)`, lub token odnowiony w międzyczasie przez inną operację.
Odnowienie jest jedno na odrzucenie (współbieżne wywołania współdzielą jedno trwające odnowienie), a odnowiony token,
który też zostanie odrzucony, kończy się stanem `EXPIRED` i wyjątkiem — bez pętli. Taka sama jedna próba
dotyczy odrzucenia tokenu przy `authenticate` nowej sesji.

Nie są ponawiane: przekroczenie czasu, utrata połączenia, anulowanie, `forbidden` i każdy inny błąd —
wynik takiego polecenia jest niejednoznaczny (mogło się wykonać).

`unauthorized` jest zarezerwowany dla kontroli tokenu w HAL, która poprzedza przekazanie polecenia pluginowi.
Plugin, który zwróci taki kod (albo `ErrorType.UNAUTHORIZED`), dociera do klienta jako `CommandFailedException`
z kodem `plugin_error` — HAL robi to w `PluginRegistry`, a lokalny host w `EmbeddedPluginHost`, zanim kod trafi do
`HalErrors.fromWire`. Taki wynik nie jest ponawiany, nie zmienia `authState` i nie kasuje tokenu. Klient nie
sprawdza tokenu dodatkowo: klient AIDL v2 rozmawia tylko z HAL z tej samej rodziny, która remapuje.

## Reconnect i restart usługi

Po **utracie** połączenia (śmierć procesu HAL Service, unbind, zakończenie sesji przez usługę) klient
łączy się sam, bez końca, z opóźnieniem 500 ms, 1 s, 2 s … do `maxReconnectDelay` (deterministycznie, bez
jittera); stan to `RECONNECTING`. Błędy chwilowe (usługa padła, `bindService` zwrócił `false`, błąd lub
przekroczenie czasu handshake) zostają w `RECONNECTING`; trwałe przenoszą w `UNAVAILABLE`.

Każde udane połączenie tworzy **nową** sesję. Silnik odtwarza ją w kolejności: autoryzacja (token
z `TokenStore`, ewentualnie jedno odnowienie) → katalog → ponowne subskrypcje; dopiero wtedy
`connectionState` = `CONNECTED`, a polecenia czekają na koniec odtwarzania, więc nie wyprzedzą
ponownej autoryzacji własnej sesji. Polecenia w toku na starej sesji kończą się
`ServiceUnavailableException`.

Dodatkowo, między `connect()` a `disconnect()`, klient nasłuchuje `ACTION_PACKAGE_ADDED/REMOVED` pakietu
HAL: usunięcie → `UNAVAILABLE` (oczekujący dostają `HalNotInstalledException`); instalacja → natychmiastowa
nowa próba (także po niezgodności protokołu wywołanej zbyt starym HAL). Aktualizacja HAL
(`EXTRA_REPLACING`) jest ignorowana — restart procesu obsługuje zwykły reconnect.

Wersja protokołu inna niż `HalProtocol.VERSION` (2) to trwały `ProtocolMismatchException`, bez pętli.

## Błędy

Wszystko, co wychodzi z API, to `HalException(code, message, cause)` (pakiet
`dev.duma.android.hal.client.core`); wyjątek spoza hierarchii silnik opakowuje w
`CommandFailedException("internal_error")`. `HalErrors.fromWire` dobiera klasę **wyłącznie po kodzie**
(`errorType` jest zbyt zgrubny — `user_denied` i `forbidden` oba są FORBIDDEN, ale tylko drugi to brak
uprawnienia — i trafia jedynie do `CommandFailedException.errorType`).

| Klasa | `code` | Znaczenie |
|---|---|---|
| `HalNotInstalledException` | `hal_not_installed` | HAL Service nie jest zainstalowany |
| `ProtocolMismatchException` | `protocol_mismatch` | niezgodna wersja protokołu AIDL |
| `ServiceUnavailableException` | `service_unavailable` | brak połączenia z HAL, utrata sesji, brak hosta lokalnego dla trasy lokalnej |
| `BackgroundStartRestrictedException` | `background_start_restricted` | Android odmówił startu usługi z tła |
| `HalUnauthorizedException` | `unauthorized` | token odrzucony lub brak tokenu |
| `HalForbiddenException` | `forbidden` | brak uprawnienia do metody lub zdarzenia |
| `HalTimeoutException` | `timeout` | przekroczono limit czasu |
| `HalCancelledException` | `cancelled` | anulowano |
| `HalDisposedException` | `disposed` | klient zamknięty |
| `PayloadTooLargeException` | `payload_too_large` | payload ponad limit |
| `CommandFailedException` | kod z protokołu | każdy inny błąd HAL lub pluginu (`device_unavailable`, `invalid_params`, `user_denied`, `plugin_error`, …); `errorType` — nazwa `ErrorType` z protokołu |

Kody protokołu są wspólne dla wszystkich kanałów: [`error-codes.md`](error-codes.md). Odmowa tokenu
(`HalErrors.TOKEN_DENIAL_CODES`: `user_denied`, `invalid_key`, `key_expired`, `restriction_mismatch`;
`HalErrors.isTokenDenial(e)`) oznacza, że ponowienie z tymi samymi danymi nie pomoże; klient nie
odnawia wtedy tokenu w pętli.

## `@InternalHalApi`

Adnotacja `@InternalHalApi` (opt-in na poziomie `ERROR`) oznacza API dla modułów mostu
(`hal-client-bridge`) i testów, które może się zmienić bez uprzedzenia: `HalClient.sessionInvalidations`
(powody `token_revoked` / `token_expired`), `HalClient.authRequirement(name, target)` (`AuthRequirement`:
`NONE`, `PARTIAL`, `REQUIRED`; `AuthTarget`: `METHOD`, `EVENT`), `HalClient.hasLocalRuntime`,
`HalClient.catalog(method, paramsJson, queryRemote)` (katalog współdzielony dla mostu; zwraca `CatalogOutcome`:
`HalResult` + `remoteFailure`) oraz `HalClientBuilder.remoteConnectionFactory(...)`. Aplikacje ich nie używają.

## Pluginy osadzone (PRIVATE / SHARED)

Aplikacja może zawierać pluginy HAL i używać ich w procesie. `HalEmbeddedPlugins.install(application) { … }`
w `Application.onCreate` rejestruje host; `register(factory, exposure)` przyjmuje
`PluginExposure.PRIVATE` (domyślnie — tylko ta aplikacja, trasy lokalne i fallback offline) lub `SHARED`
(dodatkowo dla HAL przez usługę providera, jako kandydat `APP_EMBEDDED`).

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        HalEmbeddedPlugins.install(this) {
            register(factory = { DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
            register(factory = { InternalPlugin() })           // PRIVATE
        }
    }
}
```

Szczegóły — sloty providera, manifest, generator, autodiagnostyka, kontrola wołającego, cykl życia
dzierżaw — w [`embedded-plugins.md`](embedded-plugins.md). Ranking kandydatów jednego `pluginId`
(`BUILT_IN`, `EXTERNAL`, `APP_EMBEDDED`), preferencje i przełączanie: [`plugin-sources.md`](plugin-sources.md).

## Routing hybrydowy

W `HalMode.AUTO` z hostem `HybridRouter` najpierw ustala **logicznego providera**, a dopiero potem miejsce
wykonania. Reguły, od góry, pierwsza pasująca wygrywa:

1. Trasa prywatna (`localRoute`/`localRoutePrefix`) — lokalnie, także online.
2. Offline (brak połączenia, autoryzacji lub katalogu HAL) i lokalny katalog obsługuje metodę — lokalnie;
   równolegle klient próbuje podnieść HAL w tle (poza stanem `UNAVAILABLE`).
3. Online, metoda natywna pluginu, którego aktywną implementacją HAL jest **własny komponent `SHARED`**
   tej aplikacji **i którą HAL wymienia w katalogu dla tej sesji** — lokalnie; w przeciwnym razie przez HAL.
4. Online, metoda interfejsu — kolejność providerów HAL plus własne providery `PRIVATE` (po HAL),
   rozstrzygane `ProviderResolver`em (`method@provider`, cechy); provider prywatny (HAL go nie zna) — lokalnie;
   provider, którego aktywną implementacją jest własny komponent — lokalnie tylko gdy HAL wymienia tę metodę
   interfejsu dla tej sesji; reszta przez HAL.
5. `system.*` i metody nieznane — przez HAL.
6. Zdarzenia: noga lokalna własnego pluginu `SHARED` niesie tylko zdarzenia, które HAL wymienia dla tej sesji
   (zdarzenia pluginu i interfejsów, które udostępnia); pluginy `PRIVATE` nie są filtrowane. Filtr działa na każde
   zdarzenie nogi lokalnej (`CommandRouter.acceptLocalEvent`), więc także gdy wzorzec z wildcardem dołączył nogę
   lokalną przez inne, widoczne zdarzenie; offline (bez sesji HAL) nic nie jest odfiltrowane. Zdarzenie HAL jest
   odrzucane jako duplikat tylko wtedy, gdy **(a)** wyemitowała je własna instancja `SHARED` tej aplikacji **i (b)**
   ta sama noga lokalna je dostarcza — zdarzenie ukryte przed nogą lokalną nigdy nie ginie jako „duplikat”.
   Warunek (a) rozstrzyga tożsamość, którą zdarzenie niesie samo (`HalEvent.sourceId` i `buildVersionCode`, z
   `onEvent` — [`protocol-aidl.md`](protocol-aidl.md)): zdarzenie jest „nasze”, gdy `sourceId` równa się komponentowi
   lokalnego wpisu (a gdy znany jest build po obu stronach, także `buildVersionCode`). Katalog HAL nie jest wtedy
   czytany, więc po `system.plugins.changed` pierwsze zdarzenia nowej kopii (także skany) nie giną, zanim wróci
   odświeżony `system.describe`. Zdarzenie bez tożsamości (starszy HAL, źródło bez informacji) wraca do reguły
   katalogowej: aktywna implementacja `source` w ostatnim katalogu. Kto ma wątpliwość, przyjmuje zdarzenie — rzadki
   duplikat jest lepszy niż zgubiony skan. Decyzja dotyczy tożsamości, nie treści, więc dwa identyczne zdarzenia
   sprzętowe pozostają dwoma zdarzeniami. Werdykt „duplikat” obowiązuje tylko subskrypcje, które same mają nogę
   lokalną; subskrypcja bez nogi lokalnej dostaje zdarzenie zdalne zawsze.

Lokalny runtime nie ma warstwy uprawnień (token, `super`, `experimental`), więc o tym, czy sesja może wywołać
metodę, decyduje wyłącznie HAL: **metoda, której katalog HAL (`system.describe` bez `withSuper` i
`withExperimental`) nie wymienia dla tej sesji, nigdy nie jest wykonywana lokalnie „na skróty”** — także gdy jej
właścicielem jest własny plugin `SHARED`, a nazwa pasuje do jego capability (metoda ukryta uprawnieniami,
`superRequired`, `experimental` albo literówka). Router niczego nie odrzuca sam: trasa idzie przez HAL, który
odpowiada własnym błędem (`forbidden`, `unsupported_method`, …) jak każdemu innemu klientowi. Kosztem jest jedno
wywołanie Binder dla własnych metod `super`/`experimental`. Polecenie przypięte do providera prywatnego
(`printer.cut@app.printer`) zostaje lokalne. Offline nic nie jest filtrowane — decyduje lokalny deskryptor.

Własny plugin `SHARED` wyłączony lub nieznany w HAL nigdy nie jest wykonywany lokalnie „na skróty”: HAL
odpowie, że jest niedostępny. Interfejs o kontrakcie niezgodnym z HAL idzie wyłącznie do HAL i jest
raportowany w `catalogConflicts`. Gdy HAL wybierze **inną** kopię pluginu, który aplikacja też osadza jako
`SHARED`, `OwnershipCoordinator` (działa, dopóki klient jest otwarty, a katalog HAL jest wiarygodny: połączenie,
autoryzacja) każe lokalnej instancji zwolnić sprzęt; plugin, którego HAL w ogóle nie
wymienia, zostaje bez zmian. Pełna tabela decyzyjna jest w KDoc `HybridRouter`.

**Zwolnienie lokalnej kopii przed pierwszym poleceniem do HAL.** Zwolnienie jest *oczekiwane*
(`LocalPluginRuntime.releaseOwnershipAndAwait` wraca dopiero po `dispose` instancji, razem z dokończeniem
wykonań w toku), a koordynator zwalnia pluginy po kolei, nie równolegle. Reguła „HAL trzyma żywy lease
`REMOTE` na tej kopii, więc jej nie zwalniamy” jest sprawdzana atomowo z samym zwolnieniem, pod blokadą
hosta (`releaseOwnershipUnlessRemoteLeased`), bo lease może powstać, gdy zwolnienie wcześniejszego pluginu
jeszcze trwa. Dodatkowo `HalEngine` przed *pierwszą* próbą polecenia kierowanego do HAL wywołuje
`CommandRouter.localOwnersToRelease` (dla `HybridRouter`: logiczny właściciel metody, jeśli HAL uruchamia
jego inną kopię, a nasza go nie oddała albo oddaje) i czeka na zwolnienie. Oczekiwanie bramki i samo polecenie mają każde własny limit `commandTimeoutMs`, więc w najgorszym
przypadku całość trwa ok. 2 × `commandTimeoutMs`; zwolnienie zakończone reclaimem (lease `REMOTE`, lokalne wykonanie
z routera, `reclaimOwnership`) kończy oczekiwanie od razu, bez czekania na limit.
Flaga `ownershipReleased` w katalogu wstaje, gdy zwolnienie się *zaczyna* (przed `dispose`, wykonania w toku jeszcze
dochodzą), dlatego bramka pyta o kopię także wtedy: zwolnienie hosta jest idempotentne, wraca od razu, gdy instancji
już nie ma, a w przeciwnym razie czeka na trwające `dispose`. Błąd lub
timeout zwolnienia jest tylko logowany: polecenie i tak idzie do HAL. Gwarancja jest wąska:
**żadne polecenie zdalne nie startuje, dopóki lokalna kopia tej aplikacji nadal trzyma urządzenie**.

Poza tą gwarancją zostają okna, których klient nie zamknie (świadomie, razem z zachowaniem HAL):
HAL uruchamia własną kopię przy starcie, gdy aplikacja działa offline na swojej; klient bez autoryzacji,
a HAL nadal trzyma kopię B; starsze bundle bez potwierdzonego zwolnienia (zob.
[`plugin-contract.md`](plugin-contract.md)); oraz odzyskanie zwolnionej kopii przez lokalny `execute`
z nieaktualnym katalogiem tuż po ustąpieniu.

Wywołanie lokalne, któremu własna kopia ustąpiła *po* decyzji routera (katalog był jeszcze nieaktualny), a *przed*
jego startem — host odpowiada kodem `ownership_released` (`HalErrors.OWNERSHIP_RELEASED`), nic się nie wykonało —
`HalEngine` rozstrzyga jeszcze raz na bieżącym stanie: jeśli router kieruje już do HAL (katalog dogonił zmianę),
polecenie idzie do HAL (z bramką zwolnienia jak zwykle); jeśli nadal lokalnie, błąd wraca do wywołującego. Inne
błędy lokalne nie są powtarzane. Bez tego wywołanie przegrywające wyścig z `OwnershipCoordinator` kończyłoby się
błędem mimo że HAL ma działającą kopię.

## AIDL v2

Kontrakt (`IHalService.getProtocolVersion()` = 2, `openSession`, jednokierunkowe wywołania
`IHalSession` z `requestId`, `IHalCallback`) i `HalPayload` (do 64 KiB w transakcji, powyżej
strumieniem) opisuje [`protocol-aidl.md`](protocol-aidl.md). Klient obsługuje wyłącznie v2; zgodności
z v1 nie ma. Sesje są niezależne — każdy `HalClient` ma własną tożsamość, token i subskrypcje.

## Aplikacja przykładowa

[`clients/android/example`](../../clients/android/example/README.md) (moduł `:clients:android:example`)
pokazuje tryby Remote, Standalone i Hybrid, token, katalog scalony, konsolę poleceń, monitor zdarzeń,
wybór providera, dziennik zmian oraz przykład w Javie. Opis ról i budowania znajduje się w jej README.
