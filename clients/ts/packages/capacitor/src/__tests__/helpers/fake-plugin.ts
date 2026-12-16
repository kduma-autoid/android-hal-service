import type { PluginListenerHandle } from '@capacitor/core';
import type { NativeEventName, NativeEventPayloads } from '@kduma-autoid/hal-client-transport-native';
import { FakeNativeBridge } from '@kduma-autoid/hal-client-transport-native/testing';
import type { HalClientPlugin } from '../../definitions.js';

/** What Capacitor hands to JS when native code calls `call.reject(message, code)`. */
export function capacitorRejection(message: string, code?: string): Error {
  return Object.assign(new Error(message), code === undefined ? {} : { code });
}

/**
 * A `HalClientPlugin` with the wire shapes of the Android plugin (wrapped string results, `paramsJson`,
 * rejections as `{ message, code }`), backed by the transport package's `FakeNativeBridge`. It stands in for
 * `HalClientPlugin.java` + `hal-client-bridge`.
 */
export class FakeCapacitorPlugin implements HalClientPlugin {
  readonly bridge = new FakeNativeBridge();
  /** Every plugin-level call, in order, with its raw option object. */
  readonly calls: { method: string; options?: unknown }[] = [];
  /** Rejects the next call of `method` the way native does. */
  readonly failures = new Map<string, Error[]>();

  constructor() {
    this.bridge.listenerStyle = 'promise';
  }

  failNext(method: keyof HalClientPlugin, error: Error): void {
    this.failures.set(method, [...(this.failures.get(method) ?? []), error]);
  }

  private async run<T>(method: keyof HalClientPlugin, options: unknown, fn: () => Promise<T>): Promise<T> {
    this.calls.push({ method, options });
    const failure = this.failures.get(method)?.shift();
    if (failure) throw failure;
    return fn();
  }

  closeAll(): Promise<void> {
    return this.run('closeAll', undefined, async () => {
      for (const id of [...this.bridge.openClients]) await this.bridge.closeClient(id);
    });
  }
  createClient(o: Parameters<HalClientPlugin['createClient']>[0]) {
    return this.run('createClient', o, async () => ({ clientId: await this.bridge.createClient(o) }));
  }
  closeClient(o: { clientId: string }) {
    return this.run('closeClient', o, () => this.bridge.closeClient(o.clientId));
  }
  connect(o: { clientId: string }) {
    return this.run('connect', o, () => this.bridge.connect(o.clientId));
  }
  disconnect(o: { clientId: string; permanent?: boolean }) {
    return this.run('disconnect', o, () => this.bridge.disconnect(o.clientId, o.permanent));
  }
  getConnectionState(o: { clientId: string }) {
    return this.run('getConnectionState', o, async () => ({ state: await this.bridge.getConnectionState(o.clientId) }));
  }
  requestToken(o: Parameters<HalClientPlugin['requestToken']>[0]) {
    return this.run('requestToken', o, () => this.bridge.requestToken(o.clientId, o.request));
  }
  setToken(o: { clientId: string; token: string | null }) {
    return this.run('setToken', o, () => this.bridge.setToken(o.clientId, o.token));
  }
  execute(o: Parameters<HalClientPlugin['execute']>[0]) {
    return this.run('execute', o, () =>
      this.bridge.execute(o.clientId, o.requestId, o.method, o.paramsJson === undefined ? undefined : JSON.parse(o.paramsJson)),
    );
  }
  cancel(o: { clientId: string; requestId: string }) {
    return this.run('cancel', o, () => this.bridge.cancel(o.clientId, o.requestId));
  }
  subscribe(o: { clientId: string; patterns: string[] }) {
    return this.run('subscribe', o, () => this.bridge.subscribe(o.clientId, o.patterns));
  }
  unsubscribe(o: { clientId: string; patterns: string[] }) {
    return this.run('unsubscribe', o, () => this.bridge.unsubscribe(o.clientId, o.patterns));
  }
  authRequirement(o: Parameters<HalClientPlugin['authRequirement']>[0]) {
    return this.run('authRequirement', o, async () => ({
      requirement: await this.bridge.authRequirement(o.clientId, o.name, o.target),
    }));
  }

  async addListener<E extends NativeEventName>(
    eventName: E,
    listener: (payload: NativeEventPayloads[E]) => void,
  ): Promise<PluginListenerHandle> {
    this.calls.push({ method: 'addListener', options: eventName });
    const handle = await this.bridge.addListener(eventName, listener);
    return { remove: async () => handle.remove() };
  }
  async removeAllListeners(): Promise<void> {
    this.calls.push({ method: 'removeAllListeners' });
  }
}
