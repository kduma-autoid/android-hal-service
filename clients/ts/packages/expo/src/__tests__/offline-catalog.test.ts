import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { ScaleClient } from '@kduma-autoid/hal-client-plugin-scale-facade';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FakeNativeModule } from './fake-module.js';

const expo = vi.hoisted(() => ({
  Platform: { OS: 'android' as string },
  modules: new Map<string, unknown>(),
}));
vi.mock('expo', () => ({
  Platform: expo.Platform,
  requireNativeModule: (name: string) => {
    if (!expo.modules.has(name)) throw new Error(`Cannot find native module '${name}'`);
    return expo.modules.get(name);
  },
}));

import { createExpoHalClient } from '../create-expo-hal-client.js';
import { resetSharedExpoHalBridge } from '../expo-hal-bridge.js';

/** What the Android bridge answers without HAL and without a token; also checked by the Kotlin `RealClientTest`. */
const fixture = JSON.parse(
  readFileSync(join(__dirname, '..', '..', '..', 'transport-native', 'contract', 'offline-describe.json'), 'utf8'),
) as Record<'describe' | 'describeWithInterface' | 'status', unknown>;

beforeEach(() => {
  expo.Platform.OS = 'android';
  expo.modules.clear();
  resetSharedExpoHalBridge();
});

describe('device catalog without HAL and without a token (Expo)', () => {
  it('a facade finds the local provider: no requestToken, no setToken', async () => {
    const module = new FakeNativeModule();
    expo.modules.set('HalClient', module);
    module.results.set('authRequirement', 'partial'); // what the bridge says for system.describe with a local runtime
    module.results.set('execute', JSON.stringify(fixture.describeWithInterface));
    const client = createExpoHalClient({ clientId: 'pos' }); // no serviceKey, no autoRequestToken

    const backend = await ScaleClient.detect(client);
    expect(backend).toMatchObject({ pluginId: 'scale', source: 'app_embedded', isDefault: true, local: true });
    expect(module.callsTo('requestToken')).toHaveLength(0);
    expect(module.callsTo('setToken')).toHaveLength(0);
    expect(module.callsTo('authRequirement')[0].args.slice(1)).toEqual(['system.describe', 'method']);
    expect(module.callsTo('execute')[0].args.slice(2, 3)).toEqual(['system.describe']);
    expect(client.authState).not.toBe('expired');
    client.dispose();
  });

  it('getDescribe and getStatus return the offline bodies as they are', async () => {
    const module = new FakeNativeModule();
    expo.modules.set('HalClient', module);
    module.results.set('authRequirement', 'partial');
    module.results.set('execute', JSON.stringify(fixture.describe));
    const client = createExpoHalClient({ clientId: 'pos' });
    const describe = await client.getDescribe({ withSuper: true });
    expect(describe.mode).toBe('offline');
    expect(describe.remoteError?.code).toBe('hal_not_installed');
    expect(JSON.parse(module.callsTo('execute')[0].args[3] as string)).toEqual({ withSuper: true });

    module.results.set('execute', JSON.stringify(fixture.status));
    const status = await client.getStatus();
    expect(status.mode).toBe('offline');
    expect(status.local?.plugins[0].pluginId).toBe('scale');
    expect(module.callsTo('requestToken')).toHaveLength(0);
    client.dispose();
  });

  it("without 'partial' (no local runtime in the app) a token is still required", async () => {
    const module = new FakeNativeModule();
    expo.modules.set('HalClient', module);
    module.results.set('authRequirement', 'required');
    const client = createExpoHalClient({ clientId: 'pos' });
    await expect(ScaleClient.detect(client)).rejects.toMatchObject({ code: 'unauthorized' });
    expect(module.callsTo('execute')).toHaveLength(0);
    client.dispose();
  });
});
