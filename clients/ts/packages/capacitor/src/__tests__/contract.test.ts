import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { NATIVE_EVENT } from '@kduma-autoid/hal-client-transport-native';
import { createCapacitorBridge } from '../bridge.js';
import { HAL_PLUGIN_NAME } from '../definitions.js';
import type { HalClientPlugin } from '../definitions.js';

/**
 * `hal-client-bridge` and the transport package check the same fixture. Here: every contract method
 * and event is wired through the TypeScript adapter AND exists in the Android plugin source.
 */
interface Fixture {
  methods: string[];
  events: Record<string, string>;
}

const fixture = JSON.parse(
  readFileSync(new URL('../../../transport-native/contract/bridge-contract.json', import.meta.url), 'utf8'),
) as Fixture;

const javaSource = readFileSync(
  new URL('../../android/src/main/java/dev/duma/android/hal/capacitor/HalClientPlugin.java', import.meta.url),
  'utf8',
);
const read = (rel: string) => readFileSync(new URL(rel, import.meta.url), 'utf8');

/** Plugin whose every method records its name and resolves with a plausible wire result. */
function recordingPlugin() {
  const called: string[] = [];
  const results: Record<string, unknown> = {
    createClient: { clientId: 'hc_1' },
    getConnectionState: { state: 'connected' },
    authRequirement: { requirement: 'none' },
    requestToken: { token: 't', permissions: [] },
    execute: { result: null },
  };
  const plugin = new Proxy(
    {},
    {
      get: (_t, name: string) => {
        if (name === 'then') return undefined;
        return (...args: unknown[]) => {
          called.push(name);
          if (name === 'addListener') return Promise.resolve({ remove: async () => undefined, event: args[0] });
          return Promise.resolve(results[name]);
        };
      },
    },
  ) as HalClientPlugin;
  return { plugin, called };
}

describe('bridge contract fixture', () => {
  it('the adapter routes every contract method to a plugin method of the same name', async () => {
    const { plugin, called } = recordingPlugin();
    const bridge = createCapacitorBridge(plugin);
    await bridge.createClient({ clientId: 'pos' });
    await bridge.closeClient('hc_1');
    await bridge.connect('hc_1');
    await bridge.disconnect('hc_1');
    await bridge.getConnectionState('hc_1');
    await bridge.requestToken('hc_1', { clientId: 'pos' });
    await bridge.setToken('hc_1', null);
    await bridge.execute('hc_1', 'r', 'm', {});
    await bridge.cancel('hc_1', 'r');
    await bridge.subscribe('hc_1', ['a']);
    await bridge.unsubscribe('hc_1', ['a']);
    await bridge.authRequirement('hc_1', 'm', 'method');
    expect([...new Set(called)].sort()).toEqual(['closeAll', ...fixture.methods].sort());
  });

  it('the adapter can listen to every contract event under its contract name', async () => {
    const { plugin } = recordingPlugin();
    const bridge = createCapacitorBridge(plugin);
    expect(Object.values(NATIVE_EVENT).sort()).toEqual(Object.values(fixture.events).sort());
    for (const name of Object.values(fixture.events)) {
      const handle = (await bridge.addListener(name as never, () => undefined)) as unknown as { event: string };
      expect(handle.event).toBe(name);
    }
  });

  it('the Android plugin has one @PluginMethod per contract method (plus closeAll) and nothing else', () => {
    const methods = [...javaSource.matchAll(/@PluginMethod\s+public void (\w+)\(PluginCall \w+\)/g)].map((m) => m[1]);
    expect(methods.sort()).toEqual(['closeAll', ...fixture.methods].sort());
  });

  it('every @PluginMethod delegates to the HalBridge facade method of the same name', () => {
    for (const method of fixture.methods) {
      expect(javaSource, method).toMatch(new RegExp(`\\b[bB]\\.${method}\\(`));
    }
    expect(javaSource).toMatch(/\bb\.closeAll\(\)/);
  });

  it('the Android plugin forwards bridge events under the names the bridge emits, unfiltered', () => {
    // The emitter hands over the contract event name; filtering by a hard-coded list would silently drop new events.
    expect(javaSource).toMatch(/notifyListeners\(eventName, payload\)/);
    for (const name of Object.values(fixture.events)) expect(javaSource).not.toContain(`"${name}"`);
  });

  it('plugin name agrees across TypeScript registration, definitions and Android annotation', () => {
    expect(HAL_PLUGIN_NAME).toBe('HalClient');
    expect(javaSource).toContain(`@CapacitorPlugin(name = "${HAL_PLUGIN_NAME}")`);
    expect(read('../plugin.ts')).toContain('registerPlugin<HalClientPlugin>(HAL_PLUGIN_NAME');
  });

  it('the option and result keys the adapter uses are the ones the Android plugin reads and writes', () => {
    const keys = ['clientId', 'request', 'token', 'paramsJson', 'requestId', 'method', 'patterns', 'name', 'target', 'permanent'];
    for (const key of keys) expect(javaSource, key).toContain(`"${key}"`);
    for (const key of ['clientId', 'state', 'requirement']) expect(javaSource, `result ${key}`).toContain(`"${key}"`);
  });

  it('the Gradle library depends on the bridge at the package version and declares the plugin namespace', () => {
    const gradle = read('../../android/build.gradle');
    expect(gradle).toContain('dev.duma.android.hal:hal-client-bridge:${halSdkVersion}');
    expect(gradle).toContain("parse(file('../package.json'))");
    expect(gradle).toContain('implementation project(\':capacitor-android\')');
    expect(read('../../android/src/main/AndroidManifest.xml')).toContain('<manifest');
  });

  it('package.json declares the Capacitor Android plugin and ships android sources', () => {
    const pkg = JSON.parse(read('../../package.json')) as {
      capacitor: { android: { src: string } };
      files: string[];
      bin: Record<string, string>;
    };
    expect(pkg.capacitor.android.src).toBe('android');
    expect(pkg.files).toEqual(expect.arrayContaining(['dist', 'android/build.gradle', 'android/src/main']));
    expect(pkg.bin['hal-capacitor-sync']).toBe('./dist/cli.js');
  });
});
