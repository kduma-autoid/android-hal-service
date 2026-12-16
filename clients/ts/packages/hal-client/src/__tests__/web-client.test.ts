import { describe, it, expect, vi } from 'vitest';
import type { IHttpAdapter, HttpRequestOptions, HttpResponse } from '@kduma-autoid/hal-client-transport-http';
import type { IWebSocketAdapter, IWebSocketAdapterFactory } from '@kduma-autoid/hal-client-transport-ws';
import { createWebHalClient } from '../web.js';

class FakeWs implements IWebSocketAdapter {
  readyState: 'CONNECTING' | 'OPEN' | 'CLOSED' = 'CONNECTING';
  sent: Array<Record<string, unknown>> = [];
  private msg: (d: string) => void = () => undefined;
  private open: () => void = () => undefined;
  private close_: (c: number, r: string) => void = () => undefined;
  constructor(private readonly server: (f: Record<string, unknown>) => Record<string, unknown> | undefined) {}
  onOpen(h: () => void) { this.open = h; }
  onClose(h: (c: number, r: string) => void) { this.close_ = h; }
  onMessage(h: (d: string) => void) { this.msg = h; }
  onError() { /* unused */ }
  send(raw: string) {
    const f = JSON.parse(raw) as Record<string, unknown>;
    this.sent.push(f);
    const r = this.server(f);
    if (r) queueMicrotask(() => this.msg(JSON.stringify({ id: f.id, type: 'response', ...r })));
  }
  close() { this.readyState = 'CLOSED'; }
  push(frame: Record<string, unknown>) { this.msg(JSON.stringify(frame)); }
  fireClose() { this.readyState = 'CLOSED'; this.close_(1006, ''); }
  doOpen() { this.readyState = 'OPEN'; this.open(); }
}

function wsFactory(server: (f: Record<string, unknown>) => Record<string, unknown> | undefined = () => ({ result: {} }), fail = false) {
  const sockets: FakeWs[] = [];
  const factory: IWebSocketAdapterFactory = {
    create() {
      const ws = new FakeWs(server);
      sockets.push(ws);
      queueMicrotask(() => (fail ? ws.fireClose() : ws.doOpen()));
      return ws;
    },
  };
  return { factory, sockets };
}

function httpFake(tokens: string[] = ['tok-1', 'tok-2']) {
  const calls: HttpRequestOptions[] = [];
  let issued = 0;
  const adapter: IHttpAdapter = {
    async request(o): Promise<HttpResponse> {
      calls.push(o);
      const ok = (body: unknown, headers: Record<string, string> = {}) => ({
        status: 200, statusText: 'OK', headers, body: JSON.stringify(body),
      });
      if (o.url.endsWith('/api/token')) {
        return ok({ token: tokens[issued++] ?? 'tok-n', permissions: ['*'], expires_at: Date.now() + 3_600_000 });
      }
      return ok({ pong: true }, { 'x-hal-provider': 'p.one' });
    },
  };
  return { adapter, calls };
}

const base = { clientId: 'web', baseUrl: 'http://hal:8400', autoReconnect: false, heartbeatInterval: 0 };

describe('createWebHalClient', () => {
  it('HTTP-only uses the HTTP adapter and does not expose a socket or subscriptions', async () => {
    const http = httpFake();
    const ws = wsFactory();
    const client = createWebHalClient({ ...base, webTransport: 'http' }, {
      httpAdapter: http.adapter, wsAdapterFactory: ws.factory,
    });
    await client.requestToken();
    await expect(client.getHealth()).resolves.toEqual({ pong: true });
    await expect(client.on('scanner.*', vi.fn())).rejects.toThrow('No event transport');
    await expect(client.connect()).rejects.toThrow('No connection');
    expect(ws.sockets).toHaveLength(0);
    expect(http.calls).toHaveLength(2);
    client.dispose();
  });

  it('WebSocket-only uses a single socket for token, commands and subscriptions', async () => {
    const http = httpFake();
    const ws = wsFactory((f) => {
      if (f.type === 'requestToken') return { result: { token: 'ws-token', permissions: ['*'] } };
      if (f.type === 'command') return { result: { pong: true } };
      return { result: {} };
    });
    const client = createWebHalClient({ ...base, webTransport: 'ws' }, {
      httpAdapter: http.adapter, wsAdapterFactory: ws.factory,
    });
    await client.connect();
    await client.requestToken();
    await expect(client.getHealth()).resolves.toEqual({ pong: true });
    const handler = vi.fn();
    const off = await client.on('scanner.*', handler);
    expect(ws.sockets).toHaveLength(1);
    const socket = ws.sockets[0];
    expect(socket.sent.map((f) => f.type)).toEqual(['requestToken', 'authenticate', 'command', 'subscribe']);
    socket.push({ type: 'event', event: 'scanner.onScan', data: { v: 1 }, source: 'x' });
    expect(handler).toHaveBeenCalledWith('scanner.onScan', { v: 1 }, { source: 'x' });
    await off();
    expect(http.calls).toHaveLength(0);
    client.dispose();
  });

  it('rejects unknown transports from JavaScript callers', () => {
    // @ts-expect-error invalid mode is also rejected at compile time
    expect(() => createWebHalClient({ ...base, webTransport: 'tcp' })).toThrow('webTransport');
  });

  it('requests the token and runs commands over HTTP without ever opening a WebSocket', async () => {
    const http = httpFake();
    const ws = wsFactory();
    const client = createWebHalClient(base, { httpAdapter: http.adapter, wsAdapterFactory: ws.factory });

    await client.requestToken();
    let provider: string | undefined;
    const pong = await client.execute('system.ping', {}, { onMeta: (m) => { provider = m.provider; } });

    expect(pong).toEqual({ pong: true });
    expect(provider).toBe('p.one');
    expect(http.calls.map((c) => c.url)).toEqual(['http://hal:8400/api/token', 'http://hal:8400/api/execute']);
    expect(http.calls[1].headers?.Authorization).toBe('Bearer tok-1');
    expect(ws.sockets).toHaveLength(0);
    expect(client.connectionState).toBe('disconnected');
    client.dispose();
  });

  it.each([undefined, 'http+ws'] as const)('mixed mode (%s) opens a socket lazily and shares the token', async (webTransport) => {
    const http = httpFake();
    const ws = wsFactory();
    const client = createWebHalClient({ ...base, webTransport }, { httpAdapter: http.adapter, wsAdapterFactory: ws.factory });
    await client.requestToken();
    expect(ws.sockets).toHaveLength(0);

    const handler = vi.fn();
    const off = await client.on('scanner.*', handler);

    expect(ws.sockets).toHaveLength(1);
    expect(ws.sockets[0].sent.map((f) => [f.type, f.token ?? f.events])).toEqual([
      ['authenticate', 'tok-1'],
      ['subscribe', ['scanner.*']],
    ]);
    ws.sockets[0].push({ type: 'event', event: 'scanner.onScan', data: { v: 1 }, source: 'x' });
    expect(handler).toHaveBeenCalledWith('scanner.onScan', { v: 1 }, { source: 'x' });
    expect(client.connectionState).toBe('connected');

    await off();
    expect(ws.sockets[0].sent[ws.sockets[0].sent.length - 1]).toMatchObject({ type: 'unsubscribe', events: ['scanner.*'] });
    client.dispose();
  });

  it('explicit connect() opens the socket; a token requested afterwards authenticates it', async () => {
    const http = httpFake();
    const ws = wsFactory();
    const client = createWebHalClient(base, { httpAdapter: http.adapter, wsAdapterFactory: ws.factory });

    await client.connect();
    expect(ws.sockets).toHaveLength(1);
    expect(ws.sockets[0].sent).toEqual([]);

    await client.requestToken();
    await vi.waitFor(() => expect(ws.sockets[0].sent.map((f) => f.type)).toEqual(['authenticate']));
    client.dispose();
  });

  it('an unavailable WebSocket fails the subscription but never blocks HTTP commands', async () => {
    const http = httpFake();
    const ws = wsFactory(undefined, true);
    const client = createWebHalClient(base, { httpAdapter: http.adapter, wsAdapterFactory: ws.factory });
    await client.requestToken();

    await expect(client.on('a.b', () => undefined)).rejects.toThrow();
    await expect(client.execute('system.ping')).resolves.toEqual({ pong: true });
    client.dispose();
  });

  it('renews the token once when the socket rejects it, and re-authenticates both channels with the new one', async () => {
    const http = httpFake(['old', 'new']);
    const ws = wsFactory((f) =>
      f.type === 'authenticate' && f.token === 'old'
        ? { type: 'error', error: { code: 'unauthorized', message: 'expired' } }
        : { result: {} },
    );
    const client = createWebHalClient(
      { ...base, serviceKey: 'svc-key' },
      { httpAdapter: http.adapter, wsAdapterFactory: ws.factory },
    );
    await client.requestToken();

    const off = await client.on('a.b', () => undefined);
    await off();

    expect(http.calls.filter((c) => c.url.endsWith('/api/token'))).toHaveLength(2);
    expect(client.token).toBe('new');
    expect(ws.sockets[0].sent.filter((f) => f.type === 'authenticate').map((f) => f.token)).toEqual(['old', 'new']);
    await client.execute('system.ping');
    expect(http.calls[http.calls.length - 1].headers?.Authorization).toBe('Bearer new');
    client.dispose();
  });

  it('subscribing without any token fails with unauthorized', async () => {
    const http = httpFake();
    const ws = wsFactory();
    const client = createWebHalClient(base, { httpAdapter: http.adapter, wsAdapterFactory: ws.factory });
    await expect(client.on('a', () => undefined)).rejects.toMatchObject({ code: 'unauthorized' });
    expect(ws.sockets).toHaveLength(0);
    client.dispose();
  });
});
