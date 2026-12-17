## Show a steady light

Use a color supported by the interface. If you need automatic release, select a provider with the `timeout` feature and include a positive `timeoutMs`.

```ts
await client.execute('light.on', { color: 'green' });
// Turn the light off when the operation completes.
await client.execute('light.off', {});
```
