import { describe, expect, it } from 'vitest';
import { HalConnectionError, HalError, HalTimeoutError } from '@kduma-autoid/hal-client-common';
import { mapNativeError } from '@kduma-autoid/hal-client-transport-native';
import { createCapacitorBridge, normalizeCapacitorError } from '../bridge.js';
import { capacitorRejection, FakeCapacitorPlugin } from './helpers/fake-plugin.js';

function setup() {
  const plugin = new FakeCapacitorPlugin();
  const bridge = createCapacitorBridge(plugin);
  return { plugin, bridge };
}

const methodCalls = (p: FakeCapacitorPlugin) => p.calls.filter((c) => c.method !== 'addListener').map((c) => c.method);

describe('createCapacitorBridge: method mapping', () => {
  it('closes stale native clients exactly once, before the first call', async () => {
    const plugin = new FakeCapacitorPlugin();
    const stale = await plugin.bridge.createClient({ clientId: 'old-js-context' });
    plugin.calls.length = 0;

    const a = createCapacitorBridge(plugin);
    const b = createCapacitorBridge(plugin); // a second bridge in the same JS context must not reset again
    const id = await a.createClient({ clientId: 'pos' });
    await b.connect(id);

    expect(methodCalls(plugin)).toEqual(['closeAll', 'createClient', 'connect']);
    expect(plugin.bridge.openClients.has(stale)).toBe(false);
    expect(plugin.bridge.openClients.has(id)).toBe(true);
  });

  it('a fresh plugin object (new JS context) is reset again', async () => {
    const first = setup();
    await first.bridge.ready;
    const second = setup();
    await second.bridge.ready;
    expect(methodCalls(first.plugin)).toEqual(['closeAll']);
    expect(methodCalls(second.plugin)).toEqual(['closeAll']);
  });

  it('a failed closeAll rejects the call and is retried by the next one', async () => {
    const { plugin, bridge } = setup();
    plugin.failNext('closeAll', capacitorRejection('boom', 'internal_error'));
    await expect(bridge.createClient({ clientId: 'pos' })).rejects.toMatchObject({ code: 'internal_error', message: 'boom' });
    await expect(bridge.ready).rejects.toBeDefined();
    const id = await bridge.createClient({ clientId: 'pos' });
    expect(id).toBe('bridge-1');
    expect(methodCalls(plugin)).toEqual(['closeAll', 'closeAll', 'createClient']);
  });

  it('unwraps createClient, getConnectionState and authRequirement results', async () => {
    const { plugin, bridge } = setup();
    plugin.bridge.localRoutes.add('demo.alpha.ping');
    plugin.bridge.partialRoutes.add('demo.*');
    plugin.bridge.connectionState = 'reconnecting';
    const id = await bridge.createClient({ clientId: 'pos', commandTimeoutMs: 5000, tokenTimeoutMs: 90000 });
    expect(plugin.calls.find((c) => c.method === 'createClient')?.options).toEqual({
      clientId: 'pos',
      commandTimeoutMs: 5000,
      tokenTimeoutMs: 90000,
    });
    expect(await bridge.getConnectionState(id)).toBe('reconnecting');
    expect(await bridge.authRequirement(id, 'demo.alpha.ping', 'method')).toBe('none');
    expect(await bridge.authRequirement(id, 'demo.*', 'event')).toBe('partial');
    expect(await bridge.authRequirement(id, 'printer.print', 'method')).toBe('required');
  });

  it('passes ids and arguments in the plugin option shapes', async () => {
    const { plugin, bridge } = setup();
    const id = await bridge.createClient({ clientId: 'pos' });
    plugin.calls.length = 0;

    await bridge.connect(id);
    await bridge.disconnect(id);
    await bridge.disconnect(id, true);
    const token = await bridge.requestToken(id, { clientId: 'pos', requestedPermissions: ['printer'] });
    await bridge.setToken(id, token.token);
    await bridge.setToken(id, null);
    await bridge.subscribe(id, ['a.*', 'b']);
    await bridge.unsubscribe(id, ['b']);
    await bridge.cancel(id, 'r1');
    await bridge.closeClient(id);

    expect(plugin.calls).toEqual([
      { method: 'connect', options: { clientId: id } },
      { method: 'disconnect', options: { clientId: id } },
      { method: 'disconnect', options: { clientId: id, permanent: true } },
      { method: 'requestToken', options: { clientId: id, request: { clientId: 'pos', requestedPermissions: ['printer'] } } },
      { method: 'setToken', options: { clientId: id, token: 'native-token-1' } },
      { method: 'setToken', options: { clientId: id, token: null } },
      { method: 'subscribe', options: { clientId: id, patterns: ['a.*', 'b'] } },
      { method: 'unsubscribe', options: { clientId: id, patterns: ['b'] } },
      { method: 'cancel', options: { clientId: id, requestId: 'r1' } },
      { method: 'closeClient', options: { clientId: id } },
    ]);
    expect(token).toMatchObject({ permissions: ['*'] });
  });

  it('serialises execute parameters as JSON text and omits them when undefined', async () => {
    const { plugin, bridge } = setup();
    const id = await bridge.createClient({ clientId: 'pos' });
    plugin.calls.length = 0;

    const withParams = await bridge.execute(id, 'r1', 'printer.print', { text: 'x', n: [1, null], flag: false });
    await bridge.execute(id, 'r2', 'system.status', undefined);
    await bridge.execute(id, 'r3', 'echo', null);
    await bridge.execute(id, 'r4', 'echo', 0);

    expect(plugin.calls.map((c) => c.options)).toEqual([
      { clientId: id, requestId: 'r1', method: 'printer.print', paramsJson: '{"text":"x","n":[1,null],"flag":false}' },
      { clientId: id, requestId: 'r2', method: 'system.status' },
      { clientId: id, requestId: 'r3', method: 'echo', paramsJson: 'null' },
      { clientId: id, requestId: 'r4', method: 'echo', paramsJson: '0' },
    ]);
    expect(withParams).toEqual({ result: { method: 'printer.print', params: { text: 'x', n: [1, null], flag: false } } });
  });

  it('rejects createClient when the plugin returns no id', async () => {
    const { plugin, bridge } = setup();
    plugin.createClient = () => Promise.resolve({} as { clientId: string });
    await expect(bridge.createClient({ clientId: 'pos' })).rejects.toMatchObject({ code: 'internal_error' });
  });
});

describe('createCapacitorBridge: listeners', () => {
  it('returns removable handles and delivers payloads by contract event name', async () => {
    const { plugin, bridge } = setup();
    const events: unknown[] = [];
    const states: unknown[] = [];
    const h1 = await bridge.addListener('halEvent', (p) => events.push(p));
    const h2 = await bridge.addListener('halConnectionState', (p) => states.push(p));

    plugin.bridge.emitEvent('hc_1', 'demo.alpha.ping', { n: 1 }, 'demo.alpha');
    plugin.bridge.emitConnectionState('hc_1', 'connected');
    expect(events).toEqual([{ clientId: 'hc_1', event: 'demo.alpha.ping', data: { n: 1 }, source: 'demo.alpha' }]);
    expect(states).toEqual([{ clientId: 'hc_1', state: 'connected' }]);

    await h1.remove();
    plugin.bridge.emitEvent('hc_1', 'x', 1);
    plugin.bridge.emitConnectionState('hc_1', 'disconnected');
    expect(events).toHaveLength(1);
    expect(states).toHaveLength(2);
    await h2.remove();
    expect(plugin.bridge.listenerCount()).toBe(0);
  });

  it('does not wait for the reset before adding listeners (Session registers them before createClient)', async () => {
    const plugin = new FakeCapacitorPlugin();
    let release!: () => void;
    plugin.closeAll = () => new Promise<void>((r) => (release = r));
    const bridge = createCapacitorBridge(plugin);
    await bridge.addListener('halEvent', () => undefined);
    expect(plugin.bridge.listenerCount('halEvent')).toBe(1);
    release();
    await bridge.ready;
  });
});

describe('error codes', () => {
  it('passes bridge codes through so mapNativeError builds the SDK error classes', async () => {
    const { plugin, bridge } = setup();
    const id = await bridge.createClient({ clientId: 'pos' });
    const cases: [string, new (...a: never[]) => Error][] = [
      ['service_unavailable', HalConnectionError],
      ['service_not_installed', HalConnectionError],
      ['not_connected', HalConnectionError],
      ['request_timeout', HalTimeoutError],
      ['unauthorized', HalError],
      ['user_denied', HalError],
      ['cancelled', HalError],
      ['invalid_params', HalError],
    ];
    for (const [code, cls] of cases) {
      plugin.failNext('connect', capacitorRejection(`native says ${code}`, code));
      const caught = await bridge.connect(id).catch((e: unknown) => e);
      expect(caught, code).toMatchObject({ code, message: `native says ${code}` });
      const mapped = mapNativeError(caught);
      expect(mapped, code).toBeInstanceOf(cls);
      if (mapped instanceof HalError) expect(mapped.code).toBe(code);
    }
  });

  it("maps Capacitor's own UNIMPLEMENTED/UNAVAILABLE to a link failure", async () => {
    const { plugin, bridge } = setup();
    plugin.failNext('createClient', capacitorRejection('"HalClient.createClient()" is not implemented on android', 'UNIMPLEMENTED'));
    const caught = await bridge.createClient({ clientId: 'pos' }).catch((e: unknown) => e);
    expect(caught).toMatchObject({ code: 'connection_failed' });
    expect(mapNativeError(caught)).toBeInstanceOf(HalConnectionError);
    expect(mapNativeError(caught).message).toContain('not implemented');

    plugin.failNext('createClient', capacitorRejection('no web', 'UNAVAILABLE'));
    expect(mapNativeError(await bridge.createClient({ clientId: 'pos' }).catch((e: unknown) => e))).toBeInstanceOf(HalConnectionError);
  });

  it('leaves rejections without a code to mapNativeError (-> HalTransportError)', () => {
    const e = new Error('plain');
    expect(normalizeCapacitorError(e)).toBe(e);
    expect(normalizeCapacitorError('text')).toBe('text');
    expect(normalizeCapacitorError({ code: '', message: 'x' })).toEqual({ code: '', message: 'x' });
    expect(mapNativeError(normalizeCapacitorError(e)).name).toBe('HalTransportError');
  });

  it('uses the code as message when Capacitor gave none', () => {
    const mapped = normalizeCapacitorError({ code: 'UNAVAILABLE' }) as Error & { code: string };
    expect(mapped.code).toBe('connection_failed');
    expect(mapped.message).toBe('connection_failed');
  });
});
