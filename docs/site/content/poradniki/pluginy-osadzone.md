# Pluginy osadzone

Plugin osadzony jest częścią aplikacji Android. Kod pluginu i jego zależności pobierz przez Maven, a konfigurację wykonaj na etapie budowania aplikacji.

| Ekspozycja | Kto może używać pluginu |
| --- | --- |
| `PRIVATE` / `private` | Klient wewnątrz aplikacji, która osadziła plugin |
| `SHARED` / `shared` | Klient lokalny oraz HAL Service po wykryciu usługi providera |

## Android

Dodaj `hal-client-embedded` i artefakt pluginu. Zainstaluj hosta przed zbudowaniem pierwszego klienta. Przykład korzysta z demonstracyjnego artefaktu `plugin-generic-demo-lib`.

```kotlin
import android.app.Application
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin

class PosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        HalEmbeddedPlugins.install(this) {
            register(factory = { DemoAlphaPlugin() })
        }
    }
}
```

Zarejestruj `PosApplication` w manifeście. Dla ekspozycji `SHARED` dodaj także `hal-client-provider` i deklarację usługi providera z unikalnym `plugin.id`. [Specyfikacja hosta i przykładowy manifest](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/embedded-plugins.md)

## Expo i Capacitor

Lista `embeddedPlugins` zawiera `artifact` i pełną nazwę `pluginClass`. Ustaw `exposure: 'shared'` razem z `pluginId`, jeśli HAL Service ma wykrywać plugin. Domyślna ekspozycja to `private`.

- **Expo** umieść listę w opcjach pluginu `@kduma-autoid/hal-client-expo`, potem wykonaj prebuild.
- **Capacitor** umieść listę w `plugins.HalClient` w konfiguracji aplikacji, potem wykonaj `cap sync android` z hookiem opisanym w [instalacji Capacitora](/sdks/capacitor).

Obie platformy wymagają ponownego zbudowania aplikacji po zmianie listy. [Przykłady konfiguracji mobilnych](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/mobile-integrations.md)
