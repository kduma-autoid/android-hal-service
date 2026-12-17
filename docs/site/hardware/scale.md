## Read the latest weight

Use the latest reading for a single measurement. Subscribe to `scale.onWeight` to track changes and `scale.onStatus` to detect a disconnected scale.

```ts
const weight = await client.execute('scale.getWeight', {});
console.log(weight);
```

A reading contains `grams`, `value`, `unit`, `status`, and `stable`. Use `grams` to compare readings in the same unit. When accepting a measurement, check the `stable` flag. `getWeight` may return `unavailable` before the first reading or after the scale stops reporting data.
