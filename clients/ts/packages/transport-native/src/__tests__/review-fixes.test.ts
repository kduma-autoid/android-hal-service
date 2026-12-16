import { describe, it, expect, vi, afterEach } from 'vitest';
import { createNativeHalClient } from '../create-native-hal-client.js';
import { NativeSession, GUARD_GRACE_MS } from '../native-session.js';
import { NativeEventTransport } from '../native-event-transport.js';
import { NativeCommandTransport } from '../native-command-transport.js';
import { NativeConnection } from '../native-connection.js';
import { HalConnectionError } from '@kduma-autoid/hal-client-common';
import { FakeNativeBridge } from '../testing/fake-native-bridge.js';

const flush = () => new Promise((r) => setTimeout(r, 0));
afterEach(() => vi.useRealTimers());

describe('abort race (item 6)', () => {
  it('an abort while createClient is pending never reaches the device', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('printer.print');
    let release!: () => void;
    const gate = new Promise<void>((r) => { release = r; });
    const original = bridge.createClient.bind(bridge);
    bridge.createClient = async (o) => { await gate; return original(o); };
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const ctrl = new AbortController();

    const call = client.execute('printer.print', {}, { signal: ctrl.signal });
    await flush();
    ctrl.abort();
    release();

    await expect(call).rejects.toMatchObject({ code: 'cancelled' });
    expect(bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });

  it('an abort while the token is being pushed never reaches the device', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.requestToken();
    await flush();
    // next token push is slow
    let release!: () => void;
    const gate = new Promise<void>((r) => { release = r; });
    const original = bridge.setToken.bind(bridge);
    bridge.setToken = async (id, t) => { await gate; return original(id, t); };
    await client.authenticate('another-token');

    const ctrl = new AbortController();
    const call = client.execute('printer.print', {}, { signal: ctrl.signal });
    await flush();
    ctrl.abort();
    release();

    await expect(call).rejects.toMatchObject({ code: 'cancelled' });
    expect(bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });

  it('an abort after the command was sent cancels it natively', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('slow');
    bridge.executeHandler = () => new Promise(() => undefined);
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const ctrl = new AbortController();
    const call = client.execute('slow', {}, { signal: ctrl.signal });
    await vi.waitFor(() => expect(bridge.callsTo('execute')).toHaveLength(1));
    ctrl.abort();
    await expect(call).rejects.toMatchObject({ code: 'cancelled' });
    expect(bridge.callsTo('cancel')).toHaveLength(1);
    client.dispose();
  });
});

describe('token push is retried (item 7)', () => {
  it('a failed push is retried by the next command', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    bridge.failNext('setToken', { code: 'not_connected', message: 'transient' });
    await client.requestToken();
    await flush();
    expect(bridge.tokens.get('bridge-1')).toBeUndefined();

    await client.execute('system.ping');
    expect(bridge.tokens.get('bridge-1')).toBe('native-token-1');
    const calls = bridge.calls.map((c) => c.method);
    expect(calls.lastIndexOf('setToken')).toBeLessThan(calls.lastIndexOf('execute'));
    client.dispose();
  });

  it('after a session invalidation the renewed token is pushed before the next command', async () => {
    const bridge = new FakeNativeBridge();
    const issued = ['A', 'B'];
    bridge.requestToken = async () => ({ token: issued.shift() ?? 'C', permissions: [], expiresAt: Date.now() + 3_600_000 });
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'svc' });
    await client.requestToken();
    await flush();
    bridge.emitSessionInvalidated('bridge-1');

    await client.execute('system.ping');
    expect(bridge.tokens.get('bridge-1')).toBe('B');
    client.dispose();
  });

  it('subscribe re-pushes too, and a healthy push is not repeated', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    bridge.failNext('setToken', { code: 'not_connected', message: 'x' });
    await client.requestToken();
    await client.on('a.*', () => undefined);
    expect(bridge.tokens.get('bridge-1')).toBe('native-token-1');
    const pushes = bridge.callsTo('setToken').length;
    await client.execute('x');
    await client.execute('y');
    expect(bridge.callsTo('setToken')).toHaveLength(pushes);
    client.dispose();
  });
});

describe('timeouts (item 8)', () => {
  it('forwards timeout / tokenRequestTimeout to createClient', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app', timeout: 12_000, tokenRequestTimeout: 90_000 });
    await flush();
    expect(bridge.callsTo('createClient')[0].args[0]).toEqual({
      clientId: 'app',
      commandTimeoutMs: 12_000,
      tokenTimeoutMs: 90_000,
    });
    client.dispose();
    const plain = new FakeNativeBridge();
    createNativeHalClient(plain, { clientId: 'app' }).dispose();
    await flush();
    expect(plain.callsTo('createClient')[0].args[0]).toEqual({ clientId: 'app' });
  });

  it('a command the bridge never answers times out after timeout + grace, is cancelled natively and not retried', async () => {
    vi.useFakeTimers();
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('hang');
    bridge.executeHandler = () => new Promise(() => undefined);
    const client = createNativeHalClient(bridge, { clientId: 'app', timeout: 1000 });
    const call = client.execute('hang');
    const assertion = expect(call).rejects.toMatchObject({ name: 'HalTimeoutError' });
    await vi.advanceTimersByTimeAsync(1000 + GUARD_GRACE_MS - 1);
    expect(bridge.callsTo('cancel')).toHaveLength(0);
    await vi.advanceTimersByTimeAsync(2);
    await assertion;
    expect(bridge.callsTo('cancel')).toHaveLength(1);
    expect(bridge.callsTo('execute')).toHaveLength(1);
    client.dispose();
  });

  it('a token request the bridge never answers times out', async () => {
    vi.useFakeTimers();
    const bridge = new FakeNativeBridge();
    bridge.requestToken = () => new Promise(() => undefined);
    const client = createNativeHalClient(bridge, { clientId: 'app', tokenRequestTimeout: 2000 });
    const call = client.requestToken();
    const assertion = expect(call).rejects.toMatchObject({ name: 'HalTimeoutError' });
    await vi.advanceTimersByTimeAsync(2000 + GUARD_GRACE_MS + 1);
    await assertion;
    client.dispose();
  });

  it('a prompt command does not leave a pending guard timer', async () => {
    vi.useFakeTimers();
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('m');
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    const p = client.execute('m');
    await vi.advanceTimersByTimeAsync(1);
    await p;
    expect(vi.getTimerCount()).toBe(0);
    client.dispose();
  });
});

describe("hybrid subscriptions (item 10)", () => {
  it("'partial' subscribes without a token and never prompts", async () => {
    const bridge = new FakeNativeBridge();
    bridge.partialRoutes.add('barcodeScanner.*');
    const client = createNativeHalClient(bridge, { clientId: 'app' }); // no token, no key
    const off = await client.on('barcodeScanner.*', () => undefined);
    expect(bridge.subscriptions.get('bridge-1')).toEqual(new Set(['barcodeScanner.*']));
    expect(bridge.callsTo('requestToken')).toHaveLength(0);
    expect(bridge.callsTo('authRequirement')[0].args).toEqual(['bridge-1', 'barcodeScanner.*', 'event']);
    await off();
    client.dispose();
  });

  it("'partial' with a service key obtains the token in the background", async () => {
    const bridge = new FakeNativeBridge();
    bridge.partialRoutes.add('scanner.*');
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'K' });
    await client.on('scanner.*', () => undefined);
    await vi.waitFor(() => expect(bridge.callsTo('requestToken')).toHaveLength(1));
    await vi.waitFor(() => expect(bridge.tokens.get('bridge-1')).toBe('native-token-1'));
    client.dispose();
  });

  it('maps the requirement: events none/partial/required, commands none -> false, else true', async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('local.*');
    bridge.partialRoutes.add('hybrid.*');
    const session = new NativeSession(bridge, { clientId: 'app' });
    const events = new NativeEventTransport(session);
    const commands = new NativeCommandTransport(session);
    expect(await events.requiresAuth('local.*')).toBe(false);
    expect(await events.requiresAuth('hybrid.*')).toBe('partial');
    expect(await events.requiresAuth('remote.*')).toBe(true);
    // a partial answer for a command means "a token only enriches the answer": the optional kind of auth
    bridge.partialRoutes.add('cmd');
    bridge.authRequirement = async () => 'partial';
    expect(await commands.requiresAuth('cmd')).toBe('optional');
    bridge.authRequirement = async () => 'none';
    expect(await commands.requiresAuth('cmd')).toBe(false);
    events.dispose();
    commands.dispose();
  });

  it('reports the remote part state per client without failing the local part', async () => {
    const bridge = new FakeNativeBridge();
    const session = new NativeSession(bridge, { clientId: 'app' });
    const events = new NativeEventTransport(session);
    await session.ready;
    const states: unknown[] = [];
    const off = events.onSubscriptionState((s) => states.push(s));
    const handler = vi.fn();
    events.on('hybrid.*', handler);

    bridge.emitSubscriptionState('bridge-1', 'hybrid.*', 'pending');
    bridge.emitSubscriptionState('bridge-1', 'hybrid.*', 'denied', 'no permission');
    bridge.emitSubscriptionState('other', 'hybrid.*', 'active');
    bridge.emitEvent('bridge-1', 'hybrid.local', 1, 'embedded');

    expect(states).toEqual([
      { clientId: 'bridge-1', pattern: 'hybrid.*', remote: 'pending' },
      { clientId: 'bridge-1', pattern: 'hybrid.*', remote: 'denied', error: 'no permission' },
    ]);
    expect(handler).toHaveBeenCalledWith('hybrid.local', 1, { source: 'embedded' });
    off();
    bridge.emitSubscriptionState('bridge-1', 'hybrid.*', 'active');
    expect(states).toHaveLength(2);
    events.dispose();
  });

  it('a dispose removes the new listener too (5 listeners total)', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await flush();
    expect(bridge.listenerCount('halSubscriptionState')).toBe(1);
    expect(bridge.listenerCount()).toBe(5);
    client.dispose();
    await vi.waitFor(() => expect(bridge.listenerCount()).toBe(0));
  });
});

describe('native token acceptance', () => {
  it('halAuthState authenticated clears the renewal marker: accepted renewed token gets one more renewal', async () => {
    const bridge = new FakeNativeBridge();
    let n = 0;
    bridge.requestToken = async () => ({ token: `n${++n}`, permissions: [], expiresAt: Date.now() + 3_600_000 });
    const client = createNativeHalClient(bridge, { clientId: 'app', serviceKey: 'K' });
    await client.requestToken();
    await flush();
    bridge.emitTokenRejected('bridge-1', 'n1');
    await vi.waitFor(() => expect(client.token).toBe('n2'));
    bridge.emitTokenAccepted('bridge-1', 'n2');
    bridge.emitTokenRejected('bridge-1', 'n2');
    await vi.waitFor(() => expect(client.token).toBe('n3'));

    // n3 is rejected right away, never accepted: stop
    bridge.emitTokenRejected('bridge-1', 'n3');
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    expect(n).toBe(3);
    client.dispose();
  });
});

describe('guard timeout never lets a stalled call reach the device (review)', () => {
  it('a setToken that stalls past the guard: the caller times out and execute is never called', async () => {
    vi.useFakeTimers();
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('printer.print');
    const client = createNativeHalClient(bridge, { clientId: 'app', timeout: 1000 });
    await client.requestToken();
    await vi.advanceTimersByTimeAsync(0);
    let release!: () => void;
    const gate = new Promise<void>((r) => { release = r; });
    const original = bridge.setToken.bind(bridge);
    bridge.setToken = async (id, t) => { await gate; return original(id, t); };
    await client.authenticate('another-token');

    const call = client.execute('printer.print', {});
    const outcome = expect(call).rejects.toMatchObject({ name: 'HalTimeoutError' });
    await vi.advanceTimersByTimeAsync(1000 + GUARD_GRACE_MS + 10);
    await outcome;
    release();
    await vi.advanceTimersByTimeAsync(10);
    expect(bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });
});

describe('permanent disconnect then connect (review)', () => {
  it('connect() works again and a second disconnect(true) is honoured', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    await client.connect();
    client.disconnect(true);
    await flush();
    expect(bridge.callsTo('disconnect')).toHaveLength(1);
    expect(bridge.openClients.has('bridge-1')).toBe(true); // transports keep the session alive

    await client.connect();
    expect(client.connectionState).toBe('connected');
    client.disconnect(true);
    await flush();
    expect(bridge.callsTo('disconnect')).toHaveLength(2);
    expect(bridge.callsTo('disconnect')[1].args).toEqual(['bridge-1', true]);
    client.dispose();
  });

  it('a connect() right behind disconnect(true) is not undone by the late release', async () => {
    const bridge = new FakeNativeBridge();
    const client = createNativeHalClient(bridge, { clientId: 'app' });
    client.disconnect(true);
    await client.connect();
    await flush();
    client.dispose();
    await flush();
    expect(bridge.openClients.size).toBe(0); // released exactly once, at dispose
  });

  it('connect() on a standalone connection whose session was closed by disconnect(true) rejects clearly', async () => {
    const bridge = new FakeNativeBridge();
    const session = new NativeSession(bridge, { clientId: 'app' });
    const connection = new NativeConnection(session);
    await connection.connect();
    connection.disconnect(true);
    await flush();
    await expect(connection.connect()).rejects.toBeInstanceOf(HalConnectionError);
  });
});
