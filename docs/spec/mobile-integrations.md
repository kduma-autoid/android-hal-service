# Integracje mobilne: Expo, Capacitor i .NET MAUI

## .NET for Android i MAUI

[Klient C#](../../clients/dotnet/README.md) korzysta z publicznego API asynchronicznego `hal-client`.
Natywne SDK obsługuje tokeny, ponowne łączenie, routing oraz katalog offline. Dla aplikacji osadzających
pluginy zadanie MSBuild generuje `HalGeneratedPlugins.java` i manifest usług w katalogu pośrednim.
`HalBridgeInitProvider` instaluje pluginy przed uruchomieniem aplikacji, tak jak w integracjach JS.
[Przykład MAUI](../../clients/dotnet/example/README.md) zawiera prywatny interfejs demo i współdzielony
plugin `demo.alpha`. APK jest dostępny w wydaniu jako `example-maui-<wersja>.apk`.

## Expo i Capacitor

Aplikacje Expo (React Native) i Capacitor używają HAL przez ten sam klient TypeScript co aplikacje
webowe (`HalClient` z `@kduma-autoid/hal-client`), ale na Androidzie z transportem **natywnym**: wywołania
trafiają przez cienki adapter do modułu `hal-client-bridge` i dalej do `HalClient` z
[`android-client-sdk.md`](android-client-sdk.md). Dzięki temu aplikacja ma polecenia przez Binder do HAL
Service oraz [pluginy osadzone](embedded-plugins.md) wykonywane w procesie aplikacji, bez
żadnego serwera HTTP.

| Pakiet npm (`@kduma-autoid/…`) | Katalog | Rola |
|---|---|---|
| `hal-client-transport-native` | `clients/ts/packages/transport-native` | kontrakt mostu (`NativeHalBridge`), `createNativeHalClient`, fixture `bridge-contract.json` |
| `hal-client-native-config` | `clients/ts/packages/native-config` | narzędzia build-time (Node): walidacja konfiguracji, Gradle, manifest, `HalGeneratedPlugins.kt`; bez zależności od Expo i Capacitora |
| `hal-client-expo` | `clients/ts/packages/expo` | moduł Expo (Android), config plugin, fallback web |
| `hal-client-capacitor` | `clients/ts/packages/capacitor` | plugin Capacitora (Android), hook `hal-capacitor-sync`, fallback web |

Instalacja pakietów: [`distribution.md`](distribution.md) (sekcje 3.4 i 3.5). README pakietów:
[`expo`](../../clients/ts/packages/expo/README.md), [`capacitor`](../../clients/ts/packages/capacitor/README.md),
[`native-config`](../../clients/ts/packages/native-config/README.md). Aplikacje przykładowe:
[`clients/ts/examples/expo`](../../clients/ts/examples/expo/README.md),
[`clients/ts/examples/capacitor`](../../clients/ts/examples/capacitor/README.md).

## Instalacja przykładów na Androidzie

Z [GitHub Releases](https://github.com/kduma-autoid/android-hal-service/releases) pobierz
`example-expo-<wersja>.apk` lub `example-capacitor-<wersja>.apk`. Możesz zainstalować oba obok
siebie oraz obok natywnych przykładów. Każdy zawiera kod JavaScript i współdzielony plugin
`demo.alpha`. Działa samodzielnie, bez Expo Go, Metro i Vite. Jeśli był wcześniej zainstalowany
lokalny build debug tej samej aplikacji, Android może wymagać jego odinstalowania z powodu
innego podpisu. Odinstalowanie usuwa dane tej aplikacji.

Workflow `Build` buduje oba przykłady z SDK z tego samego commitu. W przebiegach bez tagu podpisane
APK trafiają do artefaktu `android-artifacts` z identyfikatorem commitu zamiast wersji.


## Fabryki klienta

```ts
import { createExpoHalClient } from '@kduma-autoid/hal-client-expo';
// lub: import { createCapacitorHalClient } from '@kduma-autoid/hal-client-capacitor';

const client = createExpoHalClient({
  clientId: 'my-pos-app',
  requestedPermissions: ['printer', 'barcodeScanner'],
  baseUrl: 'http://localhost:8400',   // tylko web; Android ignoruje
});

await client.requestToken();
const result = await client.execute('printer.print', params, { onMeta: (m) => console.log(m.provider, m.local) });
const off = await client.on('barcodeScanner.onScan', (name, data, meta) => console.log(name, data, meta?.source));
await off();
client.dispose();
```

Platforma jest wybierana w chwili wywołania, a moduł natywny jest ruszany tylko na Androidzie, więc jeden
bundle działa wszędzie.

| Platforma | `createExpoHalClient` (`Platform.OS`) | `createCapacitorHalClient` (`Capacitor.getPlatform()`) |
|---|---|---|
| `android` | `createNativeHalClient` na module Expo `HalClient`; bez development buildu (Expo Go) rzuca `HalNativeModuleMissingError` (`code: 'native_module_missing'`) | `createNativeHalClient` na pluginie Capacitora `HalClient` |
| `web` | `createWebHalClient` (HTTP: polecenia i token; WebSocket: zdarzenia) | j.w. |
| inne (iOS…) | `HalNotSupportedError` (`code: 'not_supported'`) | `HalNotSupportedError` (`code: 'not_supported'`) |

Na Androidzie opcje sieciowe (`baseUrl`, `host`, `port`, WebSocket) są ignorowane. Używane są
`clientId`, `serviceKey`, `requestedPermissions`, `tokenStore`, `logger`, `autoRequestToken`,
`timeout` i `tokenRequestTimeout` (przekazywane do mostu jako `commandTimeoutMs` i `tokenTimeoutMs`; po
stronie JS dodatkowo działa zegar ochronny = wartość + 5 s, kończący się `HalTimeoutError` bez ponawiania).
Odnawianiem tokenu steruje JS (`TokenManager`); strona natywna trzyma tylko sesję Binder i token
przekazany przez `setToken`. Wywołania rozstrzygające się na pluginie osadzonym działają lokalnie i nie
wymagają tokenu — klient najpierw pyta most (`authRequirement`), więc dialog zgody się nie pojawia.

### Katalog urządzeń offline (`system.describe`, `system.status`)

Aplikacja z pluginami osadzonymi widzi swój katalog także bez HAL i bez tokenu. Dla `system.describe` i
`system.status` most odpowiada `authRequirement` = `partial` (gdy jest host lokalny; bez niego `required`
jak dotąd), a samo `execute` zwraca **katalog współdzielony** ([`android-client-sdk.md`](android-client-sdk.md)),
czyli to samo co typowane `getDescribe()` / `getStatus()` po stronie Kotlina:

- z tokenem i działającym HAL: `"mode":"online"`, katalog HAL scalony z pluginami aplikacji (po jednym wpisie
  na `pluginId`); `system.status` dostaje dodatkowo obiekt `"local"`;
- bez HAL, bez tokenu, z odrzuconym tokenem lub po `disconnect(true)`: `"mode":"offline"`, tylko pluginy
  aplikacji (`implementation.source = "app_embedded"`, `"local":true`), providery lokalnych interfejsów w
  `interfaces[].providers[]` i — jeśli HAL był pytany — `"remoteError":{"code","message"}`. Ciało
  `system.status` offline to `{"mode":"offline","local":{"plugins":[…]},"remoteError":{…}}`: nie ma w nim
  `uptime`, `plugins` ani `transports` (w TS: `isOfflineStatus(status)`). Koperta `execute` ma `"local":true`.

Po stronie TS most mapuje `partial` na `ICommandTransport.requiresAuth(...) === 'optional'` ("użyj lub odnów
token, jeśli klient potrafi to zrobić sam, nigdy nie zawodź z braku tokenu"). `HalClient.execute` dla `'optional'`:
gdy `TokenManager` potrafi odnawiać token sam (`canRenewAutomatically`: `serviceKey` lub `autoRequestToken`),
próbuje to zrobić przed wywołaniem; przy `autoRequestToken` i braku tokenu może to pokazać dialog zgody HAL już
przy pierwszym wywołaniu katalogu. Nieudane lub odrzucone odnowienie nigdy nie kończy wywołania błędem:
wywołanie przebiega wtedy bez tokenu (offline). W przeciwnym razie klient nie wywołuje `requestToken` ani
`onTokenExpired`, a we wszystkich przypadkach nie ustawia stanu `expired` i nie ponawia wywołania. Dzięki temu
fasady (`ScaleClient.detect`, `PrinterClient`…) działają offline, a bez `autoRequestToken` i klucza serwisowego
także bez dialogu zgody. Kształt ciał offline pilnuje fixture
`clients/ts/packages/transport-native/contract/offline-describe.json`: `RealClientTest` (Kotlin) porównuje z nim
rzeczywiste wyjście mostu, a testy TS karmią nim prawdziwe fabryki `createExpoHalClient` /
`createCapacitorHalClient`. Web (HTTP/WebSocket) nie ma katalogu lokalnego: tam `system.describe` i
`system.status` nadal wymagają HAL i tokenu.

Błędy natywne mają postać `{ code, message }`: kody HAL ([`error-codes.md`](error-codes.md)) oraz kody mostu
(`service_unavailable`, `service_not_installed`, `request_timeout`, `cancelled`); w JS to `HalError(code)`,
`HalConnectionError` lub `HalTimeoutError`.

## Kontrakt mostu natywnego

Fixture `clients/ts/packages/transport-native/contract/bridge-contract.json` jest jedynym opisem granicy
JS ↔ Kotlin. Sprawdzają go oba światy: vitest `bridge-contract.test.ts` (strona TS) i `BridgeContractTest`
w `hal-client-bridge` (stałe `BridgeContract` oraz rzeczywiste payloady `HalBridge`) — rozjazd psuje oba
zestawy. Fixture jest kontraktem: nie edytuje się go po to, by test przeszedł.

**Metody** (12, `NativeHalBridge`): `createClient`, `closeClient`, `connect`, `disconnect`,
`getConnectionState`, `requestToken`, `setToken`, `execute`, `cancel`, `subscribe`, `unsubscribe`,
`authRequirement`. Każdy klient JS ma własną sesję natywną, identyfikowaną przez *bridge clientId* zwrócony
z `createClient` (to nie jest biznesowe `clientId` aplikacji).

**Zdarzenia** (`addListener`):

| Zdarzenie | Pola wymagane | Pola opcjonalne |
|---|---|---|
| `halEvent` | `clientId`, `event`, `data` | `source` (id pluginu nadawcy, poza JSON-em `data`) |
| `halConnectionState` | `clientId`, `state` | `reason`, `error` |
| `halAuthState` | `clientId`, `state` | `token` (odrzucony) |
| `halSessionInvalidated` | `clientId` | `reason` |
| `halSubscriptionState` | `clientId`, `pattern`, `remote` | `error` |

**Wartości**: `connectionStates` = `disconnected`, `connecting`, `connected`, `reconnecting`,
`unavailable`; `authStates` = `unauthenticated`, `authenticated`, `rejected`; `remoteSubscriptionStates`
= `pending`, `active`, `denied`, `unavailable`; `authRequirements` = `none`, `partial`, `required` (`partial` dla metody: `system.describe` / `system.status` z hostem lokalnym).

**Obiekty**: `createClientOptions` (`clientId`, `commandTimeoutMs`, `tokenTimeoutMs`), `tokenRequest`
(`clientId`, `serviceKey`, `requestedPermissions`), `tokenResult` (`token`, `permissions`, `expiresAt`),
`executeResult` (`result`, `provider`, `sourceId`, `local`). Wynik polecenia jest opakowany, bo wyniki
pluginów Capacitora muszą być obiektami.

`halAuthState` = `rejected` oznacza wyłącznie odrzucenie tokenu przez HAL przed przekazaniem polecenia pluginowi
(`unauthorized`). Błąd `plugin_error` — także ten, w który HAL zamienia `unauthorized` zwrócony przez sam plugin
(patrz [error-codes.md](error-codes.md)) — nie wysyła `rejected`, nie kasuje tokenu i nie jest ponawiany ani przez
silnik natywny, ani przez `withAuthRetry` po stronie JS. Bezpieczeństwo ponawiania względem `unauthorized` zwracanego
przez pluginy wymaga HAL z tą zmianą; starszy HAL przepuszcza taki kod bez zmian, a fasada JS nie ma jak go odróżnić
od odrzucenia tokenu (dotyczy to też klienta webowego/HTTP, gdzie nie ma wywołania `authenticate`).

Subskrypcja wyłącznie zdalna, której połączenie z HAL się nie udało, kończy kolektor błędem połączenia, a most
raportuje `halSubscriptionState` z `remote` = `unavailable`; wzorzec nadal jest *chciany* i kolektor startuje ponownie,
gdy łącze wróci lub JS ponownie przekaże token.

`setToken` wraca od razu, a silnik natywny przejmuje token asynchronicznie. Kolektor subskrypcji, który wystartował
przed tym przejęciem, kończy się błędem `unauthorized` ("brak tokenu"), co nie jest odrzuceniem tokenu przez HAL: most
nie wysyła wtedy `rejected`, nie kasuje tokenu i podłącza kolektor ponownie, gdy silnik już go ma.

To samo dotyczy poleceń (`execute`, `system.describe`/`system.status`): wywołanie, które zaczyna się, zanim silnik przejął
świeżo przekazany token, najpierw czeka na to przejęcie (czekanie jest częścią wywołania, więc `cancel` i `closeClient`
je przerywają; limit to `commandTimeoutMs` klienta, domyślnie 30 s), a dopiero potem jest wykonywane. Gdy limit minie,
polecenie rusza mimo to, ale jego ewentualne `unauthorized` nie jest przypisywane tokenowi, którego silnik nie dostał:
most nie wysyła `rejected` i go nie kasuje. Werdykt o tokenie wydaje się tylko wtedy, gdy silnik go miał w chwili
rozpoczęcia wywołania.

`halSessionInvalidated` oznacza utratę sesji Binder (most nie trzyma już przekazanego tokenu).
Subskrypcje **nie** giną: silnik natywny jest właścicielem subskrypcji i odtwarza je po ponownym
przekazaniu ważnego tokenu — JS nie subskrybuje od nowa. Wzorzec hybrydowy ma część lokalną (startuje od razu)
i zdalną (po połączeniu i autoryzacji); `halSubscriptionState` raportuje tę drugą, więc odmowa lub
niedostępność HAL nie psuje części lokalnej.

### Reset przy ładowaniu

Przeładowanie JS (Fast Refresh, `reload` w Expo; przeładowanie WebView w Capacitorze) zachowuje
instancję natywną, a z nią klientów poprzedniego kontekstu (połączenia Binder, subskrypcje, polecenia w
toku). Dlatego przy pierwszym utworzeniu adaptera w danym kontekście JS wywoływane jest raz
`closeAll()` modułu/pluginu, a wszystkie wywołania czekają na jego zakończenie (po błędzie następna próba
ponawia). `closeAll` nie należy do fixture'a — to metoda adaptera, nie `NativeHalBridge`. Zniszczenie
kontekstu aplikacji Android (Expo `OnDestroy`) zamyka wszystkich klientów natywnych. Nie twórz klientów z
dwóch kontekstów JS jednocześnie.

## Konfiguracja pluginów osadzonych

Lista pluginów osadzonych jest ustalana **podczas budowania**; żaden framework nie ładuje bibliotek
dynamicznie z JS. Ten sam kształt konfiguracji obowiązuje w opcjach pluginu Expo (`app.json`) i w
`plugins.HalClient` w `capacitor.config.*`; walidacja i generowanie leżą w
`@kduma-autoid/hal-client-native-config`.

```ts
{
  embeddedPlugins: [
    {
      artifact: 'plugin-generic-demo-lib',
      pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
      exposure: 'shared',
      pluginId: 'demo.alpha',
      label: 'Demo Alpha',     // opcjonalnie
      version: 1,              // opcjonalnie
    },
  ],
  mavenUrl: 'https://hal-registry.duma.dev/maven',   // domyślnie
  sdkVersion: '0.0.17',                              // domyślnie: wersja pakietu npm
}
```

| Pole | Opis |
|---|---|
| `embeddedPlugins[].artifact` | krótka nazwa (`plugin-generic-demo-lib` → `dev.duma.android.hal:plugin-generic-demo-lib:<sdkVersion>`) lub pełne `group:name:version`; klasyfikatory i zakresy są odrzucane |
| `embeddedPlugins[].pluginClass` | w pełni kwalifikowana klasa `HalPlugin` z publicznym konstruktorem bez argumentów; klasę zagnieżdżoną zapisuj jako `Outer.Inner` (bez `$`) |
| `embeddedPlugins[].exposure` | `private` (domyślnie) lub `shared` — jak `PluginExposure` w [`embedded-plugins.md`](embedded-plugins.md) |
| `embeddedPlugins[].pluginId` | **wymagane dla `shared`** (trafia do `plugin.id`), unikalne wśród pluginów `shared` |
| `embeddedPlugins[].label`, `.version` | opcjonalnie: etykieta i liczba całkowita ≥ 0 (`plugin.label`, `plugin.version`) |
| `mavenUrl` | repozytorium Maven; tylko `https:`, bez poświadczeń w URL |
| `sdkVersion` | wydanie SDK, domyślnie wersja pakietu npm |
| `mavenLocal`, `extraMavenRepositories` | wyłącznie rozwojowe: `~/.m2` oraz dodatkowe repozytoria `https:`/`file:` (po repozytorium HAL) |

Reguły: nieznane klucze są błędem; maksymalnie 16 pluginów `shared` (sloty providera); `pluginClass` nie
może się powtarzać. Błąd walidacji to `HalNativeConfigError` wskazujący pole
(`embeddedPlugins[1].pluginId: is required (non-empty) when exposure is 'shared'`) i przerywa
`expo prebuild` / `cap sync`.

**`pluginId` jest wymagane dla pluginów `shared`.** Przykład w planie
([`docs/plans/hal-sdk-natywny-klient.md`](../plans/hal-sdk-natywny-klient.md), §14) pomija to pole —
zgodnie z kodem trzeba je podać, bo manifest providera musi znać `plugin.id` przed uruchomieniem pluginu.

### Co jest generowane

Z jednej konfiguracji powstaje to samo, niezależnie od frameworka:

1. **Repozytorium Maven** — blok w Gradle (Kotlin i Groovy): opcjonalnie `mavenLocal()`, repozytorium
   HAL, potem `extraMavenRepositories`.
2. **Zależności** (`implementation`): `hal-client-bridge` zawsze; `hal-client-embedded` przy dowolnym
   pluginie osadzonym; `hal-client-provider` przy dowolnym pluginie `shared`; potem artefakty pluginów.
3. **Usługi providera** — po jednym `<service>` na plugin `shared`
   (`dev.duma.android.hal.client.provider.HalPluginSlot<n>` z meta-data `plugin.id`, `plugin.source=app_embedded`,
   `plugin.version`, opcjonalnie `plugin.label`). Tekst jest bajt w bajt taki sam jak z Kotlinowego
   `ProviderManifestGenerator`; specyfikacja formatu i escapowania: [`embedded-plugins.md`](embedded-plugins.md#generator-expo-capacitor).
4. **`HalGeneratedPlugins.kt`** w `android/app/src/main/java/dev/duma/android/hal/generated/` — obiekt
   `dev.duma.android.hal.generated.HalGeneratedPlugins` z `@JvmStatic fun install(application)`, który
   woła `HalEmbeddedPlugins.install` z `register(factory = { Klasa() }, exposure = PluginExposure.…)` dla
   każdego wpisu. Plik jest usuwany, gdy brak pluginów osadzonych; plik pod tą ścieżką, którego nie
   wygenerowało narzędzie, nigdy nie jest nadpisywany (błąd z prośbą o przeniesienie).

Rejestr instaluje `HalBridgeInitProvider` (`hal-client-bridge`): `ContentProvider` utworzony **przed**
`Application.onCreate`, który wyszukuje `HalGeneratedPlugins` po nazwie w classloaderze aplikacji i
wywołuje `install` (raz na proces). To jedyny punkt wykonujący się w każdym starcie procesu — także gdy HAL
uruchamia proces providera bez UI i bez środowiska JS. Brak klasy to no-op (aplikacja bez pluginów
osadzonych); inny błąd jest logowany i połykany, żeby start aplikacji się nie wywrócił. Dlatego
`hal-client-bridge` nie ma zależności kompilacji od `hal-client-embedded`.

### Expo

Config plugin (`app.plugin.js`, opcje w `app.json`) działa podczas `expo prebuild`:

- `android/build.gradle` — oznaczony blok `allprojects { repositories { … } }` na końcu;
- `android/app/build.gradle` — linie `implementation(...)`;
- `AndroidManifest.xml` — usługi providera (reszta manifestu nietknięta);
- `HalGeneratedPlugins.kt` — jak wyżej.

Wymaga Expo SDK 58+ i **własnego development buildu** (`npx expo run:android`, EAS z `developmentClient`)
albo produkcyjnego APK — Expo Go nie zawiera modułu. Zmiana opcji wymaga ponownego `prebuild` i builda
natywnego. Gdy główny `build.gradle` używa `dependencyResolutionManagement` z `FAIL_ON_PROJECT_REPOS`,
repozytorium trzeba dodać ręcznie do `settings.gradle`.

### Capacitor

Hook `hal-capacitor-sync` (podpięty w `package.json` jako `capacitor:sync:after`) działa po każdym
`cap sync`/`add`/`update` i pomija wszystkie platformy poza `android`. Konfigurację czyta, w kolejności,
z: `CAPACITOR_CONFIG` (ustawiany przez Capacitor dla hooków; w pełni wyliczona, także z TypeScriptu),
loadera `@capacitor/cli` (przy ręcznym `npx hal-capacitor-sync [--project <dir>]`), a w ostateczności z
`capacitor.config.json|js|mjs|cjs` (`.ts` wymaga jednego z dwóch pierwszych). Modyfikuje:

| Plik | Zmiana |
|---|---|
| `android/build.gradle` (`allprojects { repositories {`) lub `settings.gradle` przy `dependencyResolutionManagement` | blok repozytorium (`// <hal:repositories>`); zawsze, bo biblioteka pluginu zależy od `hal-client-bridge` |
| `android/app/build.gradle(.kts)` | zależności (`// <hal:dependencies>`) |
| `android/app/src/main/AndroidManifest.xml` | usługi providera (`<!-- <hal:provider-services> -->`) |
| `…/hal/generated/HalGeneratedPlugins.kt` | rejestr pluginów |

Kod Kotlin rejestru wymaga obsługi Kotlina w module aplikacji: AGP 9 (szablon Capacitora 9) ma ją
wbudowaną; przy AGP 8 trzeba dodać `apply plugin: 'kotlin-android'` (hook ostrzega). Błąd (zła
konfiguracja, plik niemożliwy do załatania — komunikat podaje, jakie znaczniki dodać ręcznie, brak projektu
Android) kończy hook kodem 1.

## Idempotencja i usuwanie

Każda zmiana w plikach tekstowych leży między znacznikami (`// <hal:id>` w Gradle, `<!-- <hal:id> -->` w
manifeście) i jest podmieniana w miejscu (`upsertBlock`). Dlatego:

- ponowne uruchomienie (`expo prebuild` z `--clean` lub bez, kolejne `cap sync`) daje identyczne pliki;
- zmiana konfiguracji aktualizuje bloki zamiast je duplikować;
- usunięcie pluginu z opcji usuwa jego usługę, zależność i wpis w rejestrze; brak pluginów `shared`
  usuwa blok usług z manifestu, a brak jakichkolwiek pluginów osadzonych — `HalGeneratedPlugins.kt`
  (zostają repozytorium i `hal-client-bridge`, bo klient zdalny ich potrzebuje).

Wynik jest zwykłym, czytelnym tekstem, który można zatwierdzać w repozytorium.

## Web

Na webie nie ma pluginów osadzonych ani generatora. Klient używa HTTP (polecenia, token) i WebSocketu
(zdarzenia) przeciw HAL Service dostępnemu z przeglądarki (`baseUrl` albo `host`/`port`/`secure`; CORS,
a dla strony `https` także TLS). WebSocket otwiera się przy pierwszej subskrypcji lub `client.connect()`.
Surowy plugin Capacitora na webie odrzuca każdą metodę (`UNAVAILABLE`); `createCapacitorHalClient` go
nie woła. Protokoły: [`protocol-http.md`](protocol-http.md), [`protocol-ws.md`](protocol-ws.md).

## Testy

Zob. [`testing.md`](testing.md): fixture'y kontraktowe (`bridge-contract.json`,
`provider-manifest.json`) współdzielone przez Kotlin i TypeScript.
