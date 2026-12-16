import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { isOfflineStatus } from '@kduma-autoid/hal-client-common';
import type { DescribeResponse, StatusResponse } from '@kduma-autoid/hal-client-common';
import { createNativeHalClient } from '../create-native-hal-client.js';
import { NativeCommandTransport } from '../native-command-transport.js';
import { NativeSession } from '../native-session.js';
import { FakeNativeBridge } from '../testing/fake-native-bridge.js';

/**
 * The execute envelopes that the Android bridge returns for `system.describe` / `system.status` when HAL is not
 * installed and JS holds no token. `RealClientTest` (hal-client-bridge) asserts the real bridge output equals
 * them, so the body shape cannot drift between the two sides.
 */
interface Envelope<T> {
  result: T;
  local: boolean;
}
interface Fixture {
  describe: Envelope<DescribeResponse>;
  describeWithInterface: Envelope<DescribeResponse>;
  status: Envelope<StatusResponse>;
}
const fixture = JSON.parse(
  readFileSync(new URL('../../contract/offline-describe.json', import.meta.url), 'utf8'),
) as Fixture;

describe('NativeCommandTransport.requiresAuth', () => {
  it("maps the bridge's none / partial / required to false / 'optional' / true", async () => {
    const bridge = new FakeNativeBridge();
    bridge.localRoutes.add('scale.read');
    bridge.partialMethodRoutes.add('system.describe');
    const session = new NativeSession(bridge, { clientId: 'app' });
    const commands = new NativeCommandTransport(session);
    expect(await commands.requiresAuth('scale.read')).toBe(false);
    expect(await commands.requiresAuth('system.describe')).toBe('optional');
    expect(await commands.requiresAuth('printer.print')).toBe(true);
    commands.dispose();
  });
});

describe('the offline catalog fixture', () => {
  it('is typed like the SDK types and flagged offline', () => {
    const describeBody = fixture.describe.result;
    expect(describeBody.mode).toBe('offline');
    expect(describeBody.remoteError?.code).toBe('hal_not_installed');
    expect(describeBody.plugins[0]).toMatchObject({ pluginId: 'scale', local: true });
    expect(fixture.describe.local).toBe(true);

    const status = fixture.status.result;
    expect(isOfflineStatus(status)).toBe(true);
    expect(status.local?.plugins[0]).toMatchObject({ pluginId: 'scale', available: true });
    // HAL's own fields do not exist offline, which is what the guard is for
    expect(status.uptime).toBeUndefined();
    expect(status.transports).toBeUndefined();
  });

  it('isOfflineStatus is false for HAL status bodies, merged or not', () => {
    expect(isOfflineStatus({ uptime: 5, plugins: {}, transports: {} })).toBe(false);
    expect(isOfflineStatus({ uptime: 5, plugins: {}, transports: {}, mode: 'online', local: { plugins: [] } })).toBe(false);
  });
});

describe('describe / status over the native bridge without HAL and without a token', () => {
  function offlineClient() {
    const bridge = new FakeNativeBridge();
    bridge.partialMethodRoutes.add('system.describe');
    bridge.partialMethodRoutes.add('system.status');
    bridge.executeHandler = (r) => {
      if (r.method === 'system.describe') return fixture.describe as never;
      if (r.method === 'system.status') return fixture.status as never;
      throw new Error(`unexpected ${r.method}`);
    };
    return { bridge, client: createNativeHalClient(bridge, { clientId: 'app' }) };
  }

  it('answers from the local catalog: no token is requested or pushed', async () => {
    const { bridge, client } = offlineClient();
    const describe = await client.getDescribe({ withSuper: true });
    expect(describe.mode).toBe('offline');
    expect(describe.plugins.map((p) => p.pluginId)).toEqual(['scale']);
    const status = await client.getStatus();
    expect(isOfflineStatus(status)).toBe(true);

    expect(bridge.callsTo('requestToken')).toHaveLength(0);
    expect(bridge.callsTo('setToken')).toHaveLength(0);
    expect(bridge.callsTo('execute').map((c) => c.args[2])).toEqual(['system.describe', 'system.status']);
    expect(client.authState).not.toBe('expired');
    client.dispose();
  });

  it("without the bridge's 'partial' the same call still fails for lack of a token (regression guard)", async () => {
    const { bridge, client } = offlineClient();
    bridge.partialMethodRoutes.clear();
    await expect(client.getDescribe()).rejects.toMatchObject({ code: 'unauthorized' });
    expect(bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });
});
