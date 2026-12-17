# Expo example

After [building the app with the Expo plugin](/sdks/expo), create a client that lives as long as the screen or app that owns it. Call `loadCatalog()` from a Connect button so the user can grant consent. Call `client.dispose()` when you finish using the client.

```ts
import { createExpoHalClient } from '@kduma-autoid/hal-client-expo';

const client = createExpoHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['printer'],
});

async function loadCatalog() {
  await client.requestToken();
  return client.getDescribe();
}
```

[Complete Expo example](https://github.com/kduma-autoid/android-hal-service/tree/v__HAL_VERSION__/clients/ts/examples/expo) · [Printing example](/hardware/interfaces/printer#printer-printescpos)
