# JavaScript / TypeScript

Zainstaluj `@kduma-autoid/hal-client` z [rejestru HAL](/start/instalacja). Biblioteka udostępnia różne fabryki przez podścieżki pakietu.

| Import | Fabryka | Kanały |
| --- | --- | --- |
| `@kduma-autoid/hal-client/web` | `createWebHalClient` | HTTP dla tokenu i komend, WebSocket dla zdarzeń |
| `@kduma-autoid/hal-client/http` | `createHttpHalClient` | HTTP dla tokenu i komend |
| `@kduma-autoid/hal-client/ws` | `createWsHalClient` | WebSocket dla tokenu, komend i zdarzeń |

`baseUrl` wskazuje usługę, np. `http://localhost:8400`. Podaj go bez końcowego ukośnika i bez `/api` lub `/ws`. Klient sam dodaje ścieżki i zamienia schemat HTTP(S) na WS(S), gdy otwiera gniazdo. W Node.js potrzebujesz dostępnych globalnie `fetch` i `WebSocket` dla używanych kanałów.

## Klient tylko WebSocket

W wydaniu 0.0.18 klient WebSocket wymaga jawnego połączenia przed prośbą o token.

```ts
import { createWsHalClient } from '@kduma-autoid/hal-client/ws';

const client = createWsHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['barcodeScanner'],
});

try {
  await client.connect();
  await client.requestToken();
  console.log(await client.getDescribe());
} finally {
  client.dispose();
}
```

W wariancie `/web` żądanie tokenu idzie przez HTTP. Gniazdo zdarzeń otwiera pierwsze `on()` lub jawne `connect()`. Przy wariancie `/http` przejdź od razu do `requestToken()`.

[Przykład Web](/przyklady/web) · [Referencja TypeScript](/api/typescript)
