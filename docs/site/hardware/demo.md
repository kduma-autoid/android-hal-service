## Try routing without a device

When both providers are enabled, compare their responses to the same payload. The suffix selects a provider for one call.

```ts
const params = { text: 'Hello' };
console.log(await client.execute('demo.echo@demo.alpha', params)); // { result: 'HELLO' }
console.log(await client.execute('demo.echo@demo.beta', params));  // { result: 'olleH' }
```
