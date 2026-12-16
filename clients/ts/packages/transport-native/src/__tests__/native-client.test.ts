import { describe, it, expect, vi, beforeEach } from 'vitest';
import {
  HalError,
  HalConnectionError,
  HalTimeoutError,
  HalTransportError,
  isAuthError,
} from '@kduma-autoid/hal-client-common';
import type { ConnectionStateEvent, CommandMeta } from '@kduma-autoid/hal-client-common';
import { createNativeHalClient } from '../create-native-hal-client.js';
import { mapNativeError } from '../native-errors.js';
import { NativeSession } from '../native-session.js';
import { NativeEventTransport } from '../native-event-transport.js';
import { NativeCommandTransport } from '../native-command-transport.js';
import { FakeNativeBridge } from '../testing/fake-native-bridge.js';

const flush = () => new Promise((r) => setTimeout(r, 0));

describe.each(['sync', 'promise'] as const)('createNativeHalClient (listener style: %s)', (style) => {
  let bridge: FakeNativeBridge;
  beforeEach(() => {
    bridge = new FakeNativeBridge();
    bridge.listenerStyle = style;
  });

  it('creates one bridge client and tags every call with its bridge clientId (not the business one)', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'my-pos-app' });
    await client.requestToken();
    await client.execute('system.ping');

    expect(bridge.callsTo('createClient')[0].args[0]).toEqual({ clientId: 'my-pos-app' });
    const id = [...bridge.openClients][0];
    expect(id).toBe('bridge-1');
    expect(bridge.callsTo('requestToken')[0].args).toEqual([id, { clientId: 'my-pos-app' }]);
    expect(bridge.callsTo('execute')[0].args.slice(0, 1)).toEqual([id]);
    client.dispose();
  });

  it('pushes the token to the native session (once, before the first command)', async () => {
    bridge.tokenResult = { token: 'T1', permissions: ['printer'], expiresAt: Date.now() + 3_600_000 };
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const result = await client.requestToken();
    expect(result.permissions).toEqual(['printer']);
    await client.execute('printer.status');

    const calls = bridge.calls.map((c) => c.method);
    expect(calls.indexOf('setToken')).toBeGreaterThan(-1);
    expect(calls.indexOf('setToken')).toBeLessThan(calls.indexOf('execute'));
    expect(bridge.callsTo('setToken')).toHaveLength(1); // command + event transports both got it
    expect(bridge.tokens.get('bridge-1')).toBe('T1');
    client.dispose();
  });

  it('forwards serviceKey and requestedPermissions in token requests', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'KEY', requestedPermissions: ['a'] });
    await client.requestToken();
    expect(bridge.callsTo('requestToken')[0].args[1]).toEqual({
      clientId: 'app',
      serviceKey: 'KEY',
      requestedPermissions: ['a'],
    });
    client.dispose();
  });

  it('does not require a token for local routes', async () => {
    bridge.localRoutes.add('printer.print');
    const client = createNativeHalClient(bridge, { clientId: 'app' }); // no token, no service key
    await expect(client.execute('printer.print', { a: 1 })).resolves.toEqual({
      method: 'printer.print',
      params: { a: 1 },
    });
    expect(bridge.callsTo('requestToken')).toHaveLength(0);
    expect(bridge.callsTo('setToken')).toHaveLength(0);
    await expect(client.execute('system.status')).rejects.toMatchObject({ code: 'unauthorized' });
    client.dispose();
  });

  it('subscribes to local event patterns without a token', async () => {
    bridge.localRoutes.add('barcodeScanner.*');
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const off = await client.on('barcodeScanner.*', () => undefined);
    expect(bridge.subscriptions.get('bridge-1')).toEqual(new Set(['barcodeScanner.*']));
    await off();
    expect(bridge.subscriptions.get('bridge-1')?.size).toBe(0);
    client.dispose();
  });

  it('reports provider, sourceId and local through onMeta, omitting unknown fields', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    const metas: CommandMeta[] = [];
    bridge.executeHandler = () => ({ result: 1, provider: 'sunmi.printer', sourceId: 'embedded:sunmi', local: true });
    await client.execute('printer.status', {}, { onMeta: (m) => metas.push(m) });
    bridge.executeHandler = () => ({ result: 2 });
    await client.execute('printer.status', {}, { onMeta: (m) => metas.push(m) });
    expect(metas).toEqual([{ provider: 'sunmi.printer', sourceId: 'embedded:sunmi', local: true }, {}]);
    client.dispose();
  });

  it('wraps primitives and defaults params to {}', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    bridge.executeHandler = () => ({ result: 42 });
    await expect(client.execute<number>('x')).resolves.toBe(42);
    expect(bridge.callsTo('execute')[0].args[3]).toEqual({});
    client.dispose();
  });

  it('delivers events by bridge clientId only, with meta.source', async () => {
    const a = createNativeHalClient(bridge, { clientId: 'app' });
    const b = createNativeHalClient(bridge, { clientId: 'app' });
    await a.requestToken();
    await b.requestToken();
    const ha = vi.fn();
    const hb = vi.fn();
    await a.on('scanner.*', ha);
    await b.on('scanner.*', hb);

    bridge.emitEvent('bridge-1', 'scanner.onScan', { code: '1' }, 'sunmi.scanner');
    bridge.emitEvent('bridge-2', 'scanner.onScan', { code: '2' });
    bridge.emitEvent('bridge-9', 'scanner.onScan', { code: 'x' });

    expect(ha).toHaveBeenCalledTimes(1);
    expect(ha).toHaveBeenCalledWith('scanner.onScan', { code: '1' }, { source: 'sunmi.scanner' });
    expect(hb).toHaveBeenCalledTimes(1);
    expect(hb).toHaveBeenCalledWith('scanner.onScan', { code: '2' }, { source: undefined });
    a.dispose();
    b.dispose();
  });

  it('honours @source patterns and ref-counts native subscriptions', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    const h1 = vi.fn();
    const h2 = vi.fn();
    const off1 = await client.on('scanner.onScan@p.one', h1);
    const off2 = await client.on('scanner.onScan@p.one', h2);
    expect(bridge.callsTo('subscribe')).toHaveLength(1);

    bridge.emitEvent('bridge-1', 'scanner.onScan', 1, 'p.two');
    bridge.emitEvent('bridge-1', 'scanner.onScan', 2, 'p.one');
    expect(h1).toHaveBeenCalledTimes(1);

    await off1();
    expect(bridge.callsTo('unsubscribe')).toHaveLength(0);
    await off2();
    expect(bridge.callsTo('unsubscribe')[0].args).toEqual(['bridge-1', ['scanner.onScan@p.one']]);
    client.dispose();
  });

  it('dispose closes the native client and removes every listener, once', async () => {
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    const handler = vi.fn();
    await client.on('a.*', handler);
    expect(bridge.listenerCount()).toBe(5);

    client.dispose();
    client.dispose();
    await vi.waitFor(() => expect(bridge.listenerCount()).toBe(0));
    await vi.waitFor(() => expect(bridge.openClients.size).toBe(0));
    expect(bridge.callsTo('closeClient')).toHaveLength(1);
    expect(bridge.callsTo('disconnect')[0].args).toEqual(['bridge-1', true]);

    bridge.emitEvent('bridge-1', 'a.b', 1);
    expect(handler).not.toHaveBeenCalled();
  });

  it('dispose before createClient resolved still closes the session', async () => {
    let release!: () => void;
    const gate = new Promise<void>((r) => { release = r; });
    const original = bridge.createClient.bind(bridge);
    bridge.createClient = async (o) => { await gate; return original(o); };
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    client.dispose();
    release();
    await vi.waitFor(() => expect(bridge.callsTo('closeClient')).toHaveLength(1));
    expect(bridge.openClients.size).toBe(0);
    expect(bridge.listenerCount()).toBe(0);
  });
});

describe('connection state', () => {
  it('maps native states including unavailable and follows the event stream', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const events: ConnectionStateEvent[] = [];
    client.onConnectionStateChange((e) => events.push(e));
    await flush();
    expect(client.connectionState).toBe('disconnected');

    await client.connect();
    expect(client.connectionState).toBe('connected');

    bridge.emitConnectionState('bridge-1', 'reconnecting', 'error', 'binder died');
    bridge.emitConnectionState('bridge-1', 'unavailable', 'unavailable');
    expect(client.connectionState).toBe('unavailable');
    expect(events.map((e) => e.state)).toEqual(['connected', 'reconnecting', 'unavailable']);
    expect(events[1]).toMatchObject({ reason: 'error' });
    expect(events[1].error?.message).toBe('binder died');
    expect(events[2].reason).toBe('unavailable');
    client.dispose();
  });

  it('starts from the native state and connect() rejects when the service is unavailable', async () => {
    const bridge = new FakeNativeBridge();
    bridge.connectionState = 'unavailable';
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await flush();
    expect(client.connectionState).toBe('unavailable');
    await expect(client.connect()).rejects.toBeInstanceOf(HalConnectionError);
    client.dispose();
  });

  it('ignores state events of other clients', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await flush();
    bridge.emitConnectionState('other', 'connected');
    expect(client.connectionState).toBe('disconnected');
    client.dispose();
  });

  it('session invalidation does not fake a disconnect', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const states: string[] = [];
    client.onConnectionStateChange((e) => states.push(e.state));
    await client.requestToken();
    await client.connect();
    await flush();
    bridge.emitSessionInvalidated('bridge-1', 'token_revoked');
    await flush();
    expect(client.connectionState).toBe('connected');
    expect(states).toEqual(['connected']);
    client.dispose();
  });
});

describe('auth recovery', () => {
  it('a token rejected by the native side triggers renewal and the new token is pushed down', async () => {
    const bridge = new FakeNativeBridge();
    const issued = ['A', 'B'];
    bridge.requestToken = async () => ({ token: issued.shift() ?? 'C', permissions: [], expiresAt: Date.now() + 3_600_000 });
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'svc' });
    await client.requestToken();
    await flush();
    expect(client.token).toBe('A');

    bridge.emitTokenRejected('bridge-1', 'A');
    await vi.waitFor(() => expect(client.token).toBe('B'));
    await vi.waitFor(() => expect(bridge.tokens.get('bridge-1')).toBe('B'));
    client.dispose();
  });

  it('unauthorized from execute renews the token and retries once', async () => {
    const bridge = new FakeNativeBridge();
    const issued = ['A', 'B'];
    let requests = 0;
    bridge.requestToken = async () => {
      requests++;
      return { token: issued.shift() ?? 'C', permissions: [], expiresAt: Date.now() + 3_600_000 };
    };
    let first = true;
    bridge.executeHandler = () => {
      if (first) {
        first = false;
        throw { code: 'unauthorized', message: 'expired' };
      }
      return { result: 'ok' };
    };
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'svc' });
    await expect(client.execute('x')).resolves.toBe('ok');
    expect(requests).toBe(2);
    expect(client.token).toBe('B');
    client.dispose();
  });
});

describe('token invalidation of an event-only client', () => {
  it('renews the token and the native subscriptions resume without JS resubscribing', async () => {
    const bridge = new FakeNativeBridge();
    const issued = ['A', 'B'];
    bridge.requestToken = async () => ({ token: issued.shift() ?? 'C', permissions: [], expiresAt: Date.now() + 3_600_000 });
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'svc' });
    const received: unknown[] = [];
    await client.on('scanner.*', (_n, data) => received.push(data));
    bridge.emitConnectionState('bridge-1', 'connected');
    await flush();
    expect(client.token).toBe('A');
    expect(bridge.tokens.get('bridge-1')).toBe('A');
    const subscribes = bridge.callsTo('subscribe').length;

    // the service revokes the token; the bridge dropped it and says so
    bridge.emitSessionInvalidated('bridge-1', 'token_revoked');
    await vi.waitFor(() => expect(client.token).toBe('B'));
    await vi.waitFor(() => expect(bridge.tokens.get('bridge-1')).toBe('B'));
    expect(client.connectionState).toBe('connected');
    expect(bridge.callsTo('subscribe')).toHaveLength(subscribes); // owned natively, not resubscribed by JS
    expect(bridge.subscriptions.get('bridge-1')?.has('scanner.*')).toBe(true);

    bridge.emitEvent('bridge-1', 'scanner.scan', { code: '1' });
    expect(received).toEqual([{ code: '1' }]);
    client.dispose();
  });

  it('without a way to renew the auth state turns expired and the dead token is not pushed again', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    await flush();
    const pushes = bridge.callsTo('setToken').length;
    bridge.emitSessionInvalidated('bridge-1', 'token_expired');
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    bridge.emitConnectionState('bridge-1', 'connected');
    await flush();
    expect(bridge.callsTo('setToken')).toHaveLength(pushes);
    client.dispose();
  });
});

describe('cancellation', () => {
  it('abort signal cancels the request on the device and rejects with cancelled', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('slow');
    bridge.executeHandler = () => new Promise(() => undefined);
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const ctrl = new AbortController();

    const call = client.execute('slow', {}, { signal: ctrl.signal });
    await vi.waitFor(() => expect(bridge.callsTo('execute')).toHaveLength(1));
    ctrl.abort();

    await expect(call).rejects.toMatchObject({ name: 'HalError', code: 'cancelled' });
    expect(bridge.callsTo('cancel')[0].args).toEqual(['bridge-1', bridge.callsTo('execute')[0].args[1]]);
    client.dispose();
  });

  it('an already aborted signal never reaches the bridge', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('slow');
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const ctrl = new AbortController();
    ctrl.abort();
    await expect(client.execute('slow', {}, { signal: ctrl.signal })).rejects.toMatchObject({ code: 'cancelled' });
    expect(bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });

  it('uses a distinct request id per call and does not cancel completed calls', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('m');
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const ctrl = new AbortController();
    await client.execute('m', {}, { signal: ctrl.signal });
    await client.execute('m');
    ctrl.abort();
    const ids = bridge.callsTo('execute').map((c) => c.args[1]);
    expect(new Set(ids).size).toBe(2);
    expect(bridge.callsTo('cancel')).toHaveLength(0);
    client.dispose();
  });
});

describe('error mapping', () => {
  it('maps HAL codes to HalError, so auth recovery sees them', () => {
    const e = mapNativeError({ code: 'unauthorized', message: 'nope' });
    expect(e).toBeInstanceOf(HalError);
    expect(isAuthError(e)).toBe(true);
    expect((e as HalError).code).toBe('unauthorized');
    expect(mapNativeError({ code: 'user_denied', message: 'x' })).toMatchObject({ code: 'user_denied' });
    expect(mapNativeError({ code: 'device_unavailable', message: 'x' })).toBeInstanceOf(HalError);
  });

  it('maps link failures to HalConnectionError and bridge timeouts to HalTimeoutError', () => {
    for (const code of ['service_unavailable', 'service_not_installed', 'not_connected', 'binder_died']) {
      expect(mapNativeError({ code, message: 'm' })).toBeInstanceOf(HalConnectionError);
    }
    expect(mapNativeError({ code: 'request_timeout', message: 'slow' })).toBeInstanceOf(HalTimeoutError);
    // a service-reported `timeout` is a HAL error, as over HTTP/WebSocket
    expect(mapNativeError({ code: 'timeout', message: 'dev' })).toMatchObject({ name: 'HalError', code: 'timeout' });
  });

  it('keeps SDK errors, and wraps unknown shapes in HalTransportError', () => {
    const own = new HalError('x', 'y');
    expect(mapNativeError(own)).toBe(own);
    expect(mapNativeError(new Error('boom'))).toBeInstanceOf(HalTransportError);
    expect(mapNativeError('plain')).toMatchObject({ message: 'plain' });
    expect(mapNativeError(undefined)).toBeInstanceOf(HalTransportError);
    expect(mapNativeError({ code: 'x' }).message).toBe('x');
  });

  it('is applied to execute, subscribe, token and connect failures', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('m').add('e.*');
    const client = createNativeHalClient(bridge, { clientId: 'app' });

    bridge.failNext('execute', { code: 'device_busy', message: 'busy' });
    await expect(client.execute('m')).rejects.toMatchObject({ name: 'HalError', code: 'device_busy' });

    bridge.failNext('subscribe', { code: 'forbidden', message: 'no perm' });
    await expect(client.on('e.*', () => undefined)).rejects.toMatchObject({ code: 'forbidden' });

    bridge.failNext('requestToken', { code: 'user_denied', message: 'denied' });
    await expect(client.requestToken()).rejects.toMatchObject({ code: 'user_denied' });
    expect(client.authState).toBe('denied');

    bridge.failNext('connect', { code: 'service_unavailable', message: 'none' });
    await expect(client.connect()).rejects.toBeInstanceOf(HalConnectionError);
    client.dispose();
  });

  it('surfaces createClient failure on first use', async () => {
    const bridge = new FakeNativeBridge();
    bridge.failNext('createClient', { code: 'service_unavailable', message: 'no bridge' });
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await expect(client.execute('x')).rejects.toBeInstanceOf(HalConnectionError);
    client.dispose();
  });
});

describe('standalone transports share a session by reference counting', () => {
  it('closes the native client only after the last transport is disposed', async () => {
    const bridge = new FakeNativeBridge();
    const session = new NativeSession(bridge, { clientId: 'app' });
    const events = new NativeEventTransport(session);
    const commands = new NativeCommandTransport(session);

    events.dispose();
    await flush();
    expect(bridge.callsTo('closeClient')).toHaveLength(0);
    expect(bridge.listenerCount()).toBe(5);

    commands.dispose();
    commands.dispose();
    await session.closed;
    expect(bridge.callsTo('closeClient')).toHaveLength(1);
    expect(bridge.listenerCount()).toBe(0);
  });

  it('event transport works alone and reports rejected tokens', async () => {
    const bridge = new FakeNativeBridge();
    const session = new NativeSession(bridge, { clientId: 'app' });
    const events = new NativeEventTransport(session);
    const rejected = vi.fn();
    events.onTokenRejected(rejected);
    const handler = vi.fn();
    events.on('a.*', handler);
    await events.subscribe(['a.*']);
    bridge.emitEvent('bridge-1', 'a.b', 5);
    bridge.emitTokenRejected('bridge-1', 'old');
    expect(handler).toHaveBeenCalledWith('a.b', 5, { source: undefined });
    expect(rejected).toHaveBeenCalledWith('old');
    events.dispose();
  });
});
