# Pierwsza komenda

Wywołaj `system.describe`, aby odczytać komendy, zdarzenia i interfejsy dostępne na konkretnym urządzeniu. Każdy poniższy przykład prosi o uprawnienia `printer` i `barcodeScanner`. Zaakceptuj prośbę na urządzeniu, jeśli wyświetli się dialog.

Poniższe fragmenty konfigurują klienta, którego użyjesz też w przykładach [skanowania](/start/zdarzenie) i [drukowania](/sprzet/drukarki). W Kotlinie uruchom wywołania w korutynie, a w Javie użyj callbacków. `context` to kontekst Androida, np. kontekst aplikacji.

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
# Wymaga jq.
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
{"id":"2","type":"authenticate","token":"<token od serwera>"}
{"id":"3","type":"command","method":"system.describe","params":{}}
```

:::

Dla surowego WebSocket połącz się z `ws://localhost:8400/ws` i wysyłaj ramki po kolei, czekając na odpowiedź do każdego `id`. Token znajdziesz w `result.token` odpowiedzi na `requestToken`. Zależnie od urządzenia i konfiguracji katalog może zawierać różne pluginy i providery.

Na końcu cyklu życia zamknij klienta przez `dispose()` w TypeScript lub `close()` na Androidzie. Zobacz też [autoryzację](/poradniki/autoryzacja).
