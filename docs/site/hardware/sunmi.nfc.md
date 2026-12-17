## Select an NFC module

Read the list before selecting a module. Listen for changes when the user connects an accessory or rotates the display.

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
