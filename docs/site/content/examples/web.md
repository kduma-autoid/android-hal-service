# Web example

Open the [web demo](https://hal.duma.dev/) and enter a HAL Service address that your browser can reach. You can browse the catalog and subscribe to events.

After [installing the package](/getting-started/installation), call this function from your app’s Connect button. Call the returned cleanup function when the user disconnects or the view closes.

```ts
import { createWebHalClient } from '@kduma-autoid/hal-client/web';

export async function listenForScans(baseUrl: string): Promise<() => Promise<void>> {
  const client = createWebHalClient({
    baseUrl,
    clientId: 'my-pos',
    requestedPermissions: ['barcodeScanner'],
  });
  try {
    await client.requestToken();
    const unsubscribe = await client.on('barcodeScanner.onScan', (_, data) => {
      console.log(data);
    });
    return async () => {
      try {
        await unsubscribe();
      } finally {
        client.dispose();
      }
    };
  } catch (error) {
    client.dispose();
    throw error;
  }
}
```

[Demo source](https://github.com/kduma-autoid/android-hal-service/tree/v__HAL_VERSION__/clients/ts/example)
