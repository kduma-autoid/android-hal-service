# Capacitor example

After [installing and syncing the HAL plugin](/sdks/capacitor), call `loadCatalog()` from a user action such as a Connect button. Call `client.dispose()` when you finish using the client.

```ts
import { createCapacitorHalClient } from '@kduma-autoid/hal-client-capacitor';

const client = createCapacitorHalClient({
  clientId: 'my-pos',
  baseUrl: 'http://localhost:8400',
  requestedPermissions: ['printer'],
});

async function loadCatalog() {
  await client.requestToken();
  return client.getDescribe();
}
```

[Complete Capacitor example](https://github.com/kduma-autoid/android-hal-service/tree/v__HAL_VERSION__/clients/ts/examples/capacitor) · [Printing example](/hardware/interfaces/printer#printer-printescpos)
