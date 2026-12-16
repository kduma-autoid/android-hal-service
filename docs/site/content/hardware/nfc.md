# NFC

The `sunmi.nfc` plugin discovers NFC modules on compatible Sunmi devices, selects the active reader, and configures the on-screen watermark. Check the catalog for plugin availability. The token requires the `sunmi.nfc` permission.

```ts
const modules = await client.execute('sunmi.nfc.getModules', {});
console.log(modules);

const stop = await client.on('sunmi.nfc.modulesChanged', (_, snapshot) => {
  console.log(snapshot);
});
// When you finish listening
await stop();
```

`getModules` and `modulesChanged` return a full snapshot, including the selected reader. If the device reports the built-in antenna location, `location.rect` uses display pixels for the current rotation. If the location is missing, check `locationUnavailableReason`.

`sunmi.nfc.switchModule` takes an `sn` from the module list. `sunmi.nfc.setWatermarkAlpha` accepts an `alpha` value from 0 through 100.

[Sunmi NFC contract (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/sunmi-nfc.md)
