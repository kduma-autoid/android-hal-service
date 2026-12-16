# Przykład Web

Uruchom [demo webowe](https://hal.duma.dev/) i wskaż adres HAL Service osiągalny z przeglądarki. Demo pozwala przejrzeć katalog i zasubskrybować zdarzenia.

We własnej aplikacji po [instalacji pakietu](/start/instalacja) uruchom funkcję pod przyciskiem „Połącz”. Zwróconą funkcję sprzątającą wywołaj przy rozłączeniu lub usunięciu widoku.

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

[Źródło dema](https://github.com/kduma-autoid/android-hal-service/tree/v0.0.18/clients/ts/example)
