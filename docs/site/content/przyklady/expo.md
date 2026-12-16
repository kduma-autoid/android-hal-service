# Przykład Expo

Po [zbudowaniu aplikacji z pluginem Expo](/sdks/expo) utwórz poniższy klient na czas życia ekranu lub aplikacji. Obsłuż dialog zgody pod przyciskiem „Połącz”, a na końcu wywołaj `client.dispose()`.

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

[Pełna aplikacja Expo](https://github.com/kduma-autoid/android-hal-service/tree/v0.0.18/clients/ts/examples/expo) · [Przykład wydruku](/sprzet/drukarki#printer-printescpos)
