import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { ScaleClient } from '@kduma-autoid/hal-client-plugin-scale-facade';
import { describe, expect, it } from 'vitest';
import { createCapacitorHalClient } from '../factory.js';
import { FakeCapacitorPlugin } from './helpers/fake-plugin.js';

/** What the Android bridge answers without HAL and without a token; also checked by the Kotlin `RealClientTest`. */
const fixture = JSON.parse(
  readFileSync(join(__dirname, '..', '..', '..', 'transport-native', 'contract', 'offline-describe.json'), 'utf8'),
) as Record<'describe' | 'describeWithInterface' | 'status', never>;

describe('device catalog without HAL and without a token (Capacitor)', () => {
  function setup() {
    const plugin = new FakeCapacitorPlugin();
    plugin.bridge.partialMethodRoutes.add('system.describe');
    plugin.bridge.partialMethodRoutes.add('system.status');
    plugin.bridge.executeHandler = (r) => (r.method === 'system.status' ? fixture.status : fixture.describeWithInterface);
    const client = createCapacitorHalClient({ clientId: 'pos' }, { platform: 'android', plugin }); // no serviceKey
    return { plugin, client };
  }

  it('a facade finds the local provider: no requestToken, no setToken', async () => {
    const { plugin, client } = setup();
    const backend = await ScaleClient.detect(client);
    expect(backend).toMatchObject({ pluginId: 'scale', source: 'app_embedded', isDefault: true, local: true });
    expect(plugin.calls.filter((c) => c.method === 'requestToken')).toHaveLength(0);
    expect(plugin.calls.filter((c) => c.method === 'setToken')).toHaveLength(0);
    expect(client.authState).not.toBe('expired');
    client.dispose();
  });

  it('getStatus returns the offline body as it is', async () => {
    const { plugin, client } = setup();
    const status = await client.getStatus();
    expect(status.mode).toBe('offline');
    expect(status.local?.plugins[0].pluginId).toBe('scale');
    expect(plugin.calls.filter((c) => c.method === 'requestToken')).toHaveLength(0);
    client.dispose();
  });

  it("without 'partial' (no local runtime in the app) a token is still required", async () => {
    const { plugin, client } = setup();
    plugin.bridge.partialMethodRoutes.clear();
    await expect(ScaleClient.detect(client)).rejects.toMatchObject({ code: 'unauthorized' });
    expect(plugin.bridge.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });
});
