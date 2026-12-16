import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { NATIVE_EVENT } from '../native-hal-bridge.js';
import { FakeNativeBridge } from '../testing/fake-native-bridge.js';

/**
 * The Android bridge (`hal-client-bridge`, `BridgeContractTest`) checks the same fixture, so a change of
 * method names, event names or payload keys on either side fails on both.
 */
interface Fixture {
  methods: string[];
  events: Record<string, string>;
  payloads: Record<string, { required: string[]; optional: string[] }>;
  values: Record<string, string[]>;
  objects: Record<string, string[]>;
}

const fixture = JSON.parse(
  readFileSync(new URL('../../contract/bridge-contract.json', import.meta.url), 'utf8'),
) as Fixture;

describe('native bridge contract fixture', () => {
  it('NATIVE_EVENT matches the fixture event names', () => {
    expect({ ...NATIVE_EVENT }).toEqual(fixture.events);
  });

  it('FakeNativeBridge implements exactly the fixture methods (plus addListener)', () => {
    const bridge = new FakeNativeBridge();
    for (const m of fixture.methods) {
      expect(typeof (bridge as unknown as Record<string, unknown>)[m], m).toBe('function');
    }
    const proto = Object.getOwnPropertyNames(Object.getPrototypeOf(bridge)) as string[];
    const implemented = proto.filter(
      (n) => n !== 'constructor' && typeof (bridge as unknown as Record<string, unknown>)[n] === 'function',
    );
    // Helpers of the fake (emit*, failNext, callsTo, listenerCount, record, maybeFail) are not contract methods.
    const contract = implemented.filter((n) => !/^(emit|failNext|callsTo|listenerCount|record|maybeFail)/.test(n));
    expect(contract.sort()).toEqual([...fixture.methods, 'addListener'].sort());
  });

  it('the events the fake emits carry exactly the fixture payload keys', () => {
    const bridge = new FakeNativeBridge();
    const seen = new Map<string, Record<string, unknown>>();
    for (const name of Object.values(NATIVE_EVENT)) {
      bridge.addListener(name, (p) => seen.set(name, p as unknown as Record<string, unknown>));
    }
    // Every optional key present, so required + optional is the full key set.
    bridge.emitEvent('c', 'e', 1, 'src');
    bridge.emitConnectionState('c', 'disconnected', 'error', 'boom');
    bridge.emitTokenRejected('c', 't');
    bridge.emitSessionInvalidated('c', 'token_revoked');
    bridge.emitSubscriptionState('c', 'p', 'denied', 'no');
    for (const [name, spec] of Object.entries(fixture.payloads)) {
      const payload = seen.get(name);
      expect(payload, name).toBeDefined();
      expect(Object.keys(payload!).sort(), name).toEqual([...spec.required, ...spec.optional].sort());
    }
    expect(new Set(Object.keys(fixture.payloads))).toEqual(new Set(Object.values(NATIVE_EVENT)));
  });

  it('the fake produces only fixture value strings', async () => {
    const bridge = new FakeNativeBridge();
    expect(fixture.values.connectionStates).toContain(await bridge.getConnectionState('c'));
    expect(fixture.values.authRequirements).toContain(await bridge.authRequirement('c', 'x', 'method'));
    const result = await bridge.requestToken('c', { clientId: 'b' });
    expect(Object.keys(result).every((k) => fixture.objects.tokenResult.includes(k))).toBe(true);
    const exec = await bridge.execute('c', 'r1', 'm', null);
    expect(Object.keys(exec).every((k) => fixture.objects.executeResult.includes(k))).toBe(true);
  });
});
