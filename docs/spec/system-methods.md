# Metody systemowe

Metody obsługiwane bezpośrednio przez CommandRouter, bez routowania do pluginów.
Dostępne na WSZYSTKICH kanałach (AIDL, WS, HTTP, Intent).

## system.ping

Sprawdzenie czy usługa działa. Bez autoryzacji.

```
→ execute("system.ping", "{}")
← {"pong":true,"timestamp":1700000000}
```

HTTP: `GET /api/health` (alias, bez Bearer)

## system.status

Status usługi. Wymaga tokenu.

> Klienci SDK z pluginami osadzonymi (Kotlin `getStatus()`, JS przez most natywny) odpowiadają na to z katalogu
> współdzielonego: do ciała HAL dokładają `"local"`, a bez HAL lub tokenu zwracają `{"mode":"offline",…}` bez
> `uptime`/`transports` ([`android-client-sdk.md`](android-client-sdk.md), [`mobile-integrations.md`](mobile-integrations.md)).
> Sam HAL nadal wymaga tokenu.

```
→ execute("system.status", "{}")
← {
    "uptime": 3600,
    "plugins": {
      "sunmi.printerx.printer": {
        "version":1,"capabilities":["sunmi.printerx.printer"],"source":"built_in",
        "implementation": {"source":"built_in","sourceId":"builtin:dev.duma.android.hal.plugins.sunmi.printerx.printer.SunmiPrinterXPrinterPlugin","buildVersionCode":20,"buildVersionName":"0.0.17"}
      },
      "vendor.thing": {
        "version":1,"capabilities":["vendor.thing"],"source":"external","package":"com.vendor.bundle",
        "implementation": {"source":"external","sourceId":"com.vendor.bundle/.PluginService","packageName":"com.vendor.bundle","buildVersionCode":21,"buildVersionName":"0.0.18"}
      }
    },
    "transports": {
      "aidl": {"running":true,"toggleable":false},
      "ws": {"running":true,"toggleable":false,"sessions":3},
      "http": {"running":true,"toggleable":false},
      "intent": {"running":true,"toggleable":true,"enabled":true},
      "broadcast": {"running":true,"toggleable":true,"enabled":true}
    },
    "tokens": {"active":5,"expired_cleaned":12}
  }
```

Obiekt `implementation` (w `system.status` i w każdym deskryptorze `system.describe`) opisuje **aktywną
implementację** pluginu — to, która kopia go obsługuje (patrz [`plugin-sources.md`](plugin-sources.md)):

| Pole | Znaczenie |
|------|-----------|
| `source` | `built_in`, `external` albo `app_embedded` |
| `sourceId` | identyfikator implementacji: `builtin:<klasa>` albo `ComponentName.flattenToShortString()` |
| `packageName` | pakiet aplikacji (brak dla `built_in`) |
| `buildVersionCode`, `buildVersionName` | wydanie biblioteki pluginu; pola pomijane, gdy implementacja nie niesie metadanych |

HTTP: `GET /api/status` (z Bearer)

## system.describe

Opis dostępnego API — agreguje PluginDescriptor ze wszystkich pluginów.
Wymaga tokenu. Klient widzi tylko metody/eventy do których ma uprawnienia.

> Klienci SDK z pluginami osadzonymi (Kotlin `getDescribe()`, JS przez most natywny) odpowiadają na to z katalogu
> współdzielonego: HAL scalony z pluginami aplikacji (`"mode":"online"`), a bez HAL lub tokenu sam katalog
> lokalny (`"mode":"offline"`, `"remoteError"`). Sam HAL nadal wymaga tokenu.

```
→ execute("system.describe", "{}")
← {
    "plugins": [
      {
        "pluginId": "sunmi.printerx.printer",
        "version": 1,
        "capabilities": ["sunmi.printerx.printer"],
        "implementation": {"source":"built_in","sourceId":"builtin:dev.duma.android.hal.plugins.sunmi.printerx.printer.SunmiPrinterXPrinterPlugin","buildVersionCode":20,"buildVersionName":"0.0.17"},
        "methods": [
          {"name":"sunmi.printerx.printer.line.printText","description":"Print receipt","permission":"sunmi.printerx.printer"},
          {"name":"sunmi.printerx.printer.query.getStatus","description":"Get status","permission":"sunmi.printerx.printer"}
        ],
        "events": []
      },
      {
        "pluginId": "sunmi.scanner.inner",
        "version": 1,
        "capabilities": ["sunmi.scanner.inner"],
        "providesInterfaces": ["barcodeScanner"],
        "methods": [
          {"name":"sunmi.scanner.inner.trigger","description":"Trigger scan","permission":"sunmi.scanner.inner"},
          {"name":"sunmi.scanner.inner.stop","description":"Stop scanning","permission":"sunmi.scanner.inner"}
        ],
        "events": [
          {"name":"sunmi.scanner.inner.barcode","description":"Barcode scanned","permission":"sunmi.scanner.inner"},
          {"name":"barcodeScanner.onScan","description":"Unified barcode scanner event","permission":"barcodeScanner"}
        ]
      }
    ]
  }
```

HTTP: `GET /api/describe` (z Bearer)

Obok `plugins`, `system.describe` zwraca `interfaces: [...]` (warstwa interfejsów — m.in. `printer`,
`barcodeScanner`, `light`) oraz — dla każdego pluginu — `providesInterfaces` / `definesInterfaces`
(tylko kontrakty, które plugin faktycznie trzyma; odrzucony kontrakt nie jest ogłaszany). Skaner
`sunmi.scanner.inner` udostępnia interfejs `barcodeScanner` (metoda `barcodeScanner.trigger`, event `barcodeScanner.onScan`),
a `sunmi.printerx.printer` — interfejs `printer`. Szczegóły: [`interfaces.md`](interfaces.md).

## system.interface.setOrder / system.interface.setEnabled

Konfiguracja kolejności i włączenia providerów interfejsu (persystowane). Zmiana emituje event
`system.interfaces.changed`.

Wymaga uprawnień przestawianego interfejsu — każdego, które deklaruje jego kontrakt. Zapis jest
trwały i obejmuje całe urządzenie, więc token zawężony do jednego interfejsu nie przestawi innego.

```
→ execute("system.interface.setOrder",
          "{\"interfaceId\":\"light\",\"order\":[\"sunmi.statuslight\",\"sunmi.tms.led\"]}")
→ execute("system.interface.setEnabled",
          "{\"interfaceId\":\"light\",\"pluginId\":\"sunmi.tms.led\",\"enabled\":false}")
```

Kolejność steruje też domyślnym providerem (pierwszy dostępny+włączony). Wybór providera w pojedynczym
wywołaniu: sufiks `metoda@providerId`. Handler zwracany jest w nagłówku odpowiedzi (`provider`).
Pełny opis: [`interfaces.md`](interfaces.md).

## Eventy zmian: system.plugins.changed / system.interfaces.changed

Sygnał dla klienta, że wynik `system.status` / `system.describe` mógł się zmienić i warto go
odczytać ponownie (demo robi to w `useSystemChanges`).

`system.plugins.changed` — `{"pluginId": "...", "available": true|false, "change": "..."}`:

| `change` | Kiedy | `available` |
|----------|-------|-------------|
| `availability` | hot-plug: plugin wywołał `setPluginAvailable` ze zmienioną wartością | nowa wartość |
| `connected` | pierwsza implementacja pluginu spoza HAL (bundle APK lub aplikacja) zaczęła go obsługiwać, a wcześniej nikt tego nie robił; także plugin niewspierany na urządzeniu, który właśnie się pojawił na liście | `true` (`false` dla niewspieranego) |
| `disconnected` | ostatnia implementacja pluginu zniknęła (proces padł i nie ma zastępstwa, aplikacja wyłączona/usunięta) | `false` |
| `implementation` | aktywna implementacja zmieniła się na inną (nowsze wydanie, preferencja użytkownika, awaria lub powrót poprzedniej); payload ma dodatkowe pole `sourceId` nowej implementacji | `true`, o ile plugin nie jest logicznie niedostępny |

Zmiana semantyki: przełączenie między implementacjami (np. bundle wypiera wbudowany plugin albo po
jego odejściu wbudowany wraca) to teraz zawsze `implementation`, a nie `connected` / `disconnected` —
te dwa oznaczają wyłącznie pojawienie się pierwszej i zniknięcie ostatniej implementacji. Kandydat,
który przegrał wybór albo jest dopiero sprawdzany, nie emituje niczego.

Każda zmiana jest ogłaszana raz, względem tego, co klienci usłyszeli ostatnio. Aktualizacja aplikacji z
aktywną implementacją (ten sam `sourceId`, inny build) to jedno `implementation` z tym samym
`sourceId`. Aktualizacja, która niczego nie zmienia, nie emituje nic. Gdy aktywna implementacja
znika, a inny kandydat jest właśnie wiązany lub sprawdzany, HAL czeka na jego wynik. Potem wysyła
`implementation`, jeśli zastępca przejął plugin, albo `disconnected`, jeśli zastępstwa nie ma. W tym
czasie wywołania pluginu mogą chwilowo kończyć się błędem `unavailable`.

Rejestracja przy starcie serwisu nie emituje eventów — nie ma jeszcze klientów.

`system.interfaces.changed` — `{"interfaceId": "..."}` po `system.interface.setOrder` / `setEnabled`.

## Filtrowanie per uprawnienia

system.describe filtruje wynik na podstawie uprawnień tokenu:
- Token z permissions=["printer"] → widzi tylko metody/eventy z permission "printer"
  oraz ich vendor-specific warianty (sunmi.printer, zebra.printer)
- Token z permissions=["*"] lub unrestricted → widzi wszystko

## Routing w CommandRouter

```kotlin
suspend fun execute(token: String?, method: String, params: String, callerContext: CallerContext): String {
    return when (method) {
        "system.ping" -> handlePing()                    // Bez tokenu
        "system.status" -> {
            requireToken(token, callerContext)
            handleStatus()
        }
        "system.describe" -> {
            val tokenEntity = requireToken(token, callerContext)
            handleDescribe(tokenEntity.permissions)      // Filtruj per uprawnienia
        }
        else -> {
            val tokenEntity = requireToken(token, callerContext)
            routeToPlugin(tokenEntity, method, params)   // Normalne routowanie
        }
    }
}
```
