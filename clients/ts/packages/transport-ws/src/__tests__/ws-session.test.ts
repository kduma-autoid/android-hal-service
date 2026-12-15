import { describe, it, expect, vi } from 'vitest';
import { HalError } from '@kduma-autoid/hal-client-common';
import { WsConnection } from '../ws-connection.js';
import { WsSession } from '../ws-session.js';
import { WsEventTransport } from '../ws-event-transport.js';
import { WsCommandTransport } from '../ws-command-transport.js';
import { MockWsAdapter, MockWsAdapterFactory, sentMessages } from './mock-ws.js';

type Frame = Record<string, unknown>;

/** A scripted server: opens sockets on creation and answers frames via `respond`. */
function setup(respond: (frame: Frame, adapter: MockWsAdapter) => Frame | undefined = () => ({ result: {} })) {
  const factory = new MockWsAdapterFactory();
  const create = factory.create.bind(factory);
  factory.create = (url: string) => {
    const adapter = create(url) as MockWsAdapter;
    adapter.send.mockImplementation((raw: string) => {
      const frame = JSON.parse(raw) as Frame;
      const reply = respond(frame, adapter);
      if (reply) queueMicrotask(() => adapter.simulateMessage(JSON.stringify({ id: frame.id, type: 'response', ...reply })));
    });
    queueMicrotask(() => adapter.simulateOpen());
    return adapter;
  };
  const connection = new WsConnection({
    url: 'ws://x/ws',
    wsAdapterFactory: factory,
    autoReconnect: false,
    heartbeatInterval: 1e9,
    watchBrowserEvents: false,
  });
  return { factory, connection };
}

const types = (a: MockWsAdapter) => sentMessages(a).map((m) => m.type);
const unauthorized = { type: 'error', error: { code: 'unauthorized', message: 'bad token' } };

describe('WsSession', () => {
  it('authenticates a new socket with the current token', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    session.setToken('t1');
    expect(session.authStatus).toBe('unauthenticated');

    await connection.connect();

    expect(sentMessages(factory.latest)).toEqual([expect.objectContaining({ type: 'authenticate', token: 't1' })]);
    expect(session.authStatus).toBe('authenticated');
  });

  it('does not send anything without a token', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    await connection.connect();
    expect(factory.latest.send).not.toHaveBeenCalled();
    expect(session.authStatus).toBe('unauthenticated');
  });

  it('authenticates the live socket when the token is set after connecting, and on change', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    await connection.connect();

    session.setToken('t1');
    expect(session.authStatus).toBe('authenticating');
    await session.whenAuthenticated();
    session.setToken('t2');
    await vi.waitFor(() => expect(sentMessages(factory.latest).filter((m) => m.type === 'authenticate')).toHaveLength(2));

    expect(sentMessages(factory.latest).map((m) => m.token)).toEqual(['t1', 't2']);
    expect(session.authStatus).toBe('authenticated');
  });

  it('does not re-authenticate for an unchanged token that is already authenticated', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    session.setToken('t1');
    await connection.connect();
    session.setToken('t1');
    await Promise.resolve();
    expect(types(factory.latest)).toEqual(['authenticate']);
  });

  it('re-authenticates after a reconnect and reports the status in between', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    const statuses: string[] = [];
    session.onAuthStatusChange((s) => statuses.push(s));
    session.setToken('t1');
    await connection.connect();

    connection.disconnect();
    expect(session.authStatus).toBe('unauthenticated');
    await connection.connect();

    expect(factory.adapters).toHaveLength(2);
    expect(types(factory.adapters[1])).toEqual(['authenticate']);
    expect(session.authStatus).toBe('authenticated');
    expect(statuses).toEqual(['authenticating', 'authenticated', 'unauthenticated', 'authenticating', 'authenticated']);
  });

  it('reports a rejected token and rejects whenAuthenticated with unauthorized', async () => {
    const { connection } = setup((f) => (f.type === 'authenticate' ? unauthorized : { result: {} }));
    const session = new WsSession(connection);
    const rejected = vi.fn();
    session.onTokenRejected(rejected);
    session.setToken('stale');

    await connection.connect();

    expect(rejected).toHaveBeenCalledWith('stale');
    expect(session.authStatus).toBe('rejected');
    await expect(session.whenAuthenticated()).rejects.toMatchObject({ code: 'unauthorized' });
  });

  it('a new token after a rejection authenticates again', async () => {
    const { connection } = setup((f) => (f.type === 'authenticate' && f.token === 'stale' ? unauthorized : { result: {} }));
    const session = new WsSession(connection);
    session.setToken('stale');
    await connection.connect();
    expect(session.authStatus).toBe('rejected');

    session.setToken('fresh');
    await session.whenAuthenticated();
    expect(session.authStatus).toBe('authenticated');
  });

  it('whenAuthenticated rejects without a token and when not connected (no autoConnect)', async () => {
    const { connection } = setup();
    const session = new WsSession(connection);
    await expect(session.whenAuthenticated()).rejects.toMatchObject({ code: 'unauthorized' });
    session.setToken('t');
    await expect(session.whenAuthenticated()).rejects.toThrow('Not connected');
  });

  it('whenAuthenticated opens the socket with autoConnect', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection, undefined, { autoConnect: true });
    session.setToken('t');
    await session.whenAuthenticated();
    expect(factory.adapters).toHaveLength(1);
    expect(session.authStatus).toBe('authenticated');
  });

  it('whenAuthenticated times out when the server never answers authenticate', async () => {
    vi.useFakeTimers();
    try {
      const { connection } = setup((f) => (f.type === 'authenticate' ? undefined : { result: {} }));
      const session = new WsSession(connection, undefined, { autoConnect: true, authTimeout: 1000 });
      session.setToken('t');
      const pending = session.whenAuthenticated();
      const assertion = expect(pending).rejects.toMatchObject({ name: 'HalTimeoutError' });
      await vi.advanceTimersByTimeAsync(1500);
      await assertion;
    } finally {
      vi.useRealTimers();
    }
  });

  it('is reference counted: disposed when the last user releases it', () => {
    const { connection } = setup();
    const session = new WsSession(connection);
    session.setToken('t');
    session.acquire();
    session.acquire();
    session.release();
    expect(session.getToken()).toBe('t');
    session.release();
    expect(session.getToken()).toBeNull();
  });
});

describe('WsEventTransport on a WsSession (no command transport)', () => {
  it('subscribe waits for the session to authenticate, then subscribes', async () => {
    let answerAuth: (() => void) | undefined;
    const { factory, connection } = setup((f, a) => {
      if (f.type === 'authenticate') {
        answerAuth = () => a.simulateMessage(JSON.stringify({ id: f.id, type: 'response', result: {} }));
        return undefined;
      }
      return { result: {} };
    });
    const session = new WsSession(connection, undefined, { autoConnect: true });
    const events = new WsEventTransport(session);
    events.setToken('t1');

    let done = false;
    const sub = events.subscribe(['a.*']).then(() => { done = true; });
    await vi.waitFor(() => expect(answerAuth).toBeDefined());
    expect(done).toBe(false);
    expect(types(factory.latest)).toEqual(['authenticate']);

    answerAuth!();
    await sub;
    expect(types(factory.latest)).toEqual(['authenticate', 'subscribe']);
  });

  it('re-authenticates and re-subscribes after a reconnect, delivers events', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection, undefined, { autoConnect: true });
    const events = new WsEventTransport(session);
    events.setToken('t1');
    const handler = vi.fn();
    events.on('a.*', handler);
    await events.subscribe(['a.*']);

    connection.disconnect();
    await connection.connect();
    expect(types(factory.adapters[1])).toEqual(['authenticate', 'subscribe']);

    factory.latest.simulateMessage(JSON.stringify({ type: 'event', event: 'a.b', data: 1, source: 'p' }));
    expect(handler).toHaveBeenCalledWith('a.b', 1, { source: 'p' });
  });

  it('subscribe fails with unauthorized when the token is rejected, and reports it', async () => {
    const { connection } = setup((f) => (f.type === 'authenticate' ? unauthorized : { result: {} }));
    const session = new WsSession(connection, undefined, { autoConnect: true });
    const events = new WsEventTransport(session);
    const rejected = vi.fn();
    events.onTokenRejected(rejected);
    events.setToken('stale');

    await expect(events.subscribe(['a'])).rejects.toBeInstanceOf(HalError);
    expect(rejected).toHaveBeenCalledWith('stale');
  });

  it('declares that it requires auth only in session mode; legacy connection mode does not', () => {
    const { connection } = setup();
    expect(new WsEventTransport(new WsSession(connection)).requiresAuth()).toBe(true);
    expect(new WsEventTransport(connection).requiresAuth()).toBe(false);
  });

  it('unsubscribe while disconnected just forgets the subscription', async () => {
    const { connection } = setup();
    const events = new WsEventTransport(new WsSession(connection));
    await expect(events.unsubscribe(['a'])).resolves.toBeUndefined();
  });
});

describe('shared WsSession', () => {
  it('command and event transports share one authenticate; token set on both', async () => {
    const { factory, connection } = setup();
    const session = new WsSession(connection);
    const cmd = new WsCommandTransport(session);
    const evt = new WsEventTransport(session);
    cmd.setToken('t');
    evt.setToken('t');
    await connection.connect();
    expect(types(factory.latest)).toEqual(['authenticate']);
    expect(cmd.getToken()).toBe('t');

    const rejected = vi.fn();
    cmd.onTokenRejected(rejected);
    session.setToken('t2');
    evt.dispose();
    expect(session.getToken()).toBe('t2');
    cmd.dispose();
    expect(session.getToken()).toBeNull();
  });
});

describe('WsSession regressions', () => {
  /** A hand-driven connection: the test runs the session hook itself, once per "socket". */
  function fakeConnection() {
    let hook: ((send: (m: Record<string, unknown>) => Promise<unknown>) => Promise<void>) | null = null;
    const connection = {
      socketGeneration: 1,
      connectionState: 'connected',
      addSessionHook: vi.fn((h: typeof hook) => {
        hook = h;
        return () => undefined;
      }),
      onConnectionStateChange: vi.fn(() => () => undefined),
      restoreSession: vi.fn().mockResolvedValue(undefined),
      send: vi.fn(),
    };
    return { connection: connection as unknown as WsConnection, raw: connection, runHook: (send: (m: Record<string, unknown>) => Promise<unknown>) => hook!(send as never) };
  }

  it('ignores the late outcome of a superseded socket (no status overwrite, no rejection report)', async () => {
    const { connection, raw, runHook } = fakeConnection();
    const session = new WsSession(connection);
    const rejected = vi.fn();
    session.onTokenRejected(rejected);
    session.setToken('t');

    // socket 1: authenticate stays unanswered
    let answerOld!: (v: unknown) => void;
    const oldRun = runHook(() => new Promise((r) => { answerOld = r; }));
    // socket 2 supersedes it and authenticates fine
    raw.socketGeneration = 2;
    await runHook(async () => ({ type: 'response', result: {} }));
    expect(session.authStatus).toBe('authenticated');

    // the old socket's answer arrives late: unauthorized
    answerOld({ type: 'error', error: { code: 'unauthorized', message: 'late' } });
    await expect(oldRun).rejects.toBeInstanceOf(HalError);

    expect(session.authStatus).toBe('authenticated');
    expect(rejected).not.toHaveBeenCalled();
  });

  it('a timed-out whenAuthenticated leaves no status listener behind', async () => {
    vi.useFakeTimers();
    try {
      const { connection } = fakeConnection();
      const session = new WsSession(connection, undefined, { authTimeout: 1000 });
      session.setToken('t');
      const pending = session.whenAuthenticated();
      const assertion = expect(pending).rejects.toMatchObject({ name: 'HalTimeoutError' });
      await vi.advanceTimersByTimeAsync(1500);
      await assertion;
      expect((session as unknown as { statusHandlers: unknown[] }).statusHandlers).toHaveLength(0);
      expect((session as unknown as { settleWaiters: Set<unknown> }).settleWaiters.size).toBe(0);
    } finally {
      vi.useRealTimers();
    }
  });

  it('dispose rejects pending waits and removes their listeners', async () => {
    const { connection } = fakeConnection();
    const session = new WsSession(connection, undefined, { authTimeout: 60_000 });
    session.setToken('t');
    const pending = session.whenAuthenticated();
    await Promise.resolve();
    session.dispose();
    await expect(pending).rejects.toThrow('disposed');
    expect((session as unknown as { statusHandlers: unknown[] }).statusHandlers).toHaveLength(0);
  });
});

describe('WsSession token acceptance', () => {
  it('reports the token when authenticate succeeds (also via the event transport), not when rejected', async () => {
    const { connection } = setup((f) => (f.type === 'authenticate' && f.token === 'bad' ? unauthorized : { result: {} }));
    const session = new WsSession(connection);
    const evt = new WsEventTransport(session);
    const accepted = vi.fn();
    evt.onTokenAccepted(accepted);
    const sessionAccepted = vi.fn();
    session.onTokenAccepted(sessionAccepted);

    session.setToken('bad');
    await connection.connect();
    expect(accepted).not.toHaveBeenCalled();

    session.setToken('good');
    await session.whenAuthenticated();
    expect(accepted).toHaveBeenCalledWith('good');
    expect(sessionAccepted).toHaveBeenCalledWith('good');
  });
});
