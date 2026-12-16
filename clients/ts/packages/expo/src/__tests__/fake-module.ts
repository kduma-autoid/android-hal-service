import type { HalClientNativeModule, NativeEventEnvelope, NativeSubscription } from '../native-module.js';

export type Call = { fn: string; args: unknown[] };

/** In-memory `HalClient` Expo module: records calls, scripts results, lets tests emit native events. */
export class FakeNativeModule implements HalClientNativeModule {
  readonly calls: Call[] = [];
  readonly results = new Map<string, unknown>();
  readonly failures = new Map<string, unknown>();
  readonly listeners = new Map<string, Set<(e: NativeEventEnvelope) => void>>();
  /** Resolves `closeAll` only when released (to test ordering). */
  closeAllGate: Promise<void> | null = null;
  closeAllError: unknown = null;
  removed = 0;

  private async run<T>(fn: string, args: unknown[], fallback: T): Promise<T> {
    this.calls.push({ fn, args });
    const failure = this.failures.get(fn);
    if (failure !== undefined) {
      this.failures.delete(fn);
      throw failure;
    }
    return (this.results.has(fn) ? this.results.get(fn) : fallback) as T;
  }

  callsTo(fn: string): Call[] {
    return this.calls.filter((c) => c.fn === fn);
  }

  createClient(optionsJson: string) {
    return this.run('createClient', [optionsJson], 'hc_1');
  }
  closeClient(clientId: string) {
    return this.run('closeClient', [clientId], undefined as void);
  }
  async closeAll() {
    this.calls.push({ fn: 'closeAll', args: [] });
    if (this.closeAllGate) await this.closeAllGate;
    if (this.closeAllError) throw this.closeAllError;
  }
  connect(clientId: string) {
    return this.run('connect', [clientId], undefined as void);
  }
  disconnect(clientId: string, permanent: boolean) {
    return this.run('disconnect', [clientId, permanent], undefined as void);
  }
  getConnectionState(clientId: string) {
    return this.run('getConnectionState', [clientId], 'disconnected');
  }
  requestToken(clientId: string, requestJson: string) {
    return this.run('requestToken', [clientId, requestJson], '{"token":"t","permissions":["printer"],"expiresAt":1}');
  }
  setToken(clientId: string, token: string | null) {
    return this.run('setToken', [clientId, token], undefined as void);
  }
  execute(clientId: string, requestId: string, method: string, paramsJson: string | null) {
    return this.run('execute', [clientId, requestId, method, paramsJson], '{"result":{"ok":true},"local":true}');
  }
  cancel(clientId: string, requestId: string) {
    return this.run('cancel', [clientId, requestId], undefined as void);
  }
  subscribe(clientId: string, patterns: string[]) {
    return this.run('subscribe', [clientId, patterns], undefined as void);
  }
  unsubscribe(clientId: string, patterns: string[]) {
    return this.run('unsubscribe', [clientId, patterns], undefined as void);
  }
  authRequirement(clientId: string, name: string, target: string) {
    return this.run('authRequirement', [clientId, name, target], 'none');
  }

  addListener(eventName: string, listener: (e: NativeEventEnvelope) => void): NativeSubscription {
    this.calls.push({ fn: 'addListener', args: [eventName] });
    let set = this.listeners.get(eventName);
    if (!set) this.listeners.set(eventName, (set = new Set()));
    set.add(listener);
    return {
      remove: () => {
        this.removed++;
        set!.delete(listener);
      },
    };
  }

  /** Native side emits an event the way `HalClientModule.kt` does: `{ json }`. */
  emit(eventName: string, payload: unknown): void {
    for (const l of [...(this.listeners.get(eventName) ?? [])]) l({ json: JSON.stringify(payload) });
  }

  emitRaw(eventName: string, envelope: unknown): void {
    for (const l of [...(this.listeners.get(eventName) ?? [])]) l(envelope as NativeEventEnvelope);
  }
}

/** What Expo rejects with: a decorated message and the bridge's code. */
export function expoRejection(code: string, message: string, fn = 'execute'): Error {
  return Object.assign(new Error(`Call to function 'HalClient.${fn}' has been rejected.\n→ Caused by: ${message}`), { code });
}
