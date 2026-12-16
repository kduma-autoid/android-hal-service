# Standalone — pluginy bez HAL Service

Użycie pluginów HAL bezpośrednio w aplikacji końcowej, bez HAL Service, jest **zaimplementowane**:
zapewnia je host pluginów osadzonych (`hal-client-embedded`) oraz `HalClient` w trybie
`HalMode.LOCAL_ONLY`. Dawny projekt (`StandalonePluginContext`, osobne „typed SDK” dla trybów standalone
i remote) został zastąpiony tym rozwiązaniem i nie jest rozwijany.

W trybie lokalnym:

- plugin działa w procesie aplikacji; HAL Service nigdy nie jest bindowany (`connectionState` =
  `UNAVAILABLE`), a polecenia i zdarzenia nie wymagają tokenu;
- ten sam plugin (ta sama klasa `HalPlugin`) działa w trybie hybrydowym i zdalnym — zmienia się tylko
  `HalMode`, nie kod wywołujący;
- `PluginContext` pluginu dostarcza host (zob. [`embedded-plugins.md`](embedded-plugins.md)).

## Minimalny przykład

Zależności: `hal-client`, `hal-client-embedded` i artefakt pluginu
([`android-client-sdk.md`](android-client-sdk.md#współrzędne-i-instalacja)).

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Musi być tutaj, przed zbudowaniem klienta: klient odczytuje host raz, w build().
        HalEmbeddedPlugins.install(this) {
            register(factory = { DemoAlphaPlugin() })        // PRIVATE (domyślnie)
        }
    }
}

// W aktywności / ViewModelu:
val client = HalClient.builder(context)
    .clientId("my-app")
    .mode(HalMode.LOCAL_ONLY)
    .build()

val result = client.execute("demo.echo", """{"text":"hi"}""")
check(result.executedLocally)                 // bez HAL Service, bez tokenu

client.events("demo.*").collect { ev -> println("${ev.name}: ${ev.data}") }
client.close()
```

`build()` w `LOCAL_ONLY` bez zainstalowanego hosta rzuca `IllegalStateException`. Tryb `AUTO` z tym samym
hostem pozwala dodatkowo korzystać z HAL Service, gdy jest zainstalowany (routing hybrydowy), a w razie
jego braku pracuje lokalnie.

## Ograniczenia

- Plugin korzysta z własnych uprawnień Androida aplikacji (USB, kamera itd.) — HAL Service ich nie
  pośredniczy. Tylko jeden proces naraz powinien trzymać dany sprzęt; przy `SHARED` dba o to
  koordynacja własności ([`android-client-sdk.md`](android-client-sdk.md#routing-hybrydowy)).
- `HalClient.getDescribe()` i `getStatus()` odpowiadają z katalogu lokalnego (`"mode":"offline"` w
  trybie hybrydowym; w `LOCAL_ONLY` bez `remoteError`).
- Wywołania między pluginami (`PluginContext.execute` / `executeInterface`) działają w obrębie pluginów
  zarejestrowanych w hoście aplikacji; pluginów spoza aplikacji w trybie `LOCAL_ONLY` nie ma.

## Powiązane

- [`embedded-plugins.md`](embedded-plugins.md) — ekspozycja `PRIVATE` / `SHARED`, usługa providera, manifest.
- [`android-client-sdk.md`](android-client-sdk.md) — pełne API klienta, tryby, błędy.
- [`plugin-creation-guide.md`](plugin-creation-guide.md) — jak napisać plugin.
