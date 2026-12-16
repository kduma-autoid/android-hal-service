# Przykład Capacitor

Po [zainstalowaniu i zsynchronizowaniu pluginu HAL](/sdks/capacitor) przypisz `loadCatalog` do akcji użytkownika. Wywołaj `client.dispose()` po zakończeniu korzystania z klienta.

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

[Pełna aplikacja Capacitor](https://github.com/kduma-autoid/android-hal-service/tree/v0.0.18/clients/ts/examples/capacitor) · [Przykład wydruku](/sprzet/drukarki#printer-printescpos)
