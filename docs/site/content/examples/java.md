# Java example

Start the request from a user action. Keep the client in a field on the activity or another lifecycle owner, and close it in that owner’s cleanup method, such as an activity’s `onDestroy()`.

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

[Java demo activity](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/clients/android/example/src/main/java/dev/duma/android/hal/client/example/JavaDemoActivity.java) · [Android Java SDK](/sdks/java)
