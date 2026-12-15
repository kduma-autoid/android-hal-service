import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';
import { NATIVE_EVENT } from '@kduma-autoid/hal-client-transport-native';
import { ExpoHalBridge } from '../expo-hal-bridge.js';
import { FakeNativeModule } from './fake-module.js';

vi.mock('expo', () => ({ Platform: { OS: 'android' }, requireNativeModule: () => ({}) }));

/**
 * The shared fixture also pins the Android bridge (`BridgeContractTest`). Here it must hold that every
 * contract method and event is wired through the Expo layer: JS adapter -> module function of the same
 * name -> (Kotlin source) `AsyncFunction("<name>")` / `Events(...)`.
 */
interface Fixture {
  methods: string[];
  events: Record<string, string>;
}

const fixture = JSON.parse(
  readFileSync(join(__dirname, '..', '..', '..', 'transport-native', 'contract', 'bridge-contract.json'), 'utf8'),
) as Fixture;

const kotlin = readFileSync(
  join(__dirname, '..', '..', 'android', 'src', 'main', 'java', 'dev', 'duma', 'android', 'hal', 'client', 'expo', 'HalClientModule.kt'),
  'utf8',
);

/** Argument lists that satisfy each method of the bridge. */
const ARGS: Record<string, unknown[]> = {
  createClient: [{ clientId: 'c' }],
  closeClient: ['hc_1'],
  connect: ['hc_1'],
  disconnect: ['hc_1', true],
  getConnectionState: ['hc_1'],
  requestToken: ['hc_1', { clientId: 'c' }],
  setToken: ['hc_1', 't'],
  execute: ['hc_1', 'r', 'm', {}],
  cancel: ['hc_1', 'r'],
  subscribe: ['hc_1', ['x']],
  unsubscribe: ['hc_1', ['x']],
  authRequirement: ['hc_1', 'x', 'method'],
};

describe('bridge contract fixture, Expo layer', () => {
  it('the test knows an argument list for every fixture method', () => {
    expect(Object.keys(ARGS).sort()).toEqual([...fixture.methods].sort());
  });

  it.each(fixture.methods)('%s is implemented by the adapter and calls the module function of the same name', async (method) => {
    const module = new FakeNativeModule();
    const bridge = new ExpoHalBridge(module) as unknown as Record<string, (...a: unknown[]) => Promise<unknown>>;
    expect(typeof bridge[method]).toBe('function');
    await bridge[method](...ARGS[method]);
    expect(module.callsTo(method), method).toHaveLength(1);
  });

  it.each(fixture.methods)('%s is exposed by the Kotlin module as an AsyncFunction', (method) => {
    expect(kotlin).toMatch(new RegExp(`AsyncFunction\\("${method}"\\)`));
  });

  it('the Kotlin module declares exactly the fixture events', () => {
    const declared = /Events\(([^)]*)\)/.exec(kotlin);
    expect(declared).not.toBeNull();
    const names = [...declared![1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
    expect(names.sort()).toEqual(Object.values(fixture.events).sort());
  });

  it('the Kotlin module has no AsyncFunction beyond the contract (+ closeAll)', () => {
    const names = [...kotlin.matchAll(/AsyncFunction\("([^"]+)"\)/g)].map((m) => m[1]);
    expect(names.sort()).toEqual([...fixture.methods, 'closeAll'].sort());
  });

  it('the Kotlin module forwards bridge events as { json } and closes everything on destroy', () => {
    expect(kotlin).toMatch(/mapOf\("json" to payloadJson\)/);
    expect(kotlin).toMatch(/OnDestroy\s*\{[^}]*closeAll\(\)/);
    expect(kotlin).toMatch(/Name\("HalClient"\)/);
  });

  it.each(Object.entries(fixture.events))('event %s (%s) reaches JS listeners', (_key, eventName) => {
    expect(Object.values(NATIVE_EVENT)).toContain(eventName);
    const module = new FakeNativeModule();
    const bridge = new ExpoHalBridge(module);
    const seen: unknown[] = [];
    bridge.addListener(eventName as never, (p) => seen.push(p));
    expect(module.callsTo('addListener')[0].args).toEqual([eventName]);
    module.emit(eventName, { clientId: 'hc_1' });
    expect(seen).toEqual([{ clientId: 'hc_1' }]);
  });

  it('NATIVE_EVENT is the fixture event map', () => {
    expect({ ...NATIVE_EVENT }).toEqual(fixture.events);
  });
});
