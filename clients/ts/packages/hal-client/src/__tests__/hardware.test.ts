import { expect, it, vi } from 'vitest';
import type { IHalClient } from '@kduma-autoid/hal-client-common';
import { LightClient } from '../hardware/light.js';
import { SunmiNfcClient } from '../hardware/sunmi.nfc.js';
import { SunmiPrinterxDrawerClient } from '../hardware/sunmi.printerx.drawer.js';

it('uses the selected provider and preserves both multi-flash forms', async () => {
  const execute = vi.fn();
  const api = new LightClient({ execute } as unknown as IHalClient).withProvider('sunmi.statuslight');
  await api.multiFlash({ colors: ['green'], onMs: 1, offMs: 1 });
  await api.multiFlash({ steps: [{ color: 'green', onMs: 1, offMs: 1 }] });
  expect(execute.mock.calls.map(c => c[0])).toEqual(Array(2).fill('light.multiFlash@sunmi.statuslight'));
});

it('sends an empty object when the optional printer ID is omitted', async () => {
  const execute = vi.fn().mockResolvedValue({ result: false });
  const result = await new SunmiPrinterxDrawerClient({ execute } as unknown as IHalClient).isOpen();
  expect(result.result).toBe(false);
  expect(execute).toHaveBeenCalledWith('sunmi.printerx.drawer.isOpen', {});
});

it('forwards notifications and preserves unsubscribe', async () => {
  const unsubscribe = vi.fn();
  const on = vi.fn().mockResolvedValue(unsubscribe);
  const listener = vi.fn();
  const stop = await new SunmiNfcClient({ on } as unknown as IHalClient).onModulesChanged(listener);
  expect(on.mock.calls[0][0]).toBe('sunmi.nfc.modulesChanged');
  on.mock.calls[0][1]('sunmi.nfc.modulesChanged', { modules: [] });
  expect(listener).toHaveBeenCalledWith({ modules: [] });
  await stop();
  expect(unsubscribe).toHaveBeenCalledOnce();
});
