# Kontrakt pluginów

## HalPlugin — interfejs in-process

```kotlin
interface HalPlugin {
    val pluginId: String      // "sunmi.printer", "printer", "scanner"
    val version: Int
    fun getCapabilities(): List<String>
    fun getDescriptor(): PluginDescriptor
    fun initialize(pluginContext: PluginContext)
    suspend fun execute(method: String, params: String): String
    fun setEventCallback(callback: HalPluginEventCallback?)
    fun dispose() {}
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
    suspend fun execute(method: String, params: String): String
    fun getAvailableCapabilities(): List<String>
    fun hasCapability(capability: String): Boolean
    fun emitEvent(eventName: String, jsonData: String)
    fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit)
    val applicationContext: android.content.Context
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
    List<String> getCapabilities();
    String execute(String method, String jsonParams);
    String getDescriptorJson();     // JSON serialized PluginDescriptor
    void registerEventCallback(IPluginEventCallback callback);
    void unregisterEventCallback(IPluginEventCallback callback);
    void initialize(IPluginContext context);
    // dopisane później (na końcu — zgodność ze starszymi bundle'ami / hal-service):
    String getSettingsJson();       // JSON List<PluginSetting>; starszy bundle → null = brak ustawień
    void onSettingChanged(String key, boolean value);
    String getKeyboardFilterRulesJson();  // dopisane na końcu; JSON List<KeyboardFilterRule>
    String getMetadataJson();       // dopisane (kontrakt v2); JSON PluginMetadata
    int getContractVersion();       // dopisane (kontrakt v2); PluginContract.CONTRACT_VERSION = 2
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
}
```

IPluginEventCallback.aidl:
```
interface IPluginEventCallback {
    void onEvent(String eventName, String jsonData);
    void onError(String deviceType, int code, String message);
}
```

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

## PluginServiceWrapper

Opakowuje HalPlugin → IHardwarePlugin.Stub:
Używany przez bundle APK (plugin-sunmi-*-bundle, plugin-msr605x-bundle, plugin-dymo-bundle). Żyje w hal-contract.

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
- `getContractVersion()` — `PluginContract.CONTRACT_VERSION` (obecnie `2`). Bundle zbudowany wcześniej
  nie zna tych transakcji: odpowiedź jest pusta (`null` / `0`) albo wyjątek — host traktuje to jako
  „brak metadanych" i „kontrakt 0".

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
