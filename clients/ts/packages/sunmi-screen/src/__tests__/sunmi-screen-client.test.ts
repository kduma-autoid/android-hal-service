import { describe, it, expect, vi, beforeEach } from 'vitest';
import type { IHalClient } from '@kduma-autoid/hal-client-common';
import { SunmiScreenClient } from '../sunmi-screen-client.js';

function createMockClient(): IHalClient {
  const unsub = vi.fn().mockResolvedValue(undefined);
  return {
    execute: vi.fn().mockResolvedValue({ status: 'ok' }),
    on: vi.fn().mockResolvedValue(unsub),
  };
}

const SCREENS = {
  screens: [
    {
      sn: 'MS02P43R40005',
      model: 'NP511',
      nickname: 'Customer display 1',
      display: { widthPx: 1280, heightPx: 800, sizeInch: 10.1 },
      hasNfc: true,
      firmware: { app: '1.4.13', fw: '1.4.13', hw: '1.0', resource: '1.1.1', uboot: '1.2.9' },
      settings: { screenEnabled: true, touchEnabled: true, brightness: 100 },
    },
  ],
};

describe('SunmiScreenClient', () => {
  let mockClient: IHalClient;
  let client: SunmiScreenClient;

  beforeEach(() => {
    mockClient = createMockClient();
    client = new SunmiScreenClient(mockClient);
  });

  it('getScreens calls sunmi.screen.getScreens and returns the list', async () => {
    (mockClient.execute as ReturnType<typeof vi.fn>).mockResolvedValue(SCREENS);

    const result = await client.getScreens();

    expect(mockClient.execute).toHaveBeenCalledWith('sunmi.screen.getScreens', {});
    expect(result).toEqual(SCREENS);
  });

  it.each([
    ['setScreenEnabled', 'sunmi.screen.setScreenEnabled', { sn: 'SCR-001', enabled: false }],
    ['setTouchEnabled', 'sunmi.screen.setTouchEnabled', { sn: 'SCR-001', enabled: true }],
  ] as const)('%s sends sn and enabled', async (name, method, params) => {
    await client[name](params.sn, params.enabled);
    expect(mockClient.execute).toHaveBeenCalledWith(method, params);
  });

  it('setBrightness sends sn and brightness', async () => {
    await client.setBrightness('SCR-001', 42);
    expect(mockClient.execute).toHaveBeenCalledWith('sunmi.screen.setBrightness', { sn: 'SCR-001', brightness: 42 });
  });

  it('setNickname sends sn and nickname', async () => {
    await client.setNickname('SCR-001', 'Till 1');
    expect(mockClient.execute).toHaveBeenCalledWith('sunmi.screen.setNickname', { sn: 'SCR-001', nickname: 'Till 1' });
  });

  it('propagates executor errors', async () => {
    (mockClient.execute as ReturnType<typeof vi.fn>).mockRejectedValue(new Error('bad_request'));

    await expect(client.getScreens()).rejects.toThrow('bad_request');
    await expect(client.setScreenEnabled('SCR-001', true)).rejects.toThrow('bad_request');
    await expect(client.setTouchEnabled('SCR-001', true)).rejects.toThrow('bad_request');
    await expect(client.setBrightness('SCR-001', 50)).rejects.toThrow('bad_request');
    await expect(client.setNickname('SCR-001', 'x')).rejects.toThrow('bad_request');
  });

  describe('onScreensChanged', () => {
    it('subscribes to sunmi.screen.screensChanged and passes the list', async () => {
      let captured: (eventName: string, data: unknown) => void = () => {};
      (mockClient.on as ReturnType<typeof vi.fn>).mockImplementation(async (_event, handler) => {
        captured = handler;
        return async () => {};
      });

      const handler = vi.fn();
      await client.onScreensChanged(handler);

      expect(mockClient.on).toHaveBeenCalledWith('sunmi.screen.screensChanged', expect.any(Function));
      captured('sunmi.screen.screensChanged', SCREENS);
      expect(handler).toHaveBeenCalledWith(SCREENS);
    });

    it('returns the unsubscribe function', async () => {
      const unsub = vi.fn().mockResolvedValue(undefined);
      (mockClient.on as ReturnType<typeof vi.fn>).mockResolvedValue(unsub);

      expect(await client.onScreensChanged(() => {})).toBe(unsub);
    });
  });
});
