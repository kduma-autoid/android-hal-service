import {
  HalConnectionError,
  HalError,
  HalTimeoutError,
  HalTransportError,
} from '@kduma-autoid/hal-client-common';
import { NATIVE_EVENT, mapNativeError } from '@kduma-autoid/hal-client-transport-native';
import { describe, expect, it, vi } from 'vitest';
import { ExpoHalBridge, toBridgeError } from '../expo-hal-bridge.js';
import { FakeNativeModule, expoRejection } from './fake-module.js';

function setup() {
  const module = new FakeNativeModule();
  const bridge = new ExpoHalBridge(module);
  return { module, bridge };
}

describe('method mapping', () => {
  it('createClient sends the options as JSON and returns the bridge id', async () => {
    const { module, bridge } = setup();
    const id = await bridge.createClient({ clientId: 'pos', commandTimeoutMs: 1000, tokenTimeoutMs: 2000 });
    expect(id).toBe('hc_1');
    expect(JSON.parse(module.callsTo('createClient')[0].args[0] as string)).toEqual({
      clientId: 'pos',
      commandTimeoutMs: 1000,
      tokenTimeoutMs: 2000,
    });
  });

  it('forwards the simple calls with their arguments', async () => {
    const { module, bridge } = setup();
    await bridge.closeClient('hc_1');
    await bridge.connect('hc_1');
    await bridge.disconnect('hc_1');
    await bridge.disconnect('hc_1', true);
    await bridge.setToken('hc_1', 'tok');
    await bridge.setToken('hc_1', null);
    await bridge.cancel('hc_1', 'r1');
    await bridge.subscribe('hc_1', ['a.*', 'b@src']);
    await bridge.unsubscribe('hc_1', ['a.*']);
    expect(await bridge.getConnectionState('hc_1')).toBe('disconnected');
    expect(await bridge.authRequirement('hc_1', 'printer.print', 'method')).toBe('none');
    const seen = module.calls.filter((c) => c.fn !== 'closeAll').map((c) => [c.fn, ...c.args]);
    expect(seen).toEqual([
      ['closeClient', 'hc_1'],
      ['connect', 'hc_1'],
      ['disconnect', 'hc_1', false],
      ['disconnect', 'hc_1', true],
      ['setToken', 'hc_1', 'tok'],
      ['setToken', 'hc_1', null],
      ['cancel', 'hc_1', 'r1'],
      ['subscribe', 'hc_1', ['a.*', 'b@src']],
      ['unsubscribe', 'hc_1', ['a.*']],
      ['getConnectionState', 'hc_1'],
      ['authRequirement', 'hc_1', 'printer.print', 'method'],
    ]);
  });

  it('requestToken: JSON request in, parsed token out (undefined fields dropped)', async () => {
    const { module, bridge } = setup();
    const result = await bridge.requestToken('hc_1', { clientId: 'pos', requestedPermissions: ['printer'] });
    expect(result).toEqual({ token: 't', permissions: ['printer'], expiresAt: 1 });
    expect(module.callsTo('requestToken')[0].args).toEqual(['hc_1', '{"clientId":"pos","requestedPermissions":["printer"]}']);
  });

  it('execute: params as JSON text (null when absent), result parsed', async () => {
    const { module, bridge } = setup();
    module.results.set('execute', '{"result":[1,2],"provider":"demo.alpha","sourceId":"app","local":true}');
    const r = await bridge.execute('hc_1', 'r1', 'demo.echo@demo.alpha', { text: 'hi', n: 1 });
    expect(r).toEqual({ result: [1, 2], provider: 'demo.alpha', sourceId: 'app', local: true });
    await bridge.execute('hc_1', 'r2', 'system.ping', undefined);
    await bridge.execute('hc_1', 'r3', 'x', null);
    await bridge.execute('hc_1', 'r4', 'x', 'str');
    const params = module.callsTo('execute').map((c) => c.args[3]);
    expect(params).toEqual(['{"text":"hi","n":1}', null, 'null', '"str"']);
  });

  it('invalid JSON from the module becomes an internal_error', async () => {
    const { module, bridge } = setup();
    module.results.set('execute', 'not json');
    await expect(bridge.execute('hc_1', 'r', 'm', null)).rejects.toMatchObject({ code: 'internal_error' });
  });
});

describe('errors', () => {
  it('toBridgeError keeps the code and strips Expo\'s decoration', () => {
    const e = toBridgeError(expoRejection('device_unavailable', 'Printer is offline')) as Error & { code: string };
    expect(e.code).toBe('device_unavailable');
    expect(e.message).toBe('Printer is offline');
  });

  it('leaves errors without a string code untouched', () => {
    const plain = new Error('boom');
    expect(toBridgeError(plain)).toBe(plain);
    expect(toBridgeError('text')).toBe('text');
  });

  it.each([
    ['unauthorized', HalError],
    ['forbidden', HalError],
    ['user_denied', HalError],
    ['cancelled', HalError],
    ['device_unavailable', HalError],
    ['invalid_params', HalError],
    ['service_unavailable', HalConnectionError],
    ['service_not_installed', HalConnectionError],
    ['not_connected', HalConnectionError],
    ['connection_failed', HalConnectionError],
    ['request_timeout', HalTimeoutError],
  ])('code %s reaches mapNativeError as the right SDK error', async (code, expectedClass) => {
    const { module, bridge } = setup();
    module.failures.set('execute', expoRejection(code, `msg ${code}`));
    const error = await bridge.execute('hc_1', 'r', 'm', null).catch((e) => mapNativeError(e));
    expect(error).toBeInstanceOf(expectedClass);
    if (expectedClass === HalError) {
      expect((error as HalError).code).toBe(code);
      expect((error as HalError).message).toBe(`msg ${code}`);
    }
  });

  it('every call rejects with the coded error, not Expo\'s wrapper', async () => {
    const { module, bridge } = setup();
    const calls: Array<[string, () => Promise<unknown>]> = [
      ['createClient', () => bridge.createClient({ clientId: 'c' })],
      ['closeClient', () => bridge.closeClient('hc_1')],
      ['connect', () => bridge.connect('hc_1')],
      ['disconnect', () => bridge.disconnect('hc_1')],
      ['getConnectionState', () => bridge.getConnectionState('hc_1')],
      ['requestToken', () => bridge.requestToken('hc_1', { clientId: 'c' })],
      ['setToken', () => bridge.setToken('hc_1', 't')],
      ['execute', () => bridge.execute('hc_1', 'r', 'm', null)],
      ['cancel', () => bridge.cancel('hc_1', 'r')],
      ['subscribe', () => bridge.subscribe('hc_1', ['x'])],
      ['unsubscribe', () => bridge.unsubscribe('hc_1', ['x'])],
      ['authRequirement', () => bridge.authRequirement('hc_1', 'x', 'event')],
    ];
    for (const [fn, run] of calls) {
      module.failures.set(fn, expoRejection('invalid_params', `bad ${fn}`, fn));
      await expect(run(), fn).rejects.toMatchObject({ code: 'invalid_params', message: `bad ${fn}` });
    }
  });

  it('a rejection without a code becomes a HalTransportError via mapNativeError', async () => {
    const { module, bridge } = setup();
    module.failures.set('connect', new Error('Cannot find native module'));
    const e = await bridge.connect('hc_1').catch((x) => mapNativeError(x));
    expect(e).toBeInstanceOf(HalTransportError);
  });
});

describe('events', () => {
  const connected = { clientId: 'hc_1', state: 'connected' };

  it('registers one native listener per event name and fans out to every JS listener', () => {
    const { module, bridge } = setup();
    const a = vi.fn();
    const b = vi.fn();
    bridge.addListener(NATIVE_EVENT.connectionState, a);
    bridge.addListener(NATIVE_EVENT.connectionState, b);
    expect(module.callsTo('addListener')).toHaveLength(1);
    module.emit(NATIVE_EVENT.connectionState, connected);
    expect(a).toHaveBeenCalledWith(connected);
    expect(b).toHaveBeenCalledWith(connected);
  });

  it('keeps event names apart and delivers payloads of any client (filtering is the session\'s job)', () => {
    const { module, bridge } = setup();
    const state = vi.fn();
    const events = vi.fn();
    bridge.addListener(NATIVE_EVENT.connectionState, state);
    bridge.addListener(NATIVE_EVENT.event, events);
    module.emit(NATIVE_EVENT.event, { clientId: 'hc_2', event: 'scan', data: { code: '1' }, source: 'demo.alpha' });
    module.emit(NATIVE_EVENT.event, { clientId: 'hc_1', event: 'scan', data: 2 });
    expect(state).not.toHaveBeenCalled();
    expect(events.mock.calls.map((c) => c[0].clientId)).toEqual(['hc_2', 'hc_1']);
    expect(events.mock.calls[0][0].data).toEqual({ code: '1' });
  });

  it('removes the native listener with the last JS listener, and re-adds it later', () => {
    const { module, bridge } = setup();
    const a = bridge.addListener(NATIVE_EVENT.authState, vi.fn());
    const b = bridge.addListener(NATIVE_EVENT.authState, vi.fn());
    a.remove();
    a.remove(); // idempotent
    expect(module.removed).toBe(0);
    b.remove();
    expect(module.removed).toBe(1);
    const c = vi.fn();
    bridge.addListener(NATIVE_EVENT.authState, c);
    expect(module.callsTo('addListener')).toHaveLength(2);
    module.emit(NATIVE_EVENT.authState, { clientId: 'hc_1', state: 'authenticated' });
    expect(c).toHaveBeenCalledTimes(1);
  });

  it('a removed listener no longer receives events', () => {
    const { module, bridge } = setup();
    const a = vi.fn();
    const b = vi.fn();
    const handle = bridge.addListener(NATIVE_EVENT.sessionInvalidated, a);
    bridge.addListener(NATIVE_EVENT.sessionInvalidated, b);
    handle.remove();
    module.emit(NATIVE_EVENT.sessionInvalidated, { clientId: 'hc_1' });
    expect(a).not.toHaveBeenCalled();
    expect(b).toHaveBeenCalledTimes(1);
  });

  it('drops malformed envelopes and survives a throwing listener', () => {
    const { module, bridge } = setup();
    const spy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const good = vi.fn();
    bridge.addListener(NATIVE_EVENT.subscriptionState, () => {
      throw new Error('listener bug');
    });
    bridge.addListener(NATIVE_EVENT.subscriptionState, good);
    module.emitRaw(NATIVE_EVENT.subscriptionState, { json: '{not json' });
    module.emitRaw(NATIVE_EVENT.subscriptionState, { nope: true });
    module.emitRaw(NATIVE_EVENT.subscriptionState, undefined);
    expect(good).not.toHaveBeenCalled();
    module.emit(NATIVE_EVENT.subscriptionState, { clientId: 'hc_1', pattern: 'p', remote: 'active' });
    expect(good).toHaveBeenCalledTimes(1);
    expect(spy).toHaveBeenCalled();
    spy.mockRestore();
  });
});

describe('reset on load', () => {
  it('calls closeAll once when the adapter is created, before any client exists', async () => {
    const { module, bridge } = setup();
    await bridge.createClient({ clientId: 'c' });
    await bridge.createClient({ clientId: 'd' });
    expect(module.calls.map((c) => c.fn)).toEqual(['closeAll', 'createClient', 'createClient']);
  });

  it('createClient waits until closeAll has finished', async () => {
    const module = new FakeNativeModule();
    let release!: () => void;
    module.closeAllGate = new Promise<void>((r) => (release = r));
    const bridge = new ExpoHalBridge(module);
    const created = bridge.createClient({ clientId: 'c' });
    await new Promise((r) => setTimeout(r, 10));
    expect(module.callsTo('createClient')).toHaveLength(0);
    release();
    await created;
    expect(module.calls.map((c) => c.fn)).toEqual(['closeAll', 'createClient']);
  });

  it('a failing closeAll does not block clients', async () => {
    const module = new FakeNativeModule();
    module.closeAllError = new Error('nope');
    const bridge = new ExpoHalBridge(module);
    await expect(bridge.createClient({ clientId: 'c' })).resolves.toBe('hc_1');
  });
});
