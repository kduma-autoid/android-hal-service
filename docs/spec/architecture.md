# Architektura HAL Service

## Przegląd

Hardware Abstraction Layer (HAL) Service — Foreground Service na Androidzie
udostępniający sprzęt (Sunmi, Zebra, Chainway itp.) innym aplikacjom.
Architektura pluginowa z modularnymi kanałami komunikacji.

## Moduły Gradle

### service/ — kontrakt + główna usługa
- `service/hal-contract` — AAR, interfejsy pluginów + PluginContext + PluginDescriptor
- `service/hal-service` — APK, Foreground Service z build flavors per urządzenie

### service/transport/ — kanały komunikacji (osobne AAR)
- `service/transport/transport-core` — interfejsy TransportChannel, CommandHandler, CallerContext
- `service/transport/transport-ktor-core` — zarządzanie lifecycle jednego shared Ktor serwera
- `service/transport/transport-aidl` — kanał AIDL (Binder IPC, komendy + eventy)
- `service/transport/transport-ws` — kanał WebSocket (komendy + eventy, via Ktor)
- `service/transport/transport-http` — kanał HTTP REST (komendy, via Ktor)
- `service/transport/transport-intent` — kanał Android Intent (komendy, Activity gateway)
- `service/transport/transport-broadcast` — kanał Android Broadcast (eventy push, publiczny)

### shared/ — logika współdzielona przez usługę i SDK
- `shared/hal-routing-core` — biblioteka JVM: ranking kandydatów (`ImplementationSelector`), `ProviderResolver`,
  selektory metod i wzorców zdarzeń, `PluginSource`. Używana przez `hal-service` i klienta (zob. [`plugin-sources.md`](plugin-sources.md))

### clients/android/ — SDK klienta Android ([`android-client-sdk.md`](android-client-sdk.md))
- `clients/android/hal-client` — AAR, publiczna fasada `HalClient`
- `clients/android/hal-client-core` — JVM, silnik, modele, błędy, SPI
- `clients/android/hal-client-aidl` — AAR, połączenie z HAL Service przez AIDL v2
- `clients/android/hal-client-contract` — AAR, kontrakt AIDL v2 + `HalPayload` (współdzielony z `transport-aidl` i `hal-contract`)
- `clients/android/hal-client-routing` — JVM, routing hybrydowy, scalanie katalogów
- `clients/android/hal-client-embedded` — AAR, host pluginów osadzonych ([`embedded-plugins.md`](embedded-plugins.md))
- `clients/android/hal-client-provider` — AAR, usługi providera dla pluginów `SHARED`
- `clients/android/hal-client-bridge` — AAR, most dla Expo i Capacitora
- `clients/android/example` — APK, aplikacja przykładowa (role `pos`, `posNext`, `client`)

### clients/ts/ — klienty TypeScript (pakiety npm `@kduma-autoid/*`)
- `clients/ts/packages/transport-native` — transport natywny (`NativeHalBridge`, `createNativeHalClient`) + fixture `bridge-contract.json`
- `clients/ts/packages/native-config` — narzędzia build-time (Node) wspólne dla Expo i Capacitora: konfiguracja pluginów osadzonych, Gradle, manifest, `HalGeneratedPlugins.kt`
- `clients/ts/packages/expo` — moduł Expo (Android) + config plugin + fallback web
- `clients/ts/packages/capacitor` — plugin Capacitora (Android) + hook `hal-capacitor-sync` + fallback web

Integracje: [`mobile-integrations.md`](mobile-integrations.md).

### plugins/generic/ — pluginy abstrakcji
- `plugins/generic/plugin-generic-lib` — AAR, pluginy abstrakcji (printer, scanner)

### plugins/sunmi/ — pluginy Sunmi
- `plugins/sunmi/plugin-sunmi-printer-lib` — AAR, plugin drukarki Sunmi (stub)
- `plugins/sunmi/plugin-sunmi-scanner-lib` — AAR, plugin skanera Sunmi (stub)
- `plugins/sunmi/plugin-sunmi-bundle` — APK, standalone wrapper bundlujący sunmi pluginy

## Zależności

```
hal-contract                 ← brak
transport-core               ← hal-contract
transport-ktor-core          ← transport-core + ktor-server-core + ktor-server-netty
transport-aidl               ← transport-core (+ aidl=true)
transport-ws                 ← transport-core + transport-ktor-core + ktor-websockets + serialization
transport-http               ← transport-core + transport-ktor-core + ktor-content-negotiation + serialization
transport-intent             ← transport-core + appcompat
transport-broadcast          ← transport-core
plugin-generic-lib           ← hal-contract
plugin-sunmi-printer-lib     ← hal-contract + core-ktx
plugin-sunmi-scanner-lib     ← hal-contract + core-ktx
plugin-sunmi-bundle          ← hal-contract + plugin-sunmi-printer-lib + plugin-sunmi-scanner-lib
hal-client-contract          ← brak (AIDL v2, HalPayload)
hal-routing-core             ← kotlinx-serialization-json
hal-client-core              ← hal-routing-core + coroutines + serialization
hal-client-aidl              ← hal-client-core + hal-client-contract
hal-client-routing           ← hal-client-core + hal-routing-core
hal-client-embedded          ← hal-client-core + hal-contract + hal-routing-core
hal-client-provider          ← hal-client-embedded + hal-contract
hal-client                   ← hal-client-core + hal-client-aidl + hal-client-routing
                               (embedded/provider opcjonalne, wykrywane w runtime przez HalRuntimeRegistry)
hal-client-bridge            ← hal-client
transport-aidl (dodatkowo)   ← hal-client-contract (api)
hal-contract (dodatkowo)     ← hal-client-contract (api; duże payloady do pluginów)
hal-service                  ← hal-contract + transport-core + transport-ktor-core
                               + hal-routing-core
                               + all transport-* (opcjonalne)
                               + plugin-generic-lib (zawsze)
                               + vendor plugins per flavor
                               + Room + serialization + coroutines + nimbus-jose-jwt

TypeScript (clients/ts/packages):
transport-native             ← hal-client + hal-client-common
native-config                ← brak (Node, bez Expo/Capacitora)
expo                         ← hal-client + transport-{native,http,ws} + native-config (peer: expo)
capacitor                    ← hal-client + transport-{native,http,ws} + native-config (peer: @capacitor/core)
```

## Build flavors hal-service

Dwa niezależne wymiary flavorów:

- **`device`** — które vendor-pluginy trafiają na classpath (`generic` bez vendor-pluginów,
  `sunmi` + sunmi plugins).
- **`stability`** — czy metody experimental są wkompilowane (`stable` = wycięte, `development` =
  obecne, plus opcje developerskie jak konfigurowalny adres/port nasłuchu).

Wymiar `stability` jest **wspólny z modułami pluginów**, więc wybór jednego Build Variantu w
Android Studio przełącza aplikację i wszystkie pluginy naraz (AGP dopasowuje warianty po nazwie
wymiaru — bez `missingDimensionStrategy`). Cztery warianty: `genericStable`, `genericDevelopment`,
`sunmiStable`, `sunmiDevelopment`.

```kotlin
flavorDimensions += listOf("device", "stability")
productFlavors {
    create("generic") { dimension = "device" }   // bez vendor pluginów
    create("sunmi")   { dimension = "device" }    // + sunmi plugins
    create("stable")  { dimension = "stability" } // experimental wycięte
    create("development") {                        // pełny build + opcje dev
        dimension = "stability"
        buildConfigField("boolean", "DEVELOPMENT", "true")
    }
}
dependencies {
    implementation(project(":plugins:generic:plugin-generic-lib"))  // zawsze
    // Podzbiór produkcyjny — w sunmiStable i sunmiDevelopment:
    "sunmiImplementation"(project(":plugins:sunmi:plugin-sunmi-scanner-lib"))
    // Tylko w pełnym buildzie (kombinacja sunmi+development):
    "sunmiDevelopmentImplementation"(project(":plugins:sunmi:tms:plugin-sunmi-system-lib"))
}
```

Metody experimental są wycinane na etapie kompilacji modułu pluginu (wariant `stable` →
`stripExperimental()` w `getDescriptor()` na podstawie `BuildConfig.WITH_EXPERIMENTAL`), a deskryptor
jest jedynym źródłem prawdy o tym, co wywoływalne (guard w `BaseHalPlugin` i `PluginRegistry`).

Jeśli po wycięciu w pluginie nie zostaje nic — tak jest dla pluginu experimental jako całości, gdzie
`stripExperimental()` zwraca pusty deskryptor — `PluginRegistry` go **nie rejestruje**. Klasa jest
wprawdzie dalej na classpath, ale plugin bez metod i bez eventów nie ma czego oferować, więc nie
pojawia się ani na liście w Dashboardzie, ani w `system.describe`. Tak samo traktowany jest plugin
zewnętrzny, który przyszedł pusty ze swojego builda `stable` — bez tego stable hal-service z
zewnętrznym bundlem pokazywał puste wpisy pluginów.

Runtime'owe bramkowanie experimental (uprawnienie `experimental` z tokenu, ręczne włączenie per
plugin w Dashboardzie, filtr w `system.describe`) jest niezależne od tego, jak zbudowano usługę, i
działa tak samo dla pluginów wbudowanych i zewnętrznych.

Transporty NIE są flavorami — są compile-time dependencies.
Wyłączenie kanału = zakomentowanie linii w dependencies.

Kod wykrywa wkompilowane transporty i pluginy przez refleksję:
```kotlin
fun tryRegister(className: String) {
    try { Class.forName(className)... } catch (e: ClassNotFoundException) { /* skip */ }
}
```

## Wzorzec pluginów

Granulacja: jeden moduł AAR per plugin (nie per vendor).

```
plugins/{vendor}/plugin-xxx-yyy-lib/    ← AAR z logiką jednego pluginu (HalPlugin)
plugins/{vendor}/plugin-xxx-bundle/     ← APK wrapper bundlujący wiele plugin-xxx-*-lib
```

Bundle APK ma osobny Service per plugin:
```xml
<service android:name=".SunmiPrinterService" android:exported="true">
    <intent-filter><action android:name="dev.duma.android.hal.HARDWARE_PLUGIN" /></intent-filter>
    <meta-data android:name="plugin.id" android:value="sunmi.printer" />
</service>
<service android:name=".SunmiScannerService" android:exported="true">
    <intent-filter><action android:name="dev.duma.android.hal.HARDWARE_PLUGIN" /></intent-filter>
    <meta-data android:name="plugin.id" android:value="sunmi.scanner" />
</service>
```

## Scenariusze bundlowania

```
A: Wkompiluj wszystko (sunmi flavor)
   hal-service ← plugin-sunmi-printer-lib + plugin-sunmi-scanner-lib

B: Zewnętrzny bundle APK (generic flavor)
   hal-service (bez vendor pluginów)
   plugin-sunmi-bundle.apk ← oba plugin libs

C: Mix — drukarka wkompilowana, skaner jako APK
   hal-service ← plugin-sunmi-printer-lib
   plugin-sunmi-scanner.apk ← plugin-sunmi-scanner-lib
```

## Kanały komunikacji

### 4 kanały komend (request → response)

| Kanał | Transport | Autoryzacja | Wymaga połączenia |
|-------|-----------|-------------|-------------------|
| AIDL  | Binder IPC | authenticate(token) na sesję | Tak (bind) |
| WS    | WebSocket JSON | authenticate(token) po connect | Tak (persistent) |
| HTTP  | REST JSON | Bearer token per request | Nie |
| Intent | Android Intent | token w extra | Nie |

### 3 kanały eventów (push)

| Kanał | Transport | Mechanizm | Wymaga połączenia |
|-------|-----------|-----------|-------------------|
| AIDL callback | Binder IPC | RemoteCallbackList + subskrypcje | Tak |
| WS stream | WebSocket JSON | Server push + subskrypcje | Tak |
| Broadcast | Android Intent | sendBroadcast, bez autoryzacji | Nie |

Plugin nie wie skąd przyszła komenda. Format zawsze: `(method, params) → result`.

## Struktura pakietów hal-service

```
service/hal-service/src/main/java/.../
├── auth/                 — TokenManager, ServiceKeyVerifier, AuthManager, GrantPermissionActivity, GrantOverlayWindow
├── core/                 — ServiceCommandHandler, TransportBootstrap
├── plugin/               — PluginRegistry, PluginContextImpl, EventBus
├── config/               — BroadcastConfig, TransportConfig
├── service/              — HalService, BootReceiver, HalNotifications
├── surface/              — widżet ekranu głównego (Glance), kafel Quick Settings
└── ui/                   — Jetpack Compose + Material 3: shell/MainActivity, overview, hardware, connections, access, settings
```

## Kolejność inicjalizacji w HalService.onCreate

Aktualna kolejność w `service/hal-service/.../service/HalService.kt`:

0. `ServiceStopLog`: rozpoznanie niedokończonego poprzedniego procesu, oznaczenie startu, rejestrator crashy
1. Room (`TokenDatabase`, jedna instancja na proces, współdzielona z UI); przycinanie historii próśb o dostęp w tle
2. Auth (`TokenManager`, `ServiceKeyVerifier`, `DeviceKeyManager`, `AuthManager` z dialogiem zgody)
3. `EventBus`
4. `PluginRegistry` + `ImplementationPreferenceConfig` — **zanim cokolwiek się zarejestruje**, żeby już pierwszy
   wybór implementacji każdego pluginu uwzględnił wskazanie użytkownika ([`plugin-sources.md`](plugin-sources.md))
5. Rejestracja pluginów wbudowanych (refleksja per flavor: Sunmi, USB, skanery kamerowe)
6. Odkrycie pluginów zewnętrznych (`discoverExternal`, w tym kandydaci `APP_EMBEDDED`) i `watchPackages`
   (śledzenie instalacji/usunięć pakietów)
7. Definery interfejsów i pluginy współdzielone (zawsze; demo tylko w buildach development)
8. `initializeAll` (`PluginContext` per plugin)
9. `KtorServerManager`
10. `ExperimentalConfig`, `BroadcastConfig`, `InterfacePreferenceConfig` (podpinane do rejestru; wybór providera
    interfejsu i bramka experimental działają dopiero od tego miejsca), `ServerConfig`, `TransportConfig`
11. `TransportBootstrap` → `TransportRegistry`
12. `ServiceCommandHandler`
13. Start transportów (każdy rejestruje moduły w `KtorServerManager`)
14. Start serwera Ktor (gdy są moduły); błąd startu (np. zajęty port) zapisuje przyczynę, wchodzi w foreground
    i zatrzymuje usługę (`stopSelf`) zamiast wpadać w pętlę restartów
15. Bridge: `EventBus.events` → `TransportRegistry.pushEvent()`
16. Binder transportu AIDL dla `onBind`
17. Czyszczenie wygasłych tokenów
18. Wystawienie stanu dla UI (`Companion`)
19. Foreground notification
20. Kafel Quick Settings i widżety (`HalSurfaces.refresh`, potem okresowo)
