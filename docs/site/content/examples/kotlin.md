# Kotlin example

This suspending function requests a token, reads the catalog through Binder, and closes the client. Run it in a coroutine and handle exceptions in your UI. If a screen uses HAL continuously, bind the client to that screen’s lifecycle and close it when the owner is destroyed.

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

[Complete Android example](https://github.com/kduma-autoid/android-hal-service/tree/v__HAL_VERSION__/clients/android/example) · [Event subscription with Flow](/getting-started/first-event)
