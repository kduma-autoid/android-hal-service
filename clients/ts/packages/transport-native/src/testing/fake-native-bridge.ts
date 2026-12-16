import type {
  NativeAuthRequirement,
  NativeAuthTarget,
  NativeConnectionState,
  NativeCreateClientOptions,
  NativeEventName,
  NativeEventPayloads,
  NativeExecuteResult,
  NativeHalBridge,
  NativeListenerHandle,
  NativeTokenRequest,
  NativeTokenResult,
} from '../native-hal-bridge.js';

export interface FakeBridgeCall {
  method: string;
  args: unknown[];
}

export interface FakeExecuteRequest {
  clientId: string;
  requestId: string;
  method: string;
  params: unknown;
}

interface PendingExecute {
  request: FakeExecuteRequest;
  reject: (e: unknown) => void;
}

type Listener = { name: string; handler: (payload: never) => void };

/**
 * In-memory {@link NativeHalBridge} for tests of the transports and of the Expo/Capacitor adapters.
 * It lives in the package (subpath `@kduma-autoid/hal-client-transport-native/testing`) rather than in
 * the tests so that the adapter packages and apps can reuse it; it has no test-framework dependency.
 *
 * Script it through the public fields, drive native-originated events with `emit*`, and assert on
 * {@link calls}, {@link openClients} and {@link listenerCount}.
 */
export class FakeNativeBridge implements NativeHalBridge {
  /** Every bridge call in order (`addListener` excluded; see {@link listenerCount}). */
  readonly calls: FakeBridgeCall[] = [];
  readonly openClients = new Set<string>();
  readonly subscriptions = new Map<string, Set<string>>();
  readonly tokens = new Map<string, string | null>();

  /** Return the listener handle synchronously (Expo) or as a promise (Capacitor). Default `sync`. */
  listenerStyle: 'sync' | 'promise' = 'sync';
  /** Handles `execute`; default echoes `{ result: { method, params } }`. A never-settling promise stays pending until `cancel`. */
  executeHandler: (request: FakeExecuteRequest) => NativeExecuteResult | Promise<NativeExecuteResult> = (r) => ({
    result: { method: r.method, params: r.params },
  });
  /** Methods/patterns that need no token (local routes). Everything else requires auth. */
  readonly localRoutes = new Set<string>();
  /** Event patterns that are hybrid: local part needs no token, remote part does (`partial`). */
  readonly partialRoutes = new Set<string>();
  /**
   * Methods with a token-free answer that a token only enriches (`system.describe` / `system.status` of an
   * app with embedded plugins): `authRequirement` says `partial` for them.
   */
  readonly partialMethodRoutes = new Set<string>();
  tokenResult: NativeTokenResult = { token: 'native-token-1', permissions: ['*'], expiresAt: Date.now() + 3_600_000 };
  connectionState: NativeConnectionState = 'disconnected';
  /** Make the next call of `method` reject with `error`. */
  private readonly failures = new Map<string, unknown[]>();

  private nextClient = 0;
  private listeners: Listener[] = [];
  private readonly pending = new Map<string, PendingExecute>();

  /** Rejects the next call of `method` (e.g. `'execute'`, `'connect'`) with `error`. */
  failNext(method: keyof NativeHalBridge, error: unknown): void {
    const queue = this.failures.get(method) ?? [];
    queue.push(error);
    this.failures.set(method, queue);
  }

  callsTo(method: keyof NativeHalBridge): FakeBridgeCall[] {
    return this.calls.filter((c) => c.method === method);
  }

  listenerCount(name?: NativeEventName): number {
    return name === undefined ? this.listeners.length : this.listeners.filter((l) => l.name === name).length;
  }

  // --- native -> JS ---

  emit<E extends NativeEventName>(name: E, payload: NativeEventPayloads[E]): void {
    for (const l of [...this.listeners]) if (l.name === name) (l.handler as (p: NativeEventPayloads[E]) => void)(payload);
  }

  emitEvent(clientId: string, event: string, data: unknown, source?: string): void {
    this.emit('halEvent', { clientId, event, data, ...(source !== undefined && { source }) });
  }

  emitConnectionState(clientId: string, state: NativeConnectionState, reason?: string, error?: string): void {
    this.connectionState = state;
    this.emit('halConnectionState', {
      clientId,
      state,
      ...(reason !== undefined && { reason }),
      ...(error !== undefined && { error }),
    });
  }

  emitTokenAccepted(clientId: string, token?: string): void {
    this.emit('halAuthState', { clientId, state: 'authenticated', ...(token !== undefined && { token }) });
  }

  emitTokenRejected(clientId: string, token?: string): void {
    this.emit('halAuthState', { clientId, state: 'rejected', ...(token !== undefined && { token }) });
  }

  emitSubscriptionState(
    clientId: string,
    pattern: string,
    remote: NativeEventPayloads['halSubscriptionState']['remote'],
    error?: string,
  ): void {
    this.emit('halSubscriptionState', { clientId, pattern, remote, ...(error !== undefined && { error }) });
  }

  emitSessionInvalidated(clientId: string, reason?: string): void {
    this.tokens.set(clientId, null);
    this.emit('halSessionInvalidated', { clientId, ...(reason !== undefined && { reason }) });
  }

  // --- NativeHalBridge ---

  async createClient(options: NativeCreateClientOptions): Promise<string> {
    this.record('createClient', options);
    this.maybeFail('createClient');
    const id = `bridge-${++this.nextClient}`;
    this.openClients.add(id);
    return id;
  }

  async closeClient(clientId: string): Promise<void> {
    this.record('closeClient', clientId);
    this.maybeFail('closeClient');
    this.openClients.delete(clientId);
    this.subscriptions.delete(clientId);
    for (const [key, p] of this.pending) {
      if (p.request.clientId === clientId) {
        this.pending.delete(key);
        p.reject({ code: 'cancelled', message: 'Client closed' });
      }
    }
  }

  async connect(clientId: string): Promise<void> {
    this.record('connect', clientId);
    this.maybeFail('connect');
    if (this.connectionState === 'unavailable') return;
    this.emitConnectionState(clientId, 'connected');
  }

  async disconnect(clientId: string, permanent?: boolean): Promise<void> {
    this.record('disconnect', clientId, permanent);
    this.maybeFail('disconnect');
    this.emitConnectionState(clientId, 'disconnected', 'manual');
  }

  async getConnectionState(clientId: string): Promise<NativeConnectionState> {
    this.record('getConnectionState', clientId);
    return this.connectionState;
  }

  async requestToken(clientId: string, request: NativeTokenRequest): Promise<NativeTokenResult> {
    this.record('requestToken', clientId, request);
    this.maybeFail('requestToken');
    return this.tokenResult;
  }

  async setToken(clientId: string, token: string | null): Promise<void> {
    this.record('setToken', clientId, token);
    this.maybeFail('setToken');
    this.tokens.set(clientId, token);
  }

  execute(clientId: string, requestId: string, method: string, params: unknown): Promise<NativeExecuteResult> {
    this.record('execute', clientId, requestId, method, params);
    return new Promise<NativeExecuteResult>((resolve, reject) => {
      try {
        this.maybeFail('execute');
      } catch (e) {
        reject(e);
        return;
      }
      const request: FakeExecuteRequest = { clientId, requestId, method, params };
      this.pending.set(`${clientId}/${requestId}`, { request, reject });
      Promise.resolve(this.executeHandler(request)).then(
        (r) => {
          if (this.pending.delete(`${clientId}/${requestId}`)) resolve(r);
        },
        (e: unknown) => {
          if (this.pending.delete(`${clientId}/${requestId}`)) reject(e);
        },
      );
    });
  }

  async cancel(clientId: string, requestId: string): Promise<void> {
    this.record('cancel', clientId, requestId);
    const key = `${clientId}/${requestId}`;
    const p = this.pending.get(key);
    if (p) {
      this.pending.delete(key);
      p.reject({ code: 'cancelled', message: 'Request cancelled' });
    }
  }

  async subscribe(clientId: string, patterns: string[]): Promise<void> {
    this.record('subscribe', clientId, patterns);
    this.maybeFail('subscribe');
    const set = this.subscriptions.get(clientId) ?? new Set<string>();
    for (const p of patterns) set.add(p);
    this.subscriptions.set(clientId, set);
  }

  async unsubscribe(clientId: string, patterns: string[]): Promise<void> {
    this.record('unsubscribe', clientId, patterns);
    this.maybeFail('unsubscribe');
    for (const p of patterns) this.subscriptions.get(clientId)?.delete(p);
  }

  async authRequirement(clientId: string, name: string, target: NativeAuthTarget): Promise<NativeAuthRequirement> {
    this.record('authRequirement', clientId, name, target);
    this.maybeFail('authRequirement');
    if (this.localRoutes.has(name)) return 'none';
    if (target === 'event' && this.partialRoutes.has(name)) return 'partial';
    if (target === 'method' && this.partialMethodRoutes.has(name)) return 'partial';
    return 'required';
  }

  addListener<E extends NativeEventName>(
    eventName: E,
    handler: (payload: NativeEventPayloads[E]) => void,
  ): NativeListenerHandle | Promise<NativeListenerHandle> {
    const listener: Listener = { name: eventName, handler: handler as (payload: never) => void };
    this.listeners.push(listener);
    const handle: NativeListenerHandle = {
      remove: () => {
        this.listeners = this.listeners.filter((l) => l !== listener);
      },
    };
    return this.listenerStyle === 'promise' ? Promise.resolve(handle) : handle;
  }

  private record(method: string, ...args: unknown[]): void {
    this.calls.push({ method, args });
  }

  private maybeFail(method: string): void {
    const queue = this.failures.get(method);
    if (queue !== undefined && queue.length > 0) throw queue.shift();
  }
}
