import { HalClient } from '@kduma-autoid/hal-client';
import { HalError } from '@kduma-autoid/hal-client-common';
import { FakeNativeBridge } from '@kduma-autoid/hal-client-transport-native/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FakeNativeModule } from './fake-module.js';

// `expo` is the app's runtime; here Platform.OS and the native module registry are scripted.
const expo = vi.hoisted(() => ({
  Platform: { OS: 'android' as string },
  modules: new Map<string, unknown>(),
}));
vi.mock('expo', () => ({
  Platform: expo.Platform,
  requireNativeModule: (name: string) => {
    if (!expo.modules.has(name)) throw new Error(`Cannot find native module '${name}'`);
    return expo.modules.get(name);
  },
}));

import { createExpoHalClient } from '../create-expo-hal-client.js';
import { HalNativeModuleMissingError, HalNotSupportedError } from '../errors.js';
import { resetSharedExpoHalBridge } from '../expo-hal-bridge.js';

beforeEach(() => {
  expo.Platform.OS = 'android';
  expo.modules.clear();
  resetSharedExpoHalBridge();
});

describe('platform selection', () => {
  it('android: builds a native client over the HalClient module and resets the native side once', async () => {
    const module = new FakeNativeModule();
    expo.modules.set('HalClient', module);
    const a = createExpoHalClient({ clientId: 'pos' });
    const b = createExpoHalClient({ clientId: 'pos2' });
    expect(a).toBeInstanceOf(HalClient);
    expect(b).toBeInstanceOf(HalClient);
    expect(module.callsTo('closeAll')).toHaveLength(1); // one bridge per JS context
    await a.connect();
    // Every JS client owns one native session, created right away.
    const created = module.callsTo('createClient').map((c) => JSON.parse(c.args[0] as string).clientId);
    expect(created).toEqual(['pos', 'pos2']);
    expect(module.calls[0].fn).toBe('closeAll'); // reset precedes every client
    a.dispose();
    b.dispose();
  });

  it('android: executes through the module and honours local routes without a token', async () => {
    const module = new FakeNativeModule();
    expo.modules.set('HalClient', module);
    module.results.set('execute', '{"result":{"echo":"hi"},"provider":"demo.alpha","local":true}');
    const client = createExpoHalClient({ clientId: 'pos', webTransport: 'ws' });
    const onMeta = vi.fn();
    const result = await client.execute('demo.echo', { text: 'hi' }, { onMeta });
    expect(result).toEqual({ echo: 'hi' });
    expect(module.callsTo('authRequirement')[0].args.slice(1)).toEqual(['demo.echo', 'method']);
    expect(module.callsTo('requestToken')).toHaveLength(0); // authRequirement 'none' -> no token
    expect(onMeta).toHaveBeenCalledWith(expect.objectContaining({ provider: 'demo.alpha' }));
    client.dispose();
  });

  it('android: an injected bridge wins over the module', () => {
    const bridge = new FakeNativeBridge();
    const client = createExpoHalClient({ clientId: 'pos' }, { bridge });
    expect(client).toBeInstanceOf(HalClient);
    client.dispose();
  });

  it('android without the native module (Expo Go) explains the dev-build requirement', () => {
    expect(() => createExpoHalClient({ clientId: 'pos' })).toThrow(HalNativeModuleMissingError);
    try {
      createExpoHalClient({ clientId: 'pos' });
    } catch (e) {
      expect((e as HalError).code).toBe('native_module_missing');
      expect((e as Error).message).toMatch(/development build/);
    }
  });

  it('web: forwards HTTP-only mode without opening an event channel', async () => {
    const client = createExpoHalClient({ clientId: 'pos', webTransport: 'http' }, { platform: 'web' });
    await expect(client.on('scanner.*', vi.fn())).rejects.toThrow('No event transport');
    client.dispose();
  });

  it('web: builds the HTTP/WebSocket client and never touches the native module', () => {
    expo.Platform.OS = 'web';
    const client = createExpoHalClient({ clientId: 'pos', baseUrl: 'http://localhost:8400' });
    expect(client).toBeInstanceOf(HalClient);
    expect(client.connectionState).toBe('disconnected');
    client.dispose();
  });

  it.each(['ios', 'windows', 'macos'])('%s: HalNotSupportedError', (os) => {
    expo.Platform.OS = os;
    expect(() => createExpoHalClient({ clientId: 'pos' })).toThrow(HalNotSupportedError);
    try {
      createExpoHalClient({ clientId: 'pos' });
    } catch (e) {
      expect(e).toBeInstanceOf(HalError);
      expect((e as HalError).code).toBe('not_supported');
      expect((e as HalNotSupportedError).platform).toBe(os);
    }
  });

  it('the platform override beats Platform.OS', () => {
    const client = createExpoHalClient({ clientId: 'pos' }, { platform: 'web' });
    expect(client).toBeInstanceOf(HalClient);
    client.dispose();
  });
});
