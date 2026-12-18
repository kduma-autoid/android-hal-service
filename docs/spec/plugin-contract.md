# Kontrakt pluginów

## HalPlugin — interfejs in-process

```kotlin
interface HalPlugin {
    val pluginId: String      // "sunmi.printer", "printer", "scanner"
    val version: Int
    fun getCapabilities(): List<String>
    fun getDescriptor(): PluginDescriptor
    fun initialize(pluginContext: PluginContext)
    suspend fun execute(method: String, params: String): CommandResult
    fun setEventCallback(callback: HalPluginEventCallback?)
    fun dispose() {}
    fun getPermissionRequirements(): List<PermissionRequirement> = emptyList()
    fun requestUsbPermission(deviceKey: String, attempt: String): Boolean = false
    fun refreshUsbPermission(deviceKey: String) {}
    fun onUsbPermissionHostChanged(managed: Boolean) {}
    fun getSettings(): List<PluginSetting> = emptyList()          // ustawienia użytkownika
    fun onSettingChanged(key: String, value: Boolean) {}
    fun getKeyboardFilterRules(): List<KeyboardFilterRule> = emptyList()  // patrz keyboard-filter.md
}

data class PluginSetting(val key: String, val title: String, val description: String = "", val default: Boolean)

interface HalPluginEventCallback {
    fun onEvent(eventName: String, jsonData: String)
    fun onError(deviceType: String, code: Int, message: String)
}
```

initialize() wywoływane PO rejestracji WSZYSTKICH pluginów — dopiero wtedy
PluginContext widzi pełne capabilities.

**Ustawienia pluginu:** plugin deklaruje przełączniki (`getSettings()` → `PluginSetting`), hal-service
pokazuje je w sekcji „Settings” ekranu szczegółów pluginu i zapisuje w SharedPreferences
`hal_plugin_settings` (klucz `<pluginId>/<key>`, tylko wartości zmienione przez użytkownika). Plugin
czyta wartość przez `PluginContext.getBooleanSetting(key, default)` (np. w `initialize`), a o zmianie
dowiaduje się z `onSettingChanged`. Na razie tylko wartości boolean. Działa też dla pluginów AIDL
(`getSettingsJson` / `onSettingChanged` / `IPluginContext.getSetting`).

## PluginDescriptor — deklaracja metod i eventów

```kotlin
data class PluginDescriptor(
    val pluginId: String,
    val name: String,                // "Sunmi: Status Light (External)"
    val version: Int,
    val experimental: Boolean = false,
    val capabilities: List<String>,
    val groups: List<DescriptorGroup>,
    val definesInterfaces: List<InterfaceContract> = emptyList(),
    val interfaces: List<InterfaceBinding> = emptyList(),
    val description: String? = null  // krótki opis pokazywany obok nazwy (patrz niżej)
)

data class MethodDescriptor(
    val name: String,                // "sunmi.printer.print"
    val description: String,         // "Print a receipt"
    val requiredPermission: String,  // "sunmi.printer"
    val superRequired: Boolean = false,
    val exampleParameters: String,   // """{"text":"Hello"}"""
    val exampleOutput: String        // """{"status":"ok"}"""
)

data class EventDescriptor(
    val name: String,                // "sunmi.scanner.barcode"
    val description: String,         // "Barcode scanned"
    val requiredPermission: String,  // "sunmi.scanner"
    val exampleEvent: String         // """{"data":"123","format":"EAN13"}"""
)
```

### `description` — krótki opis pluginu

Opcjonalny, 1–2 zdania po angielsku: co plugin robi i na jakim sprzęcie działa (model urządzenia,
akcesorium, wymagany serwis systemowy). Nie powtarza nazwy. Aplikacja pokazuje go pod nazwą na liście
pluginów (ucięty do 2 linii) i w całości na ekranie pluginu; `system.describe` zwraca go jako
`description` przy pluginie, tylko gdy jest ustawiony. Rdzeń nie przycina ani nie odrzuca długich
opisów — limit jest umowny. Przykład:

```kotlin
description = "External status light — a USB accessory sold separately for the Sunmi CPad or Sunmi FLEX 3."
```

Analogiczne pole ma `InterfaceContract.description` — ogólny opis interfejsu, bez modeli urządzeń
(sprzęt opisują providerzy). Dla znanych interfejsów aplikacja pokazuje przetłumaczony opis z zasobów
(`hw_interface_*_description`), dla pozostałych tekst z kontraktu.

Zgodność: pole ma wartość domyślną i nie jest serializowane, gdy jest `null`, więc stare bundle
działają z nowym rdzeniem. Rdzeń dekoduje deskryptory bundli z `ignoreUnknownKeys`, ale rdzeń
sprzed tego pola odrzuci deskryptor z `description` — bundle z opisami wymagają aktualnego rdzenia
(najpierw aktualizuj rdzeń, potem bundle).

Używane przez:
- Dashboard — lista metod/eventów per plugin
- Broadcast config — checkboxy per event
- system.describe — klient odpytuje dostępne API
- Przyszłe: auto-generowanie dokumentacji

## PluginContext — komunikacja między pluginami

```kotlin
interface PluginContext {
    suspend fun execute(method: String, params: String): CommandResult
    fun getAvailableCapabilities(): List<String>
    fun hasCapability(capability: String): Boolean
    fun emitEvent(eventName: String, jsonData: String)
    fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit)
    val applicationContext: android.content.Context
    fun setPluginAvailable(available: Boolean)
    fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String? = null)
    fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String = ""): Boolean
    suspend fun ensureRuntimePermission(permission: String): PermissionState
    fun getBooleanSetting(key: String, default: Boolean): Boolean   // wartość z HalPlugin.getSettings()
}
```

### execute()
Wywołuje komendę na innym pluginie. Bypass auth — wewnętrzne wywołania zaufane.
HAL Service routuje jak zwykle (findForMethod → plugin.execute).

### emitEvent()
Plugin emituje event. Dociera do:
1. Plugin listenerów (onEvent) — z loop protection
2. Klientów WS/AIDL — przez TransportRegistry
3. Broadcast — jeśli event jest włączony w konfiguracji

### onEvent()
Nasłuchuj eventy z INNYCH pluginów. Wspiera wildcardy:
- "sunmi.scanner.*" — prefix match
- "*" — wszystko

**Loop protection:** plugin NIE dostaje eventów które sam wyemitował.
PluginContextImpl ma ownerPluginId — EventBus filtruje.

### Kody błędów zarezerwowane dla HAL
`unauthorized` (kod) i `CommandResult.ErrorType.UNAUTHORIZED` (typ) oznaczają dla klientów „HAL odrzucił token,
zanim przekazał komendę pluginowi" — na ich widok SDK odnawia token i **wykonuje komendę ponownie**. Plugin nie
może więc ich zwracać: komenda już się wykonała, a ponowienie powtórzyłoby jej skutek fizyczny. Jeśli plugin mimo to
zwróci taki wynik, HAL (`PluginRegistry.executeOnPlugin`/`executeInterface`) i host pluginów osadzonych zamieniają go
na `plugin_error` / `INTERNAL` z komunikatem `plugin returned 'unauthorized': <komunikat>` (pomocnik
`CommandResult.asPluginResult()` w `hal-contract`). Do błędów uprawnień wewnątrz pluginu służy `forbidden`.
Host zastrzega też kod `ownership_released` na wypadek utraty własności przed uruchomieniem komendy.
Jeżeli plugin sam zwróci ten kod, również po wywołaniu zagnieżdżonym, HAL i host przekazują klientowi
`plugin_error`. Klient nie ponowi wtedy operacji na innym urządzeniu.

### Ograniczenia
- Out-of-process (AIDL) pluginy dostają `RemotePluginContext`: `execute`, capabilities,
  `setPluginAvailable` i `getBooleanSetting` idą przez `IPluginContext`; `emitEvent` / `onEvent` są no-op
  (eventy pluginu idą przez `IPluginEventCallback`)

## Eventy interfejsu — flow

Interfejs (`barcodeScanner`, `light`, …) nie transformuje eventów przez pośrednika. Provider emituje event
interfejsu **bezpośrednio, obok** swojego natywnego, a rdzeń oznacza go `source` = `pluginId` nadawcy.
Zastępuje to dawną transformację `{vendor}.* → {device}.*` w generyku.

```
1. Sunmi plugin:   emitEvent("sunmi.scanner.inner.barcode", {"data":"590...","rawData":"..."})
                   emitEvent("barcodeScanner.onScan", {"data":"590...","format":"EAN13"})   // event interfejsu
2. EventBus:       → oba do klientów WS/AIDL; source = "sunmi.scanner.inner" (ustawiany automatycznie)
3. Klient:         subscribe("barcodeScanner.onScan")                    → zunifikowany event z każdego skanera
                   subscribe("barcodeScanner.onScan@sunmi.scanner.inner") → tylko z wbudowanego skanera
```

Klient może subskrybować zarówno `barcodeScanner.onScan` (interfejs), jak i `sunmi.scanner.inner.barcode` (natywny).
Szczegóły: [`interfaces.md`](interfaces.md).

## Naming conventions

- Vendor-specific capabilities: prefixowane vendorem — `sunmi.printer`, `sunmi.scanner.inner`
- Interfejs: `interfaceId` bez prefixu — `printer`, `barcodeScanner`, `light`; definer ma `pluginId` `interface.{id}`
- Metody: `{capability}.{operation}` — `sunmi.printer.print`; metody interfejsu `{interfaceId}.{operation}` — `printer.printEscPos`
- Eventy: `{capability}.{event}` — `sunmi.scanner.inner.barcode`; event interfejsu `barcodeScanner.onScan` (z `source`)

## AIDL pluginów (out-of-process)

IHardwarePlugin.aidl:
```
interface IHardwarePlugin {
    String getPluginId();
    int getVersion();
    boolean isSupported();
    List<String> getCapabilities();
    CommandResult execute(String method, String jsonParams);
    String getDescriptorJson();     // JSON serialized PluginDescriptor
    void registerEventCallback(IPluginEventCallback callback);
    void unregisterEventCallback(IPluginEventCallback callback);
    void initialize(IPluginContext context);
    // dopisane później (na końcu — zgodność ze starszymi bundle'ami / hal-service):
    String getSettingsJson();       // JSON List<PluginSetting>; starszy bundle → null = brak ustawień
    void onSettingChanged(String key, boolean value);
    String getKeyboardFilterRulesJson();  // dopisane na końcu; JSON List<KeyboardFilterRule>
    String getMetadataJson();       // dopisane (kontrakt v2); JSON PluginMetadata
    int getContractVersion();       // dopisane (kontrakt v2); PluginContract.CONTRACT_VERSION = 4
    HalResponse executePayload(String method, in HalPayload params);  // dopisane (kontrakt v3)
    int releaseForHandover(long timeoutMs);  // dopisane (kontrakt v3): 1 = zwolnione, 2 = timeout, 3 = błąd, 4 = odzyskanie, 0 = nieznane
    IPermissionController getPermissionController();  // v4
}
```

IPluginContext.aidl (hal-service → plugin):
```
interface IPluginContext {
    CommandResult execute(String method, String jsonParams);
    List<String> getAvailableCapabilities();
    boolean hasCapability(String capability);
    // dopisane później; na starszym hal-service: no-op / null
    void setPluginAvailable(boolean available);
    String getSetting(String key);  // "true"/"false" albo null, gdy użytkownik nie zmieniał → default
    // dopisane (kontrakt v3); starszy hal-service ignoruje nieznaną transakcję
    void onInitialized(boolean success, String error);  // wynik jednego initialize, wiązany z jego generacją
    IPermissionHost getPermissionHost();  // v4
}
```

IPluginEventCallback.aidl:
```
interface IPluginEventCallback {
    void onEvent(String eventName, String jsonData);
    void onError(String deviceType, int code, String message);
}
```

## Android permissions (contract v4)

A plugin declares Android permissions separately from the permissions protecting HAL methods and events.
For example, a camera plugin can contribute two rows to the owning APK's settings.

```kotlin
override fun getPermissionRequirements() = listOf(
    PermissionRequirement(Manifest.permission.CAMERA, purpose = "camera_scan"),
    PermissionRequirement(Manifest.permission.SYSTEM_ALERT_WINDOW, purpose = "camera_preview"),
)
```

Declare each permission in the merged manifest as well. Set `required = true` when a missing grant
prevents the plugin from operating. Metadata must be safe to read before initialization. Every standalone
bundle passes its application context to `PluginServiceWrapper`.

- `IPermissionController` belongs to the APK. It reports requirements and special access. Before
  initialization it rejects permission requests. A new initialization invalidates the old controller.
  The wrapper checks the caller on each transaction, including in standalone APKs.
- `IPermissionHost` belongs to one HAL initialization. Use `setPluginAvailability` for the status of
  the driver. The reason travels as a stable enum name, with unknown reasons mapped to `DriverError`.
  Report grants independently of availability so optional features can share permissions.
- For USB use `UsbPermissionGate`. Report `Missing` with the current device name. HAL schedules
  requests during first-run setup or when the operator selects a device. Return the supplied
  attempt ID with the result. Refresh must only
  recheck the grant. Detach reports `NotApplicable`. A false result from `reportUsbPermission`
  enables legacy local handling. A shared embedded driver forwards `onUsbPermissionHostChanged`
  to its gate's `hostChanged` method so the queue follows the current HAL connection.
- For first use, await `ensureRuntimePermission` with the operation's timeout. The callback binder
  identifies the waiter so cancellation cannot cancel a different scan. Only an absent permission
  host returns `Unknown` to authorize a local prompt. The remote context maps unrecognized replies
  (including a literal `Unknown`) to `Restricted`. HAL process death ends the wait with `Restricted` too.
  When the UI asks for a grant, the owning APK prepares a single-use immutable activity token. HAL
  launches it for result and verifies the grant in the owning package. The private activity only asks
  for the declared permission. Granting access in setup does not start hardware.
- A pre-v4 host has no permission endpoint, so updated bundles keep their local permission flows.
  HAL cannot coordinate dialogs from a pre-v4 bundle. Android application settings remain available
  for its runtime permissions. See the [device tests](e2e-device-checklist.md#permissions-across-apks).

## AidlPluginAdapter

Opakowuje IHardwarePlugin (Binder) → HalPlugin:
- execute() przenosi na Dispatchers.IO
- getDescriptor() parsuje JSON z getDescriptorJson()
- initialize() — przekazuje `IPluginContext` (execute, capabilities, dostępność, ustawienia)
- getSettings() / onSettingChanged() — przez `getSettingsJson` / `onSettingChanged` (starszy bundle → brak ustawień)
- getKeyboardFilterRules() parsuje getKeyboardFilterRulesJson(); stary bundle bez tej
  transakcji, `null` lub błędny JSON → pusta lista (rejestracja nie jest przerywana)
- `buildInfo` czyta `getMetadataJson()` (`PluginMetadata.build`); stary bundle (wynik `null`, wyjątek
  lub błędny JSON) → `null`. Odpowiedź jest cache'owana.
- `contractVersion` czyta `getContractVersion()`; stary bundle → `0`, nigdy nie rzuca.
- `releaseForHandover(timeoutMs)` implementuje `ConfirmedRelease`. Adapter rozpoznaje odpowiedzi
  `RELEASED`, `TIMED_OUT`, `FAILED`, `RECLAIMED` oraz `UNSUPPORTED`. `DeadObjectException` oznacza
  `GONE`. Pozostałe wyjątki wskazują na niepotwierdzone zwolnienie. `dispose()` adaptera odłącza callback i anuluje
  oczekujące wywołania uprawnień. [Zasady wyboru następcy](plugin-sources.md) opisują zachowanie po błędzie.
- `initialize()` podaje bundle'owi `IPluginContext`, którego `onInitialized` adapter przekazuje do
  `PluginContext` hosta, jeśli ten implementuje `InitializationObserver` (kontekst HAL tak robi; wyjątek
  obserwatora jest połykany).
- `execute()` dla bundle z `contractVersion >= 3` zawsze idzie przez `executePayload` (nie tylko dla dużych
  parametrów: rozmiaru *wyniku* nie znamy z góry, a wynik > ~1 MiB przekroczyłby bufor transakcji). Bundle
  z kontraktem 0/2 dostaje dotychczasowe `execute(String, String)`.

## PluginServiceWrapper

Opakowuje HalPlugin → IHardwarePlugin.Stub:
Używany przez bundle APK (plugin-sunmi-*-bundle, plugin-msr605x-bundle, plugin-dymo-bundle). Żyje w hal-contract.

Zarządzanie instancją pluginu jest delegowane do `PluginInstanceProvider` (hal-contract):

| Tryb | Konstruktor | Kto zarządza pluginem |
|---|---|---|
| własny (standalone) | `PluginServiceWrapper(plugin, appContext)` | wrapper: `initialize` na żądanie HAL (wątek główny), `dispose()` przy zniszczeniu Service |
| hostowany (provider SDK) | `PluginServiceWrapper(HostedPluginInstance(access, pluginId), appContext)` | `EmbeddedPluginHost` aplikacji; HAL jest dzierżawcą `REMOTE` |

`PluginInstanceProvider`: `plugin` (tylko metadane), `open(events)` (przy tworzeniu wrappera),
`initialize(remoteContext)` (hak wołany po `initialize(IPluginContext)` od HAL), `execute`,
`onSettingChanged`, `release()` (HAL odpiął się, wrapper może zostać zbindowany ponownie),
`handOver(timeoutMs): Boolean` (kontrakt v3; domyślnie `true` = nie ma czego zwalniać) i `close()`
(koniec wrappera).

### Potwierdzone zwolnienie przy zmianie kopii (kontrakt v3)

Zmiana implementacji nie może zainicjalizować następcy, dopóki poprzednia kopia nie oddała urządzenia
(plan §5.4, §8). `dispose()` adaptera nie zwalnia sprzętu, więc HAL woła na poprzedniej kopii
`IHardwarePlugin.releaseForHandover(timeoutMs)` (poza wątkiem głównym i poza monitorem rejestru) i czeka na
wynik. `PluginServiceWrapper.releaseForHandover` sprawdza UID wołającego,
po czym woła `instance.handOver(timeoutMs)`. Zwraca `1` po zwolnieniu, `2` po przekroczeniu limitu,
`3` przy błędzie i `4`, gdy host odzyskał instancję w trakcie zwalniania. HAL przeznacza domyślnie
7 s na próbę, z czego 6,5 s dostaje provider.

- **Standalone** blokuje nowe komendy, czeka na zakończenie rozpoczętych, a potem odłącza callback
  i wywołuje `dispose()` na głównym wątku. Plugin powinien obsłużyć ponowienie po błędzie zwolnienia
  oraz późniejszą inicjalizację po udanym zwolnieniu.
- **Hostowany** zwalnia również lokalne dzierżawy. `releaseOwnershipAndAwait` kończy się sukcesem
  dopiero po zakończeniu operacji i udanym `dispose()`. Przerwanie oczekiwania nie potwierdza zwolnienia.
- Kontrakt < 3 (opublikowane 0.0.17) nie ma tej transakcji (odpowiada `0` = nieznane): HAL wtedy odpina taką
  kopię (`unbindService`) **przed** inicjalizacją następcy. To tylko inicjuje zwolnienie, bez potwierdzenia.

Tryb hostowany — cykl życia:
1. `onBind` i **wszystkie** gettery metadanych (`getPluginId`, `getVersion`, `isSupported`,
   `getDescriptorJson`, `getMetadataJson`, `getContractVersion`, …) nie biorą dzierżawy i nie
   inicjalizują pluginu — rejestr kandydatów HAL tak właśnie inspekcjonuje kandydata i odpina przegranego.
2. `initialize(IPluginContext)` (HAL wybrał tę implementację) od razu, na wątku Binder, tworzy dołączenie
   (dzięki temu następne `execute` czeka na dzierżawę do 10 s zamiast dostać `unavailable`), a na wątku
   głównym bierze dzierżawę `REMOTE`.
   Jeśli plugin już działa (np. używa go UI aplikacji), nie jest inicjalizowany ponownie. Zdarzenia pluginu
   trafiają do callbacków HAL, a zmiany dostępności (`setPluginAvailable`) do `IPluginContext` HAL.
   Po tym, jak dzierżawa i obserwator są na miejscu, provider raportuje **raz na dołączenie**
   `onInitialized(true, null)`; dołączenie zastąpione nowszym `initialize` milczy. Gdy dzierżawa się nie
   udaje (`initialize()` pluginu rzuca → host zgłasza `init_failed`), provider wysyła
   `onInitialized(false, powód)` **i dopiero potem** `setPluginAvailable(false)` (w tej kolejności, na jednym
   wątku): HAL znający raport przechodzi na następną kopię i ignoruje drugie wywołanie, starszy HAL
   ignoruje nieznaną transakcję i dostaje dotychczasowy sygnał dostępności. Wyjątek: kod `unavailable`
   (plugin nieobsługiwany na urządzeniu) to „brak sprzętu” — tylko `setPluginAvailable(false)`, bez raportu
   błędu.
3. `onUnbind` (także gdy HAL umrze) → `release()`: zwalnia **tylko** dzierżawę `REMOTE` i obserwatora.
   Dzierżawa `LOCAL` aplikacji utrzymuje instancję przy życiu; ostatnia zwolniona dzierżawa wywołuje `dispose`.
4. Kolejny `initialize` po `release()` bierze świeżą dzierżawę. Dzierżawy są związane z generacją instancji:
   po `releaseOwnership` stara dzierżawa `REMOTE` jest martwa; jeśli HAL mimo to woła `execute`, provider
   bierze nową dzierżawę `REMOTE` (HAL wybrał tę kopię) zamiast zwracać `unavailable`.
5. `onSettingChanged` od HAL trafia do `HostedPluginAccess.setBooleanSetting`: wartość jest zapisywana w
   magazynie hosta (nie cofa się), a działający plugin jest powiadamiany na wątku głównym.
6. Plugin SHARED nieobsługiwany na urządzeniu też się binduje (HAL czyta `isSupported() == false` i
   listuje go jako nieobsługiwany); `initialize` kończy się wtedy `setPluginAvailable(false)` (bez raportu
   błędu inicjalizacji).

### Błąd inicjalizacji a brak sprzętu (kontrakt v3)

`initialize(IPluginContext)` jest asynchroniczne (hostowany SHARED i bundle inicjalizują się na własnym
wątku głównym), więc HAL nie widzi wyjątku pluginu. Dlatego wynik niesie osobna transakcja
`IPluginContext.onInitialized(success, error)`. Zasada dla autora pluginu:

- `initialize()` **rzuca** wyjątek → *błąd startu*. HAL oznacza kandydata `FAILED`
  (`lastError = "initialization failed: <powód>"`, `bundleStates`: `Failed(StartFailed)`) i wybiera
  następną kopię (plan §5.5), dokładnie jak przy wyjątku synchronicznym. Standalone `PluginServiceWrapper`
  łapie `Throwable` z `initialize()` pluginu, raportuje błąd i nie wywraca wątku głównego bundla.
- Brak sprzętu → plugin wywołuje `setPluginAvailable(false)` i **wraca normalnie**. To ukrywa logiczny
  plugin i nie przełącza kopii (starsza wersja nie aktywuje się z powodu braku urządzenia).

Po stronie HAL (`PluginContextImpl` → `PluginRegistry.onInitializationResult`) raport jest związany z
instancją i generacją `initialize`: przy porażce HAL najpierw, synchronicznie, unieważnia token
inicjalizacji (spóźnione `setPluginAvailable(false)` od tego kontekstu jest odrzucane, więc nie ma migotania
`availability`), a potem na wątku głównym woła istniejące `onInitializationFailed`. Raport z wypartej
generacji, spóźniony albo zdublowany jest ignorowany; sukces jest tylko logowany. Kandydat z kontraktem < 3
nie raportuje i liczy się jako zainicjalizowany, gdy `IHardwarePlugin.initialize` wróci. **Brak raportu nie
jest błędem** (nie ma timeoutu przełączającego kopię): wolny `initialize` nie może wprowadzić drugiej kopii
na sprzęt. Spóźniony raport porażki jest honorowany, dopóki generacja jest bieżąca.

Konsekwencje: `FAILED` jest *lepki* — trwa do zmiany pakietu (instalacja, aktualizacja, włączenie) albo
ponowienia przez wybór kandydata w preferencjach, więc przejściowy błąd startu (np. brak uprawnienia)
nie goi się sam. Klienci mogą na chwilę zobaczyć `implementation(nowa kopia)`, a po przełączeniu
`implementation(starsza kopia)` — to oczekiwane, opisane w [`plugin-sources.md`](plugin-sources.md).

### Kontrola wołającego (`callerPolicy`)

`PluginServiceWrapper.callerPolicy: CallerPolicy?` domyślnie ma wartość `null`. W kontrakcie v4
samodzielny bundle przekazuje `applicationContext` do konstruktora. Wrapper stosuje wtedy
`PackageCallerPolicy` (własny UID i HAL) przy pobraniu i używaniu kontrolera uprawnień, `initialize`,
`execute`, `executePayload`, `onSettingChanged`, `releaseForHandover`, `registerEventCallback` oraz
`unregisterEventCallback`. Bez kontekstu wrapper dopuszcza do operacji tylko własny UID i nie udostępnia
kontrolera uprawnień. Domyślnie odczyt metadanych pozostaje publiczny.

Jawne ustawienie `callerPolicy` obejmuje **każdą** transakcję, w tym odczyt metadanych. Odmowa
`CallerPolicy.isAllowed(Binder.getCallingUid())` kończy się `SecurityException` przed wywołaniem pluginu.
Provider SDK zawsze ustawia tę politykę (zob. [`embedded-plugins.md`](embedded-plugins.md)).
Autor bundla może ustawić ją przed zwróceniem bindera.

```kotlin
val wrapper = PluginServiceWrapper(plugin, applicationContext)
wrapper.callerPolicy = PackageCallerPolicy(this, listOf(PackageCallerPolicy.HAL_SERVICE_PACKAGE))
```
Manifest `hal-contract` deklaruje widoczność pakietu HAL na API 30+.

`PackageCallerPolicy` akceptuje własny uid i uid podanych pakietów; uid rozwiązuje leniwie i odświeża
przy nieznanym wołającym (maks. co 2 s).

### Duże dane (kontrakt v3, `executePayload`)

`HalResponse executePayload(String method, in HalPayload params)` — `HalPayload`/`HalResponse` z
`:clients:android:hal-client-contract` (inline do 64 KiB, powyżej strumień przez pipe; zasady FD jak w
[`protocol-aidl.md`](protocol-aidl.md)). Wrapper czyta parametry z limitem `DEFAULT_MAX_PAYLOAD_BYTES`
(32 MiB) i zawsze zamyka przychodzący `HalPayload`; błąd odczytu → `protocol_error`, za duży →
`payload_too_large` (odpowiedź, nie wyjątek). Wynik > 64 KiB wraca jako strumień. `null` w `params` = `{}`.
Wynik `CommandResult.Failure` mapuje się na `HalResponse.failure(code, message, type.name)`.

## Metadane wydania (build info)

Każda biblioteka Android w `:plugins:` i `:clients:android:` dostaje przy budowaniu AAR wygenerowaną
klasę Java `<namespace>.HalBuildInfo` (generuje ją skrypt główny `build.gradle.kts`):

```java
public final class HalBuildInfo {
    public static final long VERSION_CODE;     // projectVersionCode
    public static final String VERSION_NAME;   // projectVersion
    public static final String ARTIFACT;       // nazwa projektu Gradle
}
```

Wersja jest „wpieczona" w bibliotekę — aplikacja, która ją osadza, zachowuje oryginalną wersję AAR;
wersja aplikacji nie wpływa na ranking implementacji.

- `PluginBuildInfo(versionCode, versionName?, artifact?)` (hal-contract). `PluginBuildInfo.lookup(klasa)`
  szuka `HalBuildInfo` w pakiecie klasy, potem w pakietach nadrzędnych (od najbardziej szczegółowego,
  do minimum 2 segmentów), czyta pola refleksją, cache'uje wynik (także brak) i nigdy nie rzuca.
  Dlatego klasy pluginu muszą leżeć w pakiecie (lub podpakiecie) `namespace` swojej biblioteki.
- `HalPlugin.buildInfo` — domyślnie `PluginBuildInfo.lookup(javaClass)`; `null` dla pluginów bez metadanych.
- `PluginMetadata(pluginId, version, build?)` z `toJson()` / `fromJson()` (tolerancyjny: nieznane klucze
  ignorowane, błędny JSON → `null`):
  `{"pluginId":"…","version":1,"build":{"versionCode":20,"versionName":"0.0.17"}}` (`artifact` opcjonalny).
- Reguła `-keep class **.HalBuildInfo { *; }` jest w `consumer-rules.pro` hal-contract.
- Starsze pluginy bez metadanych porównujemy według `HalPlugin.version`; implementacje z metadanymi mają
  pierwszeństwo przed starszym formatem (zob. [`plugin-sources.md`](plugin-sources.md)).

### Nowe transakcje AIDL (kontrakt v2)

Dopisane na końcu `IHardwarePlugin` (kolejność = kody transakcji, nie zmieniać):
- `getMetadataJson()` — `PluginMetadata` opakowanego pluginu (z `build`, jeśli dostępne).
- `getContractVersion()` — `PluginContract.CONTRACT_VERSION` (obecnie `4`). Bundle zbudowany wcześniej
  nie zna tych transakcji: odpowiedź jest pusta (`null` / `0`) albo wyjątek — host traktuje to jako
  „brak metadanych" i „kontrakt 0".

Wersje kontraktu: `1` — transakcje do `getKeyboardFilterRulesJson`; `2` — `getMetadataJson`,
`getContractVersion`; `3` — `executePayload`, `IPluginContext.onInitialized` i `IHardwarePlugin.releaseForHandover`;
`4` — `IHardwarePlugin.getPermissionController` i `IPluginContext.getPermissionHost`.
Nowy bundle działa ze starym HAL (stary HAL woła
`execute(String, String)`, które wrapper nadal implementuje), a stary bundle z nowym HAL (kontrakt < 3 →
`execute(String, String)`).

## EventBus

```kotlin
class EventBus {
    data class EventEnvelope(val eventName: String, val jsonData: String, val sourcePluginId: String)
    data class PluginListener(val listenerPluginId: String, val pattern: String, val callback: ...)

    fun emit(eventName: String, jsonData: String, sourcePluginId: String)
    fun addPluginListener(listenerPluginId: String, pattern: String, callback: ...)
    val events: SharedFlow<EventEnvelope>   // dla TransportRegistry

    companion object {
        fun matchesPattern(pattern: String, eventName: String): Boolean
        // "*" → true, "rfid.*" → prefix, exact → exact
    }
}
```

Loop protection: emit() iteruje plugin listeners, pomija te gdzie
listenerPluginId == sourcePluginId.

## PluginContextImpl

Per-plugin instancja:
```kotlin
class PluginContextImpl(
    private val ownerPluginId: String,
    private val registry: PluginRegistry,
    private val eventBus: EventBus,
    override val applicationContext: Context
) : PluginContext
```

emitEvent → eventBus.emit(sourcePluginId = ownerPluginId)
onEvent → eventBus.addPluginListener(listenerPluginId = ownerPluginId)

## PluginRegistry

- registerBuiltIn(plugin: HalPlugin)
- discoverExternal() → PackageManager → bindService → AidlPluginAdapter
- initializeAll(appContext) → PluginContextImpl per plugin → initialize()
- findForMethod(method) → mapuje prefix na capability → plugin
- allCapabilities(), getAllDescriptors()
- Kolejność: vendor-specific → generic → external → initializeAll()
- Konflikt `pluginId`: każdy plugin ma *slot* z wieloma kandydatami (implementacjami); aktywny jest jeden,
  wybierany deterministycznie (preferencja użytkownika, najnowsze wydanie biblioteki, potem `BUILT_IN` >
  `EXTERNAL` > `APP_EMBEDDED`, na końcu `sourceId`). Wybór nie zależy od kolejności rejestracji ani
  zakończenia bindowania. Pełny opis: [`plugin-sources.md`](plugin-sources.md).
- Wbudowany plugin wyparty przez implementację spoza HAL czeka w rezerwie i **trzyma swoje kontrakty**
  (interfejsy zdefiniowane przez built-in pozostają nieredefiniowalne z zewnątrz, także dla
  `APP_EMBEDDED`). Wyparty przez innego built-ina nie czeka — jest zwalniany razem z kontraktami.
- Pominięty (nieaktywny) kandydat nie jest trzymany jako uruchomiona usługa: bundle jest bindowany do
  odczytu metadanych, a przegrany — odpinany.
- Rozłączenie (`onServiceDisconnected`) zdejmuje plugin po **instancji**, nie po `pluginId`: plugin,
  który przegrał konflikt, nie zdejmuje zwycięzcy. Nic przy tym nie woła pluginu — binder już nie
  żyje i każde wywołanie `AidlPluginAdapter` rzuciłoby `DeadObjectException`.
- Nieobsługiwany plugin (`isSupported() == false`), wbudowany czy zewnętrzny, jest tylko listowany i
  nie zajmuje `pluginId`, który już jest znany — nie przemianowuje innego pluginu (built-in na
  external ani odwrotnie) i nie dubluje wpisu na liście nieobsługiwanych.
