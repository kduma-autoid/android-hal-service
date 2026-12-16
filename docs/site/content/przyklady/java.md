# Przykład Java

Uruchom żądanie z akcji użytkownika i trzymaj klienta w polu aktywności lub innego właściciela cyklu życia. Zamknij klienta w metodzie sprzątającej tego właściciela, np. w `onDestroy()` aktywności.

```java
import dev.duma.android.hal.client.HalClient;

HalClient client = HalClient.builder(context)
    .clientId("my-pos")
    .requestedPermissions("printer")
    .build();

client.requestTokenAsync(
    token -> client.getDescribeAsync(
        result -> System.out.println(result.getBody()),
        error -> System.err.println(error.getMessage())
    ),
    error -> System.err.println(error.getMessage())
);
```

[Aplikacja demo Java](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/clients/android/example/src/main/java/dev/duma/android/hal/client/example/JavaDemoActivity.java) · [SDK Android Java](/sdks/java)
