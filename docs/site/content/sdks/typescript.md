# JavaScript / TypeScript

Install `@kduma-autoid/hal-client` from the [HAL registry](/getting-started/installation). The package exposes a factory for each transport combination.

| Import | Factory | Transport |
| --- | --- | --- |
| `@kduma-autoid/hal-client/web` | `createWebHalClient` | HTTP for tokens and commands, WebSocket for events |
| `@kduma-autoid/hal-client/http` | `createHttpHalClient` | HTTP for tokens and commands |
| `@kduma-autoid/hal-client/ws` | `createWsHalClient` | WebSocket for tokens, commands, and events |

Set `baseUrl` to the service address, such as `http://localhost:8400`. Omit the trailing slash and the `/api` or `/ws` suffix. The client adds the endpoint paths and maps HTTP(S) to WS(S) when it opens a socket. In Node.js, the transports you use require global `fetch` or `WebSocket` APIs.

## WebSocket-only client

In __HAL_VERSION__, connect the WebSocket-only client before requesting a token.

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

The `/web` factory requests tokens over HTTP and opens the event socket on the first `on()` subscription or an explicit `connect()` call. With `/http`, start with `requestToken()`.

[Web example](/examples/web) · [TypeScript reference](/api/typescript)
