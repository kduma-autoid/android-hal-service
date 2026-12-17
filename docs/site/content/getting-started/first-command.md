# First command

Call `system.describe` to discover the commands, events, and interfaces available on a device. Each example requests the `printer` and `barcodeScanner` permissions. Approve the request on the Android device if prompted.

You can reuse this client in the [scanning](/getting-started/first-event) and [printing](/hardware/interfaces/printer) examples. Run the Kotlin calls in a coroutine and use callbacks in Java. `context` is an Android context, such as the application context.

::: code-group

```ts [TypeScript]
import { createWebHalClient } from '@kduma-autoid/hal-client/web';

const client = createWebHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['printer', 'barcodeScanner'],
});

await client.requestToken();
const catalog = await client.getDescribe();
console.log(catalog.interfaces);
```

```ts [Expo]
import { createExpoHalClient } from '@kduma-autoid/hal-client-expo';

const client = createExpoHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['printer', 'barcodeScanner'],
});

await client.requestToken();
console.log((await client.getDescribe()).interfaces);
```

```ts [Capacitor]
import { createCapacitorHalClient } from '@kduma-autoid/hal-client-capacitor';

const client = createCapacitorHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['printer', 'barcodeScanner'],
});

await client.requestToken();
console.log((await client.getDescribe()).interfaces);
```

```kotlin [Kotlin]
import dev.duma.android.hal.client.HalClient

val client = HalClient.builder(context)
    .clientId("my-pos")
    .requestedPermissions("printer", "barcodeScanner")
    .build()

client.requestToken()
println(client.getDescribe().body)
```

```java [Java]
import dev.duma.android.hal.client.HalClient;

HalClient client = HalClient.builder(context)
    .clientId("my-pos")
    .requestedPermissions("printer", "barcodeScanner")
    .build();

client.requestTokenAsync(
    token -> client.getDescribeAsync(
        result -> System.out.println(result.getBody()),
        error -> System.err.println(error.getMessage())
    ),
    error -> System.err.println(error.getMessage())
);
```

```sh [HTTP]
# Requires jq.
BASE_URL=http://localhost:8400
TOKEN=$(curl --fail-with-body -sS "$BASE_URL/api/token" \
  -H 'Content-Type: application/json' \
  -d '{"clientId":"my-pos","requestedPermissions":["printer","barcodeScanner"]}' \
  | jq -er '.token')

curl --fail-with-body "$BASE_URL/api/describe" \
  -H "Authorization: Bearer $TOKEN"
```

```jsonl [WebSocket]
{"id":"1","type":"requestToken","clientId":"my-pos","requestedPermissions":["printer","barcodeScanner"]}
{"id":"2","type":"authenticate","token":"<token returned by the server>"}
{"id":"3","type":"command","method":"system.describe","params":{}}
```

:::

For a direct WebSocket connection, connect to `ws://localhost:8400/ws` and send the frames in order, waiting for each matching `id` before you continue. Read the token from `result.token` in the response to `requestToken`. The catalog varies with the device and its configured plugins and providers.

When you finish using the client, call `dispose()` in TypeScript or `close()` on Android. See [Authentication](/guides/authentication) for token lifecycle details.
