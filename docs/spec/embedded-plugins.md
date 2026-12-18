# Pluginy osadzone w aplikacji: ekspozycja PRIVATE / SHARED i usługa providera

Aplikacja, która osadza pluginy HAL (`HalEmbeddedPlugins`, moduł `hal-client-embedded`), może być
jednocześnie **klientem** HAL (używa pluginów lokalnie) i **providerem** (HAL Service używa jej pluginów
jako implementacji `APP_EMBEDDED`, zob. [`plugin-sources.md`](plugin-sources.md)). Ten dokument opisuje
drugą rolę: moduł `:clients:android:hal-client-provider`.

## Ekspozycja pluginu

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        HalEmbeddedPlugins.install(this) {
            register(factory = { DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
            register(factory = { InternalPlugin() })                // PRIVATE (domyślnie)
        }
    }
}
```

| Ekspozycja | Znaczenie |
|---|---|
| `PRIVATE` (domyślna) | tylko ta aplikacja (trasy lokalne, fallback offline). HAL nigdy go nie widzi; usługa providera dla niego nie zadziała. |
| `SHARED` | lokalnie **i** dla HAL przez usługę providera. To ta sama instancja: jeden obiekt, jedna inicjalizacja, licznik dzierżaw `LOCAL` + `REMOTE`. |

**`HalEmbeddedPlugins.install` musi być wywołane w `Application.onCreate`.** HAL uruchamia proces
providera samodzielnie (bind do usługi), bez żadnego UI; `Application.onCreate` jest jedynym miejscem, które
zawsze wykona się przed utworzeniem usługi. Gdy hosta brak, `onBind` loguje błąd
(`HalProvider: … the embedded plugin host is not installed`) i zwraca `null` — HAL zapisuje to jako
*null binding* i kandydat nie pojawia się.

## Usługa providera

`HalSharedPluginService` (abstrakcyjna) + gotowe podklasy `HalPluginSlot0` … `HalPluginSlot15`
(pakiet `dev.duma.android.hal.client.provider`). Android wymaga osobnego komponentu manifestu na każdy
eksportowany plugin, a zestaw pluginów aplikacji jest znany dopiero przy budowaniu — stąd 16 slotów.
Jedna aplikacja może wyeksponować maksymalnie 16 pluginów `SHARED`.

`onBind` czyta meta-data **własnego** elementu `<service>` (`plugin.id`) przez
`PackageManager.getServiceInfo(ComponentName(this, javaClass), GET_META_DATA)`, sprawdza, że plugin jest
zarejestrowany jako `SHARED`, i zwraca hostowany `PluginServiceWrapper`. PRIVATE, nieznany plugin, brak
`plugin.id` lub brak hosta → `null` + głośny log (`E/HalProvider`). Cykl życia dzierżawy: zob.
[`plugin-contract.md`](plugin-contract.md#pluginservicewrapper).

Ważne: `onBind` i metadane **nie** inicjalizują pluginu. HAL inspekcjonuje kandydata przez bind +
odczyt metadanych bez `initialize` i odpina przegranych; dzierżawa `REMOTE` powstaje dopiero w
`initialize(IPluginContext)`.

Gdy HAL przełącza się na inną kopię tego pluginu, woła na tej `releaseForHandover` i czeka na potwierdzenie
(plan §5.4, §8): provider odłącza HAL i **zwalnia także dzierżawę `LOCAL` własnego UI aplikacji**, a potwierdza
dopiero po `dispose()` pluginu (po dopłynięciu wykonań w toku, do 5 s). Dwie kopie nigdy nie trzymają tego samego
urządzenia. Aplikacja widzi wtedy `ownership_released`; jej następny `execute` z routera lokalnego może jednak
odzyskać plugin, dopóki katalog z HAL jest nieaktualny (best effort, zob.
[`android-client-sdk.md`](android-client-sdk.md)). Wywołanie, któremu kopia ustąpiła tuż przed startem, klient
kieruje ponownie do HAL, gdy bieżący katalog już na niego wskazuje.

Wynik tego `initialize` provider zgłasza HAL (`onInitialized`, raz na dołączenie): gdy `initialize()`
pluginu rzuca, HAL traktuje kopię jako uszkodzoną i przechodzi na następną. Plugin bez sprzętu ma wywołać
`setPluginAvailable(false)` i wrócić normalnie (zob. [`plugin-contract.md`](plugin-contract.md)).

## Uprawnienia podczas pracy aplikacji POS

Uprawnienie należy do APK providera. Gdy HAL v4 inicjalizuje plugin `SHARED`, obejmuje swoją kolejką
także wywołania z lokalnej aplikacji POS. Jeśli POS jest na pierwszym planie, a HAL działa w tle,
`ensureRuntimePermission(CAMERA)` przy braku zgody i braku trwającego żądania zwraca `Missing`.
Skaner zgłasza `permission_denied`. Aplikacja POS nie otwiera wtedy drugiego dialogu. Operator może
nadać dostęp do kamery pakietowi POS na ekranie „Urządzenie i uprawnienia” w HAL i ponowić skan.
Aplikacja POS może też zadbać o zgodę podczas własnej konfiguracji przed uruchomieniem pluginu.

Jeśli HAL nie jest podłączony lub używa kontraktu sprzed v4, plugin może poprosić o zgodę lokalnie
(`Unknown`). Błąd połączenia z aktywnym HAL zwraca `Restricted` i nie upoważnia do lokalnego pytania.

Gdy do działającego pluginu dołącza HAL v4, host przekazuje mu bieżące stany USB i zawiesza
lokalną kolejkę. Po zwykłym odłączeniu HAL lokalna kolejka wznawia obsługę, jeśli aplikacja nadal
korzysta z tej instancji. Ponowna inicjalizacja przez HAL nie włącza chwilowo lokalnych pytań.
Sterowniki korzystające z `UsbPermissionGate` przekazują zmianę przez
`onUsbPermissionHostChanged(managed)` do `gate.hostChanged(managed)`.

## Deklaracja w manifeście

### Aplikacje natywne (ręcznie)

```xml
<application ...>
    <service
        android:name="dev.duma.android.hal.client.provider.HalPluginSlot0"
        android:exported="true">
        <intent-filter>
            <action android:name="dev.duma.android.hal.HARDWARE_PLUGIN" />
        </intent-filter>
        <meta-data android:name="plugin.id" android:value="demo.alpha" />
        <meta-data android:name="plugin.source" android:value="app_embedded" />
        <meta-data android:name="plugin.version" android:value="1" />
        <meta-data android:name="plugin.build.versionCode" android:value="20" />
        <meta-data android:name="plugin.build.versionName" android:value="0.0.17" />
        <meta-data android:name="plugin.label" android:value="Demo Alpha" />
    </service>
</application>
```

HAL widzi usługi z filtrem `HARDWARE_PLUGIN` w pakietach (`<queries>` po stronie HAL), więc aplikacja
providera nie potrzebuje niczego poza powyższym. Meta-data `plugin.version`, `plugin.build.*` i
`plugin.label` są opcjonalne (HAL używa ich, zanim usługa odpowie); `plugin.id` jest wymagane;
`plugin.source=app_embedded` oznacza kandydata `APP_EMBEDDED`. Każdy slot obsługuje jeden plugin; kolejność
slotów nie ma znaczenia, ale **nazwa komponentu = `sourceId`** implementacji, więc nie przenoś pluginu
między slotami bez potrzeby.

### Generator (Expo, Capacitor)

`ProviderManifestGenerator` (czysty Kotlin/JVM, testowalny) zamienia listę pluginów w elementy
`<service>`; narzędzia TypeScript (plugin konfiguracyjny Expo, `sync` Capacitora) muszą wygenerować
**dokładnie ten sam** tekst. Specyfikacja formatu:

1. Wejście: uporządkowana lista `{pluginId, label?, version (int, domyślnie 0), build? {versionCode, versionName?}}`.
   `pluginId` niepusty i unikalny; więcej niż 16 pozycji → błąd (`At most 16 plugins …`).
2. Pozycja *i* (od 0, w kolejności wejścia) dostaje klasę `dev.duma.android.hal.client.provider.HalPluginSlot<i>`.
3. Element (wcięcie bazowe `B`, 4 spacje na poziom, każda linia kończy się `\n`):

```
B<service
B    android:name="dev.duma.android.hal.client.provider.HalPluginSlot<i>"
B    android:exported="true">
B    <intent-filter>
B        <action android:name="dev.duma.android.hal.HARDWARE_PLUGIN" />
B    </intent-filter>
B    <meta-data android:name="plugin.id" android:value="<pluginId>" />
B    <meta-data android:name="plugin.source" android:value="app_embedded" />
B    <meta-data android:name="plugin.version" android:value="<version>" />
B    <meta-data android:name="plugin.build.versionCode" android:value="<versionCode>" />   (tylko gdy build)
B    <meta-data android:name="plugin.build.versionName" android:value="<versionName>" />   (tylko gdy build.versionName niepuste)
B    <meta-data android:name="plugin.label" android:value="<label>" />                     (tylko gdy label niepusty)
B</service>
```

4. Wartości są escapowane (kolejność: najpierw aapt2, potem XML):
   - aapt2: `\` → `\\`; wartość zaczynająca się od `@`, `?` lub `#` dostaje prefiks `\` (`\@`, `\?`, `\#`) —
     inaczej aapt2 odczyta ją jako referencję do zasobu / kolor i zepsuje build lub zmieni wartość;
   - XML: `& < > " '` → `&amp; &lt; &gt; &quot; &apos;`.
5. Elementy są łączone bez separatora, w kolejności slotów.
6. Uwaga: Android zapisuje `android:value` wyglądające na liczbę jako liczbę; HAL czyta wartość jako tekst, więc
   to jest bezstratne dla id, `plugin.version` i `versionCode`, ale `versionName` typu `1.10` odczyta się jako `1.1`.
   Używaj trzech członów (`1.10.0`).

## Autodiagnostyka

`HalProviderDiagnostics.check(context)` (lub `checkAndLog(context)` w buildach debug, po `install`)
porównuje manifest z zarejestrowanymi pluginami i raportuje (`ProviderDiagnosticsReport`):

- brak hosta (`install` niewywołane),
- pluginy `SHARED` bez usługi providera (HAL ich nie odkryje),
- usługi wskazujące nieznany plugin (null binding),
- usługi wskazujące plugin `PRIVATE` (odmowa bindowania),
- ten sam `plugin.id` zadeklarowany w kilku usługach,
- usługi `HARDWARE_PLUGIN` bez `plugin.id`.

## Kontrola wołającego

Usługi slotów są `exported="true"` (HAL musi się z nimi połączyć), ale **hostowany plugin obsługuje tylko HAL
Service**. `HalSharedPluginService` ustawia na wrapperze `PackageCallerPolicy`: każda transakcja jest
sprawdzana po `Binder.getCallingUid()`; dozwolone są uid własnego procesu i uid dozwolonych pakietów.
Odrzucone wywołanie rzuca `SecurityException` (przed dotknięciem pluginu; przychodzący `HalPayload` jest
zamykany), więc obcy proces nie uruchomi sprzętu.

- Domyślnie dozwolony pakiet: `dev.duma.android.hal.service`.
- Zmiana/rozszerzenie: meta-data na poziomie `<application>`:
  ```xml
  <meta-data android:name="dev.duma.android.hal.provider.allowedCallers"
             android:value="default,com.example.testharness" />
  ```
  lista pakietów rozdzielona przecinkami; token `default` oznacza HAL Service, więc lista bez niego
  *zastępuje* domyślną. Na API 30+ każdy dodatkowy pakiet trzeba dopisać w `<queries><package …/></queries>`
  (pakiet HAL deklaruje biblioteka providera).
- Uid pakietów są rozwiązywane leniwie i odświeżane (nie częściej niż co 2 s), gdy przyjdzie nieznany uid —
  przeinstalowany HAL z nowym uid jest akceptowany bez restartu procesu.

Pozostaje zasada: pluginy, które nie powinny być osiągalne dla HAL, rejestruj jako `PRIVATE`.
