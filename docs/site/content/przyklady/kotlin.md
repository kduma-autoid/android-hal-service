# Przykład Kotlin

Poniższa funkcja zawieszająca uzyskuje token, pobiera katalog przez Binder i zamyka klienta. Uruchom ją w korutynie i obsłuż ewentualny wyjątek w interfejsie aplikacji. Jeśli ekran stale używa HAL, utrzymuj klienta w jednym właścicielu cyklu życia i zamknij go przy zakończeniu.

```kotlin
import android.content.Context
import dev.duma.android.hal.client.HalClient

suspend fun loadCatalog(context: Context): String? {
    val client = HalClient.builder(context)
        .clientId("my-pos")
        .requestedPermissions("printer")
        .build()
    try {
        client.requestToken()
        return client.getDescribe().body
    } finally {
        client.close()
    }
}
```

[Pełna aplikacja Android](https://github.com/kduma-autoid/android-hal-service/tree/v0.0.18/clients/android/example) · [Przykład nasłuchu przez Flow](/start/zdarzenie)
