import { describe, expect, it, vi } from 'vitest';
import { HalClient } from '@kduma-autoid/hal-client';
import { HalConnectionError, HalError } from '@kduma-autoid/hal-client-common';
import { createCapacitorHalClient } from '../factory.js';
import { HalNotSupportedError } from '../errors.js';
import { capacitorRejection, FakeCapacitorPlugin } from './helpers/fake-plugin.js';

describe('createCapacitorHalClient: platform selection', () => {
  it('android: native bridge over the plugin, one native session per client, disposed with it', async () => {
    const plugin = new FakeCapacitorPlugin();
    plugin.bridge.localRoutes.add('demo.alpha.ping');
    const client = createCapacitorHalClient({ clientId: 'pos', timeout: 4000, webTransport: 'ws' }, { platform: 'android', plugin });
    expect(client).toBeInstanceOf(HalClient);

    // A local route needs no token: no requestToken happens, the call goes straight through the plugin.
    const result = await client.execute('demo.alpha.ping', { n: 1 });
    expect(result).toEqual({ method: 'demo.alpha.ping', params: { n: 1 } });
    expect(plugin.calls.map((c) => c.method)).toContain('closeAll');
    expect(plugin.calls.find((c) => c.method === 'createClient')?.options).toMatchObject({ clientId: 'pos', commandTimeoutMs: 4000 });
    expect(plugin.bridge.openClients.size).toBe(1);

    client.dispose();
    await vi.waitFor(() => expect(plugin.bridge.openClients.size).toBe(0));
  });

  it('android: token request goes through the plugin and JS pushes the token down', async () => {
    const plugin = new FakeCapacitorPlugin();
    const client = createCapacitorHalClient(
      { clientId: 'pos', requestedPermissions: ['printer'] },
      { platform: 'android', plugin },
    );
    await client.requestToken();
    await client.execute('printer.status');
    const request = plugin.calls.find((c) => c.method === 'requestToken')?.options as { request: unknown };
    expect(request.request).toMatchObject({ clientId: 'pos', requestedPermissions: ['printer'] });
    expect([...plugin.bridge.tokens.values()]).toEqual(['native-token-1']);
    client.dispose();
  });

  it('android: Capacitor rejection codes become SDK errors', async () => {
    const plugin = new FakeCapacitorPlugin();
    plugin.failNext('createClient', capacitorRejection('plugin missing', 'UNIMPLEMENTED'));
    const client = createCapacitorHalClient({ clientId: 'pos' }, { platform: 'android', plugin });
    await expect(client.execute('demo.alpha.ping')).rejects.toBeInstanceOf(HalConnectionError);
    client.dispose();
  });

  it('web: forwards HTTP-only mode without opening an event channel', async () => {
    const client = createCapacitorHalClient({ clientId: 'pos', webTransport: 'http' }, { platform: 'web' });
    await expect(client.on('scanner.*', vi.fn())).rejects.toThrow('No event transport');
    client.dispose();
  });

  it('web: HTTP/WebSocket client, the plugin is never touched', async () => {
    const plugin = new FakeCapacitorPlugin();
    const fetched: string[] = [];
    const client = createCapacitorHalClient(
      { clientId: 'pos', baseUrl: 'http://hal.test:8400', autoRequestToken: false },
      {
        platform: 'web',
        plugin,
        web: {
          httpAdapter: {
            async request(url: string) {
              fetched.push(url);
              return { status: 200, headers: {}, body: JSON.stringify({ result: 'pong' }) };
            },
          } as never,
        },
      },
    );
    expect(client).toBeInstanceOf(HalClient);
    expect(plugin.calls).toEqual([]);
    client.dispose();
  });

  it.each(['ios', 'electron', ''])("'%s': a clear error at creation", (platform) => {
    const plugin = new FakeCapacitorPlugin();
    let caught: unknown;
    try {
      createCapacitorHalClient({ clientId: 'pos' }, { platform, plugin });
    } catch (e) {
      caught = e;
    }
    expect(caught).toBeInstanceOf(HalNotSupportedError);
    expect(caught).toBeInstanceOf(HalError);
    expect(caught).toMatchObject({ code: 'not_supported', platform, name: 'HalNotSupportedError' });
    expect((caught as Error).message).toContain(`'${platform}'`);
    expect((caught as Error).message).toContain('Android');
    expect(plugin.calls).toEqual([]);
  });

  it('uses Capacitor.getPlatform() when no override is given (web in node)', () => {
    const client = createCapacitorHalClient({ clientId: 'pos', baseUrl: 'http://hal.test:8400' });
    expect(client).toBeInstanceOf(HalClient);
    client.dispose();
  });
});
