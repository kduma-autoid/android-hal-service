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
    fun getSetupCodes(): List<SetupCode> = emptyList()            // kody konfiguracyjne sprzętu
}

data class PluginSetting(val key: String, val title: String, val description: String = "", val default: Boolean)

data class PluginNotice(
    val id: String, val level: Level /* INFO, WARNING, ERROR */, val title: String,
    val description: String = "", val setupCodes: List<String> = emptyList(),  // id kodów, które to naprawiają
)

data class SetupCode(
    val id: String, val title: String, val description: String = "", val content: String,
    val format: Format = Format.CODE128 /* albo QR_CODE */, val readerInit: Boolean = false, val group: String? = null,
)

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

**Komunikaty pluginu (`PluginNotice`):** plugin mówi użytkownikowi, że coś z jego sprzętem trzeba
poprawić — np. skaner podłączony w trybie klawiatury USB, z którego HAL korzysta tylko częściowo. Plugin
wysyła *aktualny* komplet przez `PluginContext.setNotices(list)` za każdym razem, gdy się zmieni (także z
`initialize`); pusta lista czyści. hal-service pokazuje je na górze ekranu szczegółów pluginu (wg
poziomu), liczy WARNING/ERROR przy wierszu na liście pluginów i dodaje wiersz „Needs attention” na
Overview (i w widżecie). `setupCodes` wskazuje kody z `getSetupCodes()`, które problem usuwają — przy
komunikacie jest przycisk otwierający kod (id bez pokrycia w `getSetupCodes()` są pomijane). Komunikaty
nie są częścią API: klienci WS/AIDL ich nie widzą, nie ma eventu. Przyjmowane tylko od kontekstu bieżącej
instancji i bieżącego `initialize` (jak `setPluginAvailable`); znikają przy ponownym `initialize`,
wyparciu, rozłączeniu i `disconnectAll`. Dostępność pluginu nie ma znaczenia — niedostępny plugin też
może wyjaśniać, czemu.

**Kody konfiguracyjne (`SetupCode`):** kody kreskowe, które użytkownik pokazuje skanerowi pluginu, żeby
zmienić jego konfigurację (np. interfejs USB). `getSetupCodes()` — stała lista per instancja; hal-service
czyta ją przy otwarciu szczegółów (poza wątkiem UI, raz na instancję; błąd = brak kodów) i pokazuje w
zakładce „Setup codes” pogrupowaną wg `group`. Wybrany kod jest wyświetlany na pełnym ekranie: czarne
kreski na białym, całkowita liczba pikseli na moduł, strefy ciszy ≥ 10 modułów, ekran nie gaśnie i ma
pełną jasność. `CODE128` jest rysowany w zestawie B (drukowalne ASCII 32–126); `readerInit = true` daje
FNC3 na początku (Reader Initialisation) — skanery Newland wykonują kod konfiguracyjny tylko z nim. Kod
spoza zestawu B i `QR_CODE` (hal-service nie ma generatora QR) są pokazywane tylko jako tekst.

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
    fun setNotices(notices: List<PluginNotice>) {}                    // aktualne komunikaty; pusta lista czyści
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
  `setPluginAvailable`, `getBooleanSetting` i `setNotices` idą przez `IPluginContext`; `emitEvent` / `onEvent` są no-op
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
    String getSetupCodesJson();     // dopisane na końcu; JSON List<SetupCode>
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
    void setNoticesJson(String json);  // dopisane na końcu; JSON List<PluginNotice>, zastępuje poprzednie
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
- getSetupCodes() parsuje getSetupCodesJson(); stary bundle (bez tej transakcji: `null`) lub błąd →
  brak kodów. `setNoticesJson` z bundla trafia do `PluginContext.setNotices` hosta (wątek Bindera).
- Mieszane wersje: stary bundle na nowym hal-service — brak kodów i komunikatów; nowy bundle na starym
  hal-service — `setNotices` jest ignorowane (pusta odpowiedź / wyjątek łapany w `RemotePluginContext`),
  `getSetupCodesJson` nikt nie woła.

## PluginServiceWrapper

Opakowuje HalPlugin → IHardwarePlugin.Stub:
Używany przez bundle APK (plugin-sunmi-*-bundle, plugin-msr605x-bundle, plugin-dymo-bundle). Żyje w hal-contract.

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
- Konflikt `pluginId`: external wygrywa z built-in (wyparty built-in czeka w rezerwie i wraca, gdy
  external się rozłączy); między dwoma tego samego źródła wygrywa wyższa `version`, przy równej —
  pierwszy zarejestrowany.
- Rezerwa nie zależy od kolejności: built-in, który przyjdzie **po** externalu o tym samym id, też
  do niej trafia (nie jest inicjalizowany, dopóki nie wróci), a jego kontrakty od razu działają jak
  kontrakty built-ina — stan końcowy jest ten sam, co przy built-inie zarejestrowanym pierwszy. Na
  jeden slot czeka jeden built-in; kolejny o tym samym id jest pomijany.
- Built-in zastąpiony nowszym built-inem nie trafia do rezerwy — nie czeka na żaden external, więc
  jest zwalniany i znika razem ze swoimi kontraktami.
- Rozłączenie (`onServiceDisconnected`) zdejmuje plugin po **instancji**, nie po `pluginId`: plugin,
  który przegrał konflikt, nie zdejmuje zwycięzcy. Nic przy tym nie woła pluginu — binder już nie
  żyje i każde wywołanie `AidlPluginAdapter` rzuciłoby `DeadObjectException`.
- Nieobsługiwany plugin (`isSupported() == false`), wbudowany czy zewnętrzny, jest tylko listowany i
  nie zajmuje `pluginId`, który już jest znany — nie przemianowuje innego pluginu (built-in na
  external ani odwrotnie) i nie dubluje wpisu na liście nieobsługiwanych.
