# Scales

The `scale` interface provides the latest reading and events for changes. The provider depends on the attached device. For example, `dymo.m10` supports the Dymo M10. The token requires the `scale` permission.

| API | Purpose |
| --- | --- |
| `scale.getInfo` | Scale name, connection state, and the latest reading if available |
| `scale.getWeight` | Latest reading while the scale is reporting data |
| `scale.onWeight` | New reading after a change in weight, stability, or status |
| `scale.onStatus` | Status change, including a transition to `offline` |

```ts
const weight = await client.execute('scale.getWeight', {});
console.log(weight);
```

A reading contains `grams`, `value`, `unit`, `status`, and `stable`. Use `grams` to compare readings in the same unit. When accepting a measurement, check the `stable` flag. `getWeight` may return `unavailable` before the first reading or after the scale stops reporting data.
