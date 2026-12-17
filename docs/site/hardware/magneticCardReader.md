## Check the reader

```ts
const reader = await client.execute('magneticCardReader.getInfo', {});
console.log(reader);
```

For a passive reader, subscribe to `magneticCardReader.onSwipe`. For an on-demand read, choose a provider with the `read` feature. A successful read also emits a swipe event. Process only one of the two results to avoid duplicate transactions.
