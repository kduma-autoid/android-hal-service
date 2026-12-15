import { describe, it, expect, vi } from 'vitest';
import type {
  IAuthTransport,
  ICommandTransport,
  IEventTransport,
  TokenResult,
} from '@kduma-autoid/hal-client-common';
import { InMemoryTokenStore } from '@kduma-autoid/hal-client-common';
import { HalClient } from '../hal-client.js';
import { TokenManager } from '../token-manager.js';

function counterAuth() {
  let n = 0;
  const auth: IAuthTransport = {
    requestToken: vi.fn(async (): Promise<TokenResult> => ({
      token: `tok-${++n}`,
      permissions: [],
      expiresAt: Date.now() + 3_600_000,
    })),
  };
  return auth;
}

function commandTransport(extra: Partial<ICommandTransport> = {}) {
  let rejected: (t: string) => void = () => undefined;
  const t: ICommandTransport = {
    setToken: vi.fn(),
    getToken: vi.fn().mockReturnValue(null),
    execute: vi.fn().mockResolvedValue('ok'),
    onTokenRejected: (h) => {
      rejected = h;
      return () => undefined;
    },
    dispose: vi.fn(),
    ...extra,
  };
  return { t, reject: (tok: string) => rejected(tok) };
}

describe('WS rejection loop (item 3)', () => {
  it('renews once after a rejection and stops when the renewed (distinct) token is rejected too', async () => {
    const auth = counterAuth();
    const cmd = commandTransport();
    const onExpired = vi.fn();
    const client = new HalClient({ clientId: 'c', serviceKey: 'k', onTokenExpired: onExpired })
      .useAuthTransport(auth)
      .useCommandTransport(cmd.t);
    await client.requestToken(); // tok-1

    cmd.reject('tok-1');
    await vi.waitFor(() => expect(client.token).toBe('tok-2'));
    expect(auth.requestToken).toHaveBeenCalledTimes(2);

    cmd.reject('tok-2'); // the service rejects the renewed token as well
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    cmd.reject('tok-2');
    await new Promise((r) => setTimeout(r, 20));

    expect(auth.requestToken).toHaveBeenCalledTimes(2); // no third token
    expect(onExpired).toHaveBeenCalledTimes(1);
    client.dispose();
  });

  it('an explicit requestToken() afterwards makes automatic renewal available again', async () => {
    const auth = counterAuth();
    const cmd = commandTransport();
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useCommandTransport(cmd.t);
    await client.requestToken();
    cmd.reject('tok-1');
    await vi.waitFor(() => expect(client.token).toBe('tok-2'));
    cmd.reject('tok-2');
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    await client.requestToken(); // tok-3
    expect(client.authState).toBe('authenticated');
    cmd.reject('tok-3');
    await vi.waitFor(() => expect(client.token).toBe('tok-4'));
    client.dispose();
  });
});

describe('dispose during renewal (item 4)', () => {
  it('drops the late completion: no store write, no propagation, no timer, no expiry callback', async () => {
    let finish!: (r: TokenResult) => void;
    const auth: IAuthTransport = {
      requestToken: vi.fn(() => new Promise<TokenResult>((r) => { finish = r; })),
    };
    const store = new InMemoryTokenStore();
    const cmd = commandTransport();
    const manager = new TokenManager(store, auth, cmd.t, undefined, { serviceKey: 'k', clientId: 'c' });
    const setTimeoutSpy = vi.spyOn(globalThis, 'setTimeout');

    const pending = manager.requestToken();
    manager.dispose();
    setTimeoutSpy.mockClear();
    finish({ token: 'late', permissions: [], expiresAt: Date.now() + 3_600_000 });
    await expect(pending).rejects.toMatchObject({ code: 'cancelled' });

    expect(store.getToken()).toBeNull();
    expect(cmd.t.setToken).not.toHaveBeenCalled();
    expect(setTimeoutSpy).not.toHaveBeenCalled();
    setTimeoutSpy.mockRestore();
  });

  it('a failing renewal after dispose does not call onTokenExpired', async () => {
    let fail!: (e: Error) => void;
    const auth: IAuthTransport = { requestToken: vi.fn(() => new Promise<TokenResult>((_, r) => { fail = r; })) };
    const onExpired = vi.fn();
    const manager = new TokenManager(new InMemoryTokenStore(), auth, undefined, undefined, { serviceKey: 'k', onTokenExpired: onExpired });
    const call = manager.ensureValidToken();
    manager.dispose();
    fail(new Error('net'));
    await expect(call).rejects.toThrow('net');
    expect(onExpired).not.toHaveBeenCalled();
    expect(manager.authState).toBe('refreshing');
  });
});

describe('abort during auth awaits (item 5)', () => {
  it('does not reach the transport when aborted while requiresAuth is pending', async () => {
    let answer!: (v: boolean) => void;
    const cmd = commandTransport({ requiresAuth: () => new Promise<boolean>((r) => { answer = r; }) });
    const client = new HalClient({ clientId: 'c' }).useCommandTransport(cmd.t);
    const ctrl = new AbortController();
    const call = client.execute('m', {}, { signal: ctrl.signal });
    ctrl.abort();
    answer(false);
    await expect(call).rejects.toMatchObject({ code: 'cancelled' });
    expect(cmd.t.execute).not.toHaveBeenCalled();
  });

  it('does not reach the transport when aborted during token renewal', async () => {
    let finish!: (r: TokenResult) => void;
    const auth: IAuthTransport = { requestToken: vi.fn(() => new Promise<TokenResult>((r) => { finish = r; })) };
    const cmd = commandTransport();
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useCommandTransport(cmd.t);
    const ctrl = new AbortController();
    const call = client.execute('m', {}, { signal: ctrl.signal });
    await vi.waitFor(() => expect(auth.requestToken).toHaveBeenCalled());
    ctrl.abort();
    finish({ token: 't', permissions: [], expiresAt: Date.now() + 3_600_000 });
    await expect(call).rejects.toMatchObject({ code: 'cancelled' });
    expect(cmd.t.execute).not.toHaveBeenCalled();
  });

  it('rejects immediately when already aborted', async () => {
    const cmd = commandTransport();
    const client = new HalClient({ clientId: 'c' }).useCommandTransport(cmd.t);
    const ctrl = new AbortController();
    ctrl.abort();
    await expect(client.execute('m', {}, { signal: ctrl.signal })).rejects.toMatchObject({ code: 'cancelled' });
  });

  it('does not retry after a renewal when aborted meanwhile', async () => {
    const auth = counterAuth();
    const ctrl = new AbortController();
    const cmd = commandTransport({
      execute: vi.fn(async () => {
        ctrl.abort();
        throw Object.assign(new Error('x'), { name: 'HalError', code: 'unauthorized' });
      }) as never,
    });
    // use a real HalError so isAuthError matches
    const { HalError } = await import('@kduma-autoid/hal-client-common');
    (cmd.t.execute as ReturnType<typeof vi.fn>).mockImplementation(async () => {
      ctrl.abort();
      throw new HalError('unauthorized', 'x');
    });
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useCommandTransport(cmd.t);
    await expect(client.execute('m', {}, { signal: ctrl.signal })).rejects.toMatchObject({ code: 'cancelled' });
    expect(cmd.t.execute).toHaveBeenCalledTimes(1);
  });
});

describe("hybrid subscriptions: requiresAuth 'partial' (item 10)", () => {
  function eventTransport(requirement: boolean | 'partial') {
    const t: IEventTransport = {
      setToken: vi.fn(),
      getToken: vi.fn().mockReturnValue(null),
      requiresAuth: vi.fn().mockResolvedValue(requirement),
      subscribe: vi.fn().mockResolvedValue(undefined),
      unsubscribe: vi.fn().mockResolvedValue(undefined),
      on: vi.fn().mockReturnValue(() => undefined),
      off: vi.fn(),
      dispose: vi.fn(),
    };
    return t;
  }

  it('subscribes immediately and fetches a token in the background when a service key allows it', async () => {
    const auth = counterAuth();
    const evt = eventTransport('partial');
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useEventTransport(evt);
    await client.on('scanner.*', () => undefined);
    expect(evt.subscribe).toHaveBeenCalledWith(['scanner.*']);
    await vi.waitFor(() => expect(auth.requestToken).toHaveBeenCalledTimes(1));
    await vi.waitFor(() => expect(evt.setToken).toHaveBeenCalledWith('tok-1'));
    client.dispose();
  });

  it('never opens a consent dialog: without a key (even with a transport) no token is requested', async () => {
    const auth = counterAuth();
    const evt = eventTransport('partial');
    const client = new HalClient({ clientId: 'c' }).useAuthTransport(auth).useEventTransport(evt);
    await expect(client.on('scanner.*', () => undefined)).resolves.toBeTypeOf('function');
    await new Promise((r) => setTimeout(r, 10));
    expect(auth.requestToken).not.toHaveBeenCalled();
    expect(client.authState).toBe('unauthenticated');
    client.dispose();
  });

  it('does not prompt even with autoRequestToken (that only governs renewal after rejection)', async () => {
    const auth = counterAuth();
    const evt = eventTransport('partial');
    const client = new HalClient({ clientId: 'c', autoRequestToken: true }).useAuthTransport(auth).useEventTransport(evt);
    await client.on('x', () => undefined);
    await new Promise((r) => setTimeout(r, 10));
    expect(auth.requestToken).not.toHaveBeenCalled();
    client.dispose();
  });

  it("'true' still requires the token first, 'false' skips it", async () => {
    const client = new HalClient({ clientId: 'c' }).useEventTransport(eventTransport(true));
    await expect(client.on('x', () => undefined)).rejects.toMatchObject({ code: 'unauthorized' });
    const local = new HalClient({ clientId: 'c' }).useEventTransport(eventTransport(false));
    await expect(local.on('x', () => undefined)).resolves.toBeTypeOf('function');
  });
});

describe('accepted renewal tokens earn a later renewal (item 3 follow-up)', () => {
  it('renewed token accepted by a command, later revoked: exactly one more renewal', async () => {
    const auth = counterAuth();
    const cmd = commandTransport();
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useCommandTransport(cmd.t);
    await client.requestToken(); // tok-1
    cmd.reject('tok-1');
    await vi.waitFor(() => expect(client.token).toBe('tok-2'));

    await client.execute('m'); // the service accepts tok-2
    cmd.reject('tok-2'); // hours later: revoked
    await vi.waitFor(() => expect(client.token).toBe('tok-3'));
    expect(auth.requestToken).toHaveBeenCalledTimes(3);

    cmd.reject('tok-3'); // rejected right away: stop
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    expect(auth.requestToken).toHaveBeenCalledTimes(3);
    client.dispose();
  });

  it('renewed token accepted on the event channel (e.g. WS authenticate) clears the marker too', async () => {
    const auth = counterAuth();
    let accepted: (t: string) => void = () => undefined;
    let rejected: (t: string) => void = () => undefined;
    const evt: IEventTransport = {
      setToken: vi.fn(),
      getToken: vi.fn().mockReturnValue(null),
      subscribe: vi.fn().mockResolvedValue(undefined),
      unsubscribe: vi.fn().mockResolvedValue(undefined),
      on: vi.fn().mockReturnValue(() => undefined),
      off: vi.fn(),
      onTokenAccepted: (h) => { accepted = h; return () => undefined; },
      onTokenRejected: (h) => { rejected = h; return () => undefined; },
      dispose: vi.fn(),
    };
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useEventTransport(evt);
    await client.requestToken();
    rejected('tok-1');
    await vi.waitFor(() => expect(client.token).toBe('tok-2'));
    accepted('tok-2');
    rejected('tok-2');
    await vi.waitFor(() => expect(client.token).toBe('tok-3'));
    client.dispose();
  });

  it('a renewed token that was never accepted stays guarded (as before)', async () => {
    const auth = counterAuth();
    const cmd = commandTransport();
    const client = new HalClient({ clientId: 'c', serviceKey: 'k' }).useAuthTransport(auth).useCommandTransport(cmd.t);
    await client.requestToken();
    cmd.reject('tok-1');
    await vi.waitFor(() => expect(client.token).toBe('tok-2'));
    cmd.reject('tok-2');
    await vi.waitFor(() => expect(client.authState).toBe('expired'));
    expect(auth.requestToken).toHaveBeenCalledTimes(2);
    client.dispose();
  });
});
