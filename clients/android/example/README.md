# Aplikacja przykładowa klienta HAL (`:clients:android:example`)

Jedna baza kodu, trzy instalowalne role (warianty `role`), plus niezależny bundle z `DemoBetaPlugin`
(`:plugins:generic:plugin-generic-demo-beta-bundle`). Razem pozwalają przejść ręcznie główny scenariusz
integracyjny z planu (§18.4) na prawdziwych APK. Powiązane: [`docs/spec/embedded-plugins.md`](../../../docs/spec/embedded-plugins.md),
[`docs/spec/plugin-sources.md`](../../../docs/spec/plugin-sources.md), [`docs/spec/interfaces.md`](../../../docs/spec/interfaces.md).

## Co pokazuje aplikacja

Jeden przewijany ekran Compose (Material 3), API Kotlin. Cała logika (bez UI) jest w `DemoController`.

| Funkcja (plan §17) | Gdzie |
|---|---|
| Tryby Remote / Standalone / Hybrid | Karta „Tryb”; każdy tryb to osobny `HalClient` (`REMOTE_ONLY`, `LOCAL_ONLY`, `AUTO`), przełączenie zamyka poprzedniego. Standalone jest nieaktywny w roli `client` (brak pluginów) |
| Stan połączenia i autoryzacji | Karta „Połączenie i autoryzacja” (`connectionState`, `authState`) |
| Uzyskanie tokenu | Przycisk „Poproś o token (demo)” (`requestedPermissions = demo`); Standalone tokenu nie potrzebuje |
| Lista pluginów i providerów, aktywna implementacja | Karta „Pluginy i providery” z `getDescribe()` (katalog scalony): `implementation` (`source`, `sourceId`, build) każdego pluginu, flaga „ma kopię w tej aplikacji”, providery interfejsów z `default`/`disabled`, konflikty kontraktów |
| Dowolna komenda JSON | Karta „Konsola poleceń”: metoda (także `method@provider`), parametry JSON; wynik z `provider`, `sourceId`, `executedLocally` |
| Monitor zdarzeń | Karta „Monitor zdarzeń”: wzorzec (domyślnie `demo.*`), start/stop, lista zdarzeń z `source`. Zdarzenie wywołuje `demo.emit` |
| Wybór providera | W karcie providerów przycisk „Wykonaj demo.echo@<provider>” przy każdym providerze interfejsu `demo` |
| Zmiany po instalacji/odinstalowaniu providera | Karta „Dziennik zmian”: `providerChanges`, `subscriptionStates`, przejścia połączenia/autoryzacji i **różnice katalogu** (zmiana aktywnej implementacji, domyślnego providera, pojawienie się/zniknięcie pluginu) |
| Java | Przycisk „Otwórz przykład w Javie” → `JavaDemoActivity` (czysta Java, bez Compose): `requestTokenAsync`, `executeAsync`, `on(...)` → `Subscription`, listenery stanu, `close()` |

## Role (warianty `role`)

| Wariant | applicationId | Zawartość | Domyślny tryb |
|---|---|---|---|
| `pos` | `dev.duma.android.hal.client.example` | `DemoAlphaPlugin` SHARED (slot `HalPluginSlot0`, `demo.alpha`) oraz definer interfejsu `DemoInterface` SHARED (slot `HalPluginSlot1`, `interface.demo`) | Hybrid |
| `posNext` | `….example.next`, „HAL Example (newer Alpha)” | to samo (dwa sloty), ale Alpha z **wyższym** numerem wydania (domyślnie `projectVersionCode + 1000`) | Hybrid |
| `client` | `….example.client`, „HAL Example (client only)” | nic nie wbudowuje, brak slotu | Remote |

`DemoAlphaPlugin` jest klasą finalną, więc numer wydania podmienia cienka nakładka (`VersionedPlugin`, delegacja
`HalPlugin by …`) nadpisująca `HalPlugin.buildInfo`. Te same liczby trafiają do meta-data slotu w manifeście
(`plugin.build.versionCode/versionName`, z `manifestPlaceholders`), więc HAL widzi ten sam numer przed i po
połączeniu z providerem. W debugu `HalProviderDiagnostics.checkAndLog` sprawdza zgodność slotu z rejestracją.

Definer `interface.demo` jest współdzielony, bo HAL bez wbudowanego modułu demo (build *stable*) nie ma kontraktu `demo`,
dopóki jakaś aplikacja go nie dostarczy. Jego numer wydania to numer biblioteki demo (`projectVersionCode`); manifest powtarza
tę samą liczbę (test `EmbeddedAlphaTest` porównuje meta-data obu slotów z rejestracją w hoście).

Obie role z pluginami mogą stać na urządzeniu jednocześnie (różne `applicationId`), co daje „dwie kopie Alpha”.

### Właściwości Gradle (opcjonalne)

| Właściwość | Znaczenie | Domyślnie |
|---|---|---|
| `hal.example.alphaVersionCode` | numer wydania Alpha w roli `pos` | `projectVersionCode` (20) |
| `hal.example.alphaNextVersionCode` | numer wydania Alpha w roli `posNext` | `projectVersionCode + 1000` |
| `hal.demoBeta.versionCode` | numer wydania Beta w bundle | `projectVersionCode` |

Nazwa wersji przy zmienionym numerze to `<projectVersion>-build<numer>`. Przy HAL *stable* (scenariusz poniżej) domyślne
numery wystarczają: `pos` = 20, `posNext` = 1020, a HAL nie ma wbudowanej Alphy. Właściwości służą do własnych układów
(np. `pos` starszy od bundle’a). Ranking implementacji jednego `pluginId`: `plugin-sources.md`.

## Budowanie i instalacja

```bash
.context/gw :clients:android:example:assemblePosDebug :clients:android:example:assemblePosNextDebug \
            :clients:android:example:assembleClientDebug \
            :plugins:generic:plugin-generic-demo-beta-bundle:assembleDevelopmentDebug
adb install -r clients/android/example/build/outputs/apk/pos/debug/example-pos-debug.apk
adb install -r clients/android/example/build/outputs/apk/posNext/debug/example-posNext-debug.apk
adb install -r clients/android/example/build/outputs/apk/client/debug/example-client-debug.apk
adb install -r plugins/generic/plugin-generic-demo-beta-bundle/build/outputs/apk/development/debug/plugin-generic-demo-beta-bundle-development-debug.apk
```

Bundle Beta (`…demo.beta.bundle`) zawiera **dwie** usługi `HARDWARE_PLUGIN`: `demo.beta` oraz definer `interface.demo`
(`DemoInterfaceService`), żeby HAL *stable* znał kontrakt `demo` także bez aplikacji POS. Odkrywanie bundli w HAL
(`PluginRegistry.discoverExternal`) jest kluczowane komponentem usługi, więc wiele usług w jednym pakiecie jest obsługiwane.

HAL do tego scenariusza: wariant **stable** (np. `genericStable`), czyli bez wbudowanych kopii demo. Różnice względem
HAL *development* opisuje sekcja na końcu.

## Scenariusz §18.4 krok po kroku (HAL *stable*)

Założenie: HAL bez wbudowanych `DemoInterface`/`DemoAlpha`/`DemoBeta`. Alpha pochodzi wyłącznie z aplikacji (`APP_EMBEDDED`, grupa
„nie-standardowa”), Beta z bundle’a (`EXTERNAL`, grupa „standardowa”). Kolejność providerów interfejsu to (`ProviderResolver.comparator`):
kolejność użytkownika, grupa standardowa przed nie-standardową, wyższy `priority`, wersja, `pluginId`. Aktywną implementację jednego
pluginu wybiera `ImplementationSelector`: preferencja użytkownika, potem wyższy numer wydania, potem źródło, potem `sourceId`.

W krokach, w których `pos` ma korzystać z HAL, najpierw w trybie **Hybrid** zrób „Poproś o token (demo)”. `HybridRouter` kieruje
polecenie lokalnie, dopóki klient nie jest jednocześnie `CONNECTED` i `AUTHENTICATED` (wiersz 2 tabeli decyzyjnej), więc bez tokenu
zawsze zobaczysz `executedLocally=true`, niezależnie od wyboru HAL.

| Krok planu | Co zrobić i co powinno być widać |
|---|---|
| 1. POS z wbudowanym Alpha | Zainstaluj `pos`. |
| 2. Bez HAL: `demo.echo` i `demo.notice` | W `pos` wybierz **Standalone**. Konsola `demo.echo` z `{"text":"Hello"}` → `HELLO`, `executedLocally=true`. Monitor: `demo.*`, Start, potem `demo.emit` → `demo.notice` ze `source=demo.alpha`. |
| 3. Instalacja HAL | Zainstaluj HAL *stable* i uruchom go. |
| 4. HAL wykrywa plugin z POS | W HAL `demo.alpha` ma jednego kandydata `APP_EMBEDDED` (komponent `HalPluginSlot0` z `pos`), a kontrakt `demo` pochodzi z `interface.demo` (`HalPluginSlot1`). |
| 5. Druga aplikacja | Zainstaluj `client` (Remote), „Poproś o token” (zgoda w HAL). Karta pluginów: `demo.alpha`, `implementation.source=app_embedded`, `sourceId` = slot z `pos`. `demo.echo` → `HELLO`, `provider=demo.alpha`, `executedLocally=false`. (Web: przykłady w `clients/ts`.) |
| 6. Nowsza kopia Alpha | Zainstaluj `posNext` (Alpha 1020 wobec 20). |
| 7. HAL przełącza implementację, `pluginId` bez zmian | W `client` (samo przez `providerChanges` albo „Odśwież”) `demo.alpha` ma `sourceId` ze slotu `posNext` i build 1020; dziennik: „Active implementation of demo.alpha: …”. `pluginId` nadal `demo.alpha`. |
| 8. POS respektuje wybór | W `pos` (Hybrid) po tokenie: `demo.echo` → `executedLocally=false`, `sourceId` ze slotu `posNext` (HAL wybrał inny komponent niż własny, wiersz 6 tabeli routera; lokalna instancja `pos` jest zwolniona). |
| 9. Bundle Beta | Zainstaluj bundle (`…demo.beta.bundle`). Dziennik: pojawia się provider `demo.beta`. |
| 10. Beta domyślnym providerem | Karta providerów `demo`: `demo.beta` jest `default` (grupa standardowa, bo ma kandydata `EXTERNAL`, wyprzedza app-only Alphę mimo niższego `priority`). `demo.echo` bez wskazania → tekst odwrócony, `provider=demo.beta`, `executedLocally=false` także w `pos`. |
| 11. Preferencja urządzenia na Alpha | W Dashboardzie HAL w interfejsie `demo` ustaw „Preferred order” z `demo.alpha` na pierwszym miejscu (to samo robi `system.interface.setOrder`). Dziennik: „Default provider of demo: demo.beta -> demo.alpha”; `demo.echo` → `HELLO`. |
| 12. Ręcznie starsza Alpha z POS | W Dashboardzie na ekranie pluginu `demo.alpha` → „Implementation source” wskaż komponent `pos` (starszy, build 20; `posNext` ma 1020). Aktywna implementacja zmienia się na `pos` mimo niższego numeru (preferencja ma pierwszeństwo). |
| 13. POS lokalnie, druga aplikacja przez HAL | `pos` (Hybrid, po tokenie): `demo.echo` → `executedLocally=true` (HAL wybrał własny komponent `pos`, wiersz 6). `client` (Remote): to samo polecenie → `executedLocally=false`, `sourceId` = slot `pos`. Wskazanie wprost: „Wykonaj demo.echo@demo.beta” działa w obu przez HAL. |
| 14. Odinstalowanie preferowanej implementacji | Odinstaluj `pos` (to ją przypięto w kroku 12). Preferowane źródło znika, więc HAL wybiera najlepszą z pozostałych, czyli `posNext`. W `client`: nowe `sourceId` ze slotu `posNext`, dziennik pokazuje zmianę. Kontrakt `demo` zostaje (definer z bundle’a i z `posNext`). |
| 15. Odinstalowanie HAL | Odinstaluj HAL i sprawdź **`posNext`**: połączenie `UNAVAILABLE`, katalog „HAL offline”, `demo.echo` działa lokalnie (`executedLocally=true`, także w Standalone). `client` nie ma już czego użyć. |

### HAL *development* — czym się różni

HAL w wariancie development rejestruje `DemoInterface`, `DemoAlpha` i `DemoBeta` jako `BUILT_IN` (`HalService`). Skutki:

- Bundle Beta dodaje tylko kandydata `EXTERNAL` do istniejącego `pluginId`; przy równych numerach wydania (20) wygrywa `BUILT_IN`
  (kolejność źródeł `BUILT_IN` < `EXTERNAL` < `APP_EMBEDDED`), więc aktywną implementacją jest kopia wbudowana, a nie `pos`.
- Wszystkie providery `demo` są wtedy „standardowe”, więc o domyślnym decyduje `priority`: Alpha (100) przed Beta (50). Beta
  nie zostaje domyślna, dopóki użytkownik nie zmieni kolejności; kroki 9-11 nie zachodzą.
- Definer z aplikacji/bundle’a jest ignorowany z ostrzeżeniem w logu (`mayDefineContract`: kontrakt zdefiniowany przez built-in nie jest
  redefiniowany z zewnątrz). To jest nieszkodliwe.
- Aby `pos` było tam aktywne, trzeba je zbudować z numerem wyższym niż kopia HAL (`-Phal.example.alphaVersionCode=…`) albo wskazać je ręcznie
  w „Implementation source”.

## Testy

`.context/gw :clients:android:example:testPosDebugUnitTest` — Robolectric. `HalClient` jest budowany prawdziwie, z fałszywym
połączeniem przez `HalClientBuilder.remoteConnectionFactory` (`@InternalHalApi`, wyłącznie testowy punkt zaczepienia SDK).
Pokryte: zamykanie klienta przy zmianie trybu, parsowanie `method@provider`, odrzucanie błędnych parametrów, start/stop monitora,
token, różnice katalogu, a w roli `pos` — Alpha i definer SHARED z numerami wydania, dwa sloty w manifeście zgodne z hostem oraz `HalProviderDiagnostics`.
