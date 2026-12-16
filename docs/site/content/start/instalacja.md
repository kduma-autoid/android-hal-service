# Instalacja

## Urządzenie z Androidem

1. Pobierz APK HAL Service z [wydań GitHub](https://github.com/kduma-autoid/android-hal-service/releases). Wersję `sunmi` wybierz dla obsługiwanych urządzeń Sunmi, a `generic` dla pozostałych urządzeń. Zacznij od wariantu stabilnego, bez sufiksu `-development`.
2. Uruchom usługę na urządzeniu. Jeśli integracja sprzętu jest dostarczana osobno, zainstaluj także właściwy pakiet pluginów.
3. Dla integracji sieciowej sprawdź adres i dostępność transportu. Domyślny port to `8400`. `localhost` wskazuje urządzenie uruchamiające klienta.

## SDK

Pakiety JavaScript, Expo i Capacitor pobieraj z rejestru HAL. Dodaj do `.npmrc` w projekcie:

```ini
@kduma-autoid:registry=https://hal-registry.duma.dev/npm/
```

::: code-group

```sh [TypeScript]
npm install @kduma-autoid/hal-client@0.0.18
```

```sh [Expo]
npx expo install @kduma-autoid/hal-client-expo@0.0.18
```

```sh [Capacitor]
npm install @kduma-autoid/hal-client-capacitor@0.0.18
```

:::

Dla Kotlin i Java dodaj repozytorium Maven oraz zależność. Gradle pobierze także zależności przechodnie. SDK Android wymaga co najmniej API 24.

```kotlin
// settings.gradle.kts — wewnątrz dependencyResolutionManagement.repositories
maven {
    url = uri("https://hal-registry.duma.dev/maven")
    content {
        includeGroup("dev.duma.android.hal")
        includeGroup("dev.duma.android.hal.vendor")
    }
}

// app/build.gradle.kts — wewnątrz dependencies
implementation("dev.duma.android.hal:hal-client:0.0.18")
```

Na Androidzie dokończ konfigurację [Expo](/sdks/expo) lub [Capacitora](/sdks/capacitor) przed zbudowaniem aplikacji. Klient HTTP albo WebSocket może korzystać z protokołu bez instalacji SDK.

## Sprawdzenie dostępności

```sh
curl --fail-with-body http://localhost:8400/api/health
```

Jeśli uruchamiasz polecenie poza urządzeniem z usługą, podaj jego osiągalny adres. W aplikacji webowej użyj adresu zgodnego z ustawieniami przeglądarki, CORS i TLS. Następnie wykonaj [pierwszą komendę](/start/komenda).
