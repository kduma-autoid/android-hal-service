import type {
  ConnectionState,
  ConnectionStateEvent,
  ConnectionStateHandler,
  DisconnectReason,
  ILogger,
} from '@kduma-autoid/hal-client-common';
import type {
  NativeConnectionState,
  NativeCreateClientOptions,
  NativeEventName,
  NativeEventPayloads,
  NativeHalBridge,
  NativeHalEventPayload,
  NativeListenerHandle,
  NativeSubscriptionStatePayload,
} from './native-hal-bridge.js';
import { NATIVE_EVENT } from './native-hal-bridge.js';
import { mapNativeError } from './native-errors.js';

export interface NativeSessionOptions {
  /** Business client id, passed to `createClient` for labelling. */
  clientId: string;
  logger?: ILogger;
  /** Forwarded to the bridge; also the basis of the JS guard timers. Default 30000. */
  commandTimeoutMs?: number;
  /** Forwarded to the bridge; also the basis of the JS guard timers. Default 75000. */
  tokenTimeoutMs?: number;
}

/** Extra time the JS guard timers allow beyond the native timeout, so the native error normally wins. */
export const GUARD_GRACE_MS = 5000;
const DEFAULT_COMMAND_TIMEOUT_MS = 30_000;
const DEFAULT_TOKEN_TIMEOUT_MS = 75_000;

const REASONS: readonly DisconnectReason[] = ['manual', 'error', 'server_close', 'timeout', 'unavailable'];

/** Native states map 1:1 onto `ConnectionState` (which has `unavailable` for exactly this purpose). */
export function mapNativeConnectionState(state: NativeConnectionState | string): ConnectionState {
  switch (state) {
    case 'connecting':
    case 'connected':
    case 'reconnecting':
    case 'unavailable':
      return state;
    default:
      return 'disconnected';
  }
}

/**
 * One native session (one bridge `clientId`) shared by the native transports of a single JS client:
 * creates it, filters the bridge-wide event streams down to it, keeps the token pushed down, and
 * closes it (`closeClient` + listener removal) when the last user releases it.
 *
 * Reference counted like `WsSession`: each transport/connection {@link acquire}s it and
 * {@link release}s it once on dispose, so `HalClient.dispose()` (events, commands, connection — in that
 * order) and standalone use of single transports are both safe.
 */
export class NativeSession {
  /** Resolves with the bridge client id once `createClient` succeeded (rejects with a mapped error). */
  readonly ready: Promise<string>;
  /** Resolves once the session was closed after the last release (for tests and orderly shutdown). */
  readonly closed: Promise<void>;

  private readonly logger?: ILogger;
  private readonly createOptions: NativeCreateClientOptions;
  private clientIdValue: string | null = null;
  private _connectionState: ConnectionState = 'disconnected';
  private token: string | null = null;
  private pushedToken: string | null = null;
  /** A token the service invalidated; never pushed again (JS renews it). */
  private invalidatedToken: string | null = null;
  private tokenPush: Promise<void> = Promise.resolve();
  private users = 0;
  private disposed = false;
  private resolveClosed: () => void = () => undefined;
  private listenerHandles: Array<Promise<NativeListenerHandle | undefined>> = [];
  private nextRequest = 0;

  /** How long JS waits for a command before giving up (native timeout + grace). */
  readonly commandGuardMs: number;
  /** How long JS waits for a token request before giving up (native timeout + grace). */
  readonly tokenGuardMs: number;
  private subscriptionHandlers: Array<(payload: NativeSubscriptionStatePayload) => void> = [];
  private eventHandlers: Array<(payload: NativeHalEventPayload) => void> = [];
  private stateHandlers: ConnectionStateHandler[] = [];
  private acceptedHandlers: Array<(token: string) => void> = [];
  private rejectedHandlers: Array<(token: string) => void> = [];

  constructor(
    readonly bridge: NativeHalBridge,
    options: NativeSessionOptions,
  ) {
    this.logger = options.logger;
    this.commandGuardMs = (options.commandTimeoutMs ?? DEFAULT_COMMAND_TIMEOUT_MS) + GUARD_GRACE_MS;
    this.tokenGuardMs = (options.tokenTimeoutMs ?? DEFAULT_TOKEN_TIMEOUT_MS) + GUARD_GRACE_MS;
    this.createOptions = {
      clientId: options.clientId,
      ...(options.commandTimeoutMs !== undefined && { commandTimeoutMs: options.commandTimeoutMs }),
      ...(options.tokenTimeoutMs !== undefined && { tokenTimeoutMs: options.tokenTimeoutMs }),
    };
    this.closed = new Promise<void>((resolve) => {
      this.resolveClosed = resolve;
    });

    // Listeners first: nothing the bridge emits right after createClient may be missed.
    this.listen(NATIVE_EVENT.event, (p) => {
      for (const h of [...this.eventHandlers]) this.safely(() => h(p), 'Event handler threw');
    });
    this.listen(NATIVE_EVENT.connectionState, (p) => this.applyState(p.state, p.reason, p.error));
    this.listen(NATIVE_EVENT.authState, (p) => {
      if (p.state === 'authenticated') {
        const accepted = p.token ?? this.token;
        if (accepted) for (const h of [...this.acceptedHandlers]) this.safely(() => h(accepted), 'Token-accepted handler threw');
        return;
      }
      if (p.state !== 'rejected') return;
      const rejected = p.token ?? this.token;
      if (rejected) for (const h of [...this.rejectedHandlers]) this.safely(() => h(rejected), 'Token-rejected handler threw');
    });
    this.listen(NATIVE_EVENT.sessionInvalidated, (p) => {
      this.logger?.warn('Native session invalidated', { reason: p.reason });
      // The service revoked/expired the token while the link itself may be fine, so the connection state
      // is left to `halConnectionState`. The bridge dropped the token: do not push the dead one again, and
      // treat it like a rejected token (same as a token the WebSocket session reports as rejected), so the
      // TokenManager renews it or turns `expired`. Subscriptions are owned natively and come back by
      // themselves once a valid token has been pushed.
      this.pushedToken = null;
      const dead = this.token;
      if (dead === null) return;
      this.invalidatedToken = dead;
      for (const h of [...this.rejectedHandlers]) this.safely(() => h(dead), 'Token-rejected handler threw');
    });

    this.listen(NATIVE_EVENT.subscriptionState, (p) => {
      for (const h of [...this.subscriptionHandlers]) this.safely(() => h(p), 'Subscription-state handler threw');
    });

    this.ready = this.start();
    // The rejection is surfaced to whoever awaits `ready`; do not also report it as unhandled.
    this.ready.catch(() => undefined);
  }

  private async start(): Promise<string> {
    let id: string;
    try {
      id = await this.bridge.createClient(this.createOptions);
    } catch (e) {
      throw mapNativeError(e);
    }
    this.clientIdValue = id;
    if (this.disposed) {
      // Released before the native session existed: close it right away.
      await this.closeNative(id);
      return id;
    }
    try {
      this.applyState(await this.bridge.getConnectionState(id));
    } catch (e) {
      this.logger?.warn('Could not read the initial native connection state', e);
    }
    return id;
  }

  /** True once the last user released the session and it was closed; it cannot be revived. */
  get isDisposed(): boolean {
    return this.disposed;
  }

  /** The bridge client id, once known (events for other clients are ignored until then). */
  get bridgeClientId(): string | null {
    return this.clientIdValue;
  }

  get connectionState(): ConnectionState {
    return this._connectionState;
  }

  /** A fresh request id, unique within this client. */
  newRequestId(): string {
    return `req_${++this.nextRequest}`;
  }

  // --- subscriptions to the demultiplexed streams ---

  onEvent(handler: (payload: NativeHalEventPayload) => void): () => void {
    this.eventHandlers.push(handler);
    return () => {
      this.eventHandlers = this.eventHandlers.filter((h) => h !== handler);
    };
  }

  /** Progress of the remote part of hybrid subscriptions (native `halSubscriptionState`). */
  onSubscriptionState(handler: (payload: NativeSubscriptionStatePayload) => void): () => void {
    this.subscriptionHandlers.push(handler);
    return () => {
      this.subscriptionHandlers = this.subscriptionHandlers.filter((h) => h !== handler);
    };
  }

  onConnectionStateChange(handler: ConnectionStateHandler): () => void {
    this.stateHandlers.push(handler);
    return () => {
      this.stateHandlers = this.stateHandlers.filter((h) => h !== handler);
    };
  }

  /** The service accepted the pushed token (native `halAuthState: authenticated`). */
  onTokenAccepted(handler: (token: string) => void): () => void {
    this.acceptedHandlers.push(handler);
    return () => {
      this.acceptedHandlers = this.acceptedHandlers.filter((h) => h !== handler);
    };
  }

  /** The service rejected the pushed token (native `halAuthState: rejected`). */
  onTokenRejected(handler: (token: string) => void): () => void {
    this.rejectedHandlers.push(handler);
    return () => {
      this.rejectedHandlers = this.rejectedHandlers.filter((h) => h !== handler);
    };
  }

  /** Applies a state reported by the bridge (also used after `connect`/`disconnect`). Duplicates are dropped. */
  applyState(native: NativeConnectionState | string, reason?: string, error?: string): void {
    const state = mapNativeConnectionState(native);
    if (state === this._connectionState && error === undefined) return;
    this._connectionState = state;
    const event: ConnectionStateEvent = { state };
    if (reason !== undefined && (REASONS as readonly string[]).includes(reason)) event.reason = reason as DisconnectReason;
    if (error !== undefined) event.error = new Error(error);
    for (const h of [...this.stateHandlers]) this.safely(() => h(event), 'Connection-state handler threw');
    if (state === 'connected' && this.token !== null && this.pushedToken === null && this.token !== this.invalidatedToken) this.pushToken();
  }

  // --- token ---

  /** Records the token JS holds and pushes it down to the native session (deduplicated, in order). */
  setToken(token: string): void {
    if (this.disposed || token === this.token) return;
    this.token = token;
    this.pushToken();
  }

  getToken(): string | null {
    return this.token;
  }

  /**
   * Resolves when the token JS holds has reached the bridge (never rejects). Re-pushes whenever the
   * bridge is known not to have it — an earlier push failed, or the session was invalidated — so a
   * transient failure heals on the next command/subscription.
   */
  flushToken(): Promise<void> {
    if (!this.disposed && this.token !== null && this.token !== this.pushedToken && this.token !== this.invalidatedToken) this.pushToken();
    return this.tokenPush;
  }

  private pushToken(): void {
    this.tokenPush = this.tokenPush.then(async () => {
      const token = this.token;
      if (token === null || token === this.pushedToken || token === this.invalidatedToken || this.disposed) return;
      try {
        const id = await this.ready;
        await this.bridge.setToken(id, token);
        this.pushedToken = token;
      } catch (e) {
        this.logger?.warn('Pushing the token to the native session failed', e);
      }
    });
  }

  // --- lifecycle ---

  acquire(): this {
    this.users++;
    return this;
  }

  release(): void {
    this.users = Math.max(0, this.users - 1);
    if (this.users === 0) this.dispose();
  }

  /** Removes the bridge listeners and closes the native session. Idempotent. */
  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    this.token = null;
    this.eventHandlers = [];
    this.stateHandlers = [];
    this.subscriptionHandlers = [];
    this.rejectedHandlers = [];
    this.acceptedHandlers = [];

    const handles = this.listenerHandles;
    this.listenerHandles = [];
    const removed = Promise.all(
      handles.map(async (h) => {
        try {
          await (await h)?.remove();
        } catch (e) {
          this.logger?.warn('Removing a native listener failed', e);
        }
      }),
    );

    const id = this.clientIdValue;
    // If createClient is still pending, `start` closes the session when it resolves.
    const closing = id !== null ? this.closeNative(id) : this.ready.then(() => undefined, () => undefined);
    void Promise.all([removed, closing]).then(() => this.resolveClosed());
  }

  private async closeNative(id: string): Promise<void> {
    try {
      await this.bridge.closeClient(id);
    } catch (e) {
      this.logger?.warn('closeClient failed', e);
    }
  }

  private listen<E extends NativeEventName>(name: E, handler: (payload: NativeEventPayloads[E]) => void): void {
    const filtered = (payload: NativeEventPayloads[E]) => {
      if (this.disposed || this.clientIdValue === null || payload?.clientId !== this.clientIdValue) return;
      handler(payload);
    };
    const failed = (e: unknown) => {
      this.logger?.error(`Registering the native '${name}' listener failed`, e);
      return undefined;
    };
    try {
      this.listenerHandles.push(Promise.resolve(this.bridge.addListener(name, filtered)).catch(failed));
    } catch (e) {
      this.listenerHandles.push(Promise.resolve(failed(e)));
    }
  }

  private safely(fn: () => void, message: string): void {
    try {
      fn();
    } catch (e) {
      this.logger?.error(message, e);
    }
  }
}
