/**
 * The contract between the JS transports and a native HAL bridge (Expo module / Capacitor plugin,
 * both thin adapters over the Android `hal-client-bridge`).
 *
 * Design rules:
 * - Every JS client instance owns one independent native session, identified by the **bridge
 *   `clientId`** returned from {@link NativeHalBridge.createClient}. It is unrelated to the business
 *   `clientId` ("my-pos-app") used when requesting a token, and every other call carries it.
 * - Everything must be JSON-serialisable (Expo modules and Capacitor plugins marshal plain data), so
 *   command results are wrapped in {@link NativeExecuteResult} (Capacitor results must be objects).
 * - A rejected promise should carry `{ code, message }` (see `mapNativeError`).
 * - The JS `TokenManager` owns the token renewal policy; the native side only keeps the Binder
 *   session and the token JS pushes down with {@link NativeHalBridge.setToken}.
 */

/** Link state as the native side sees it. `unavailable`: no HAL Service to bind to (not installed / disabled). */
export type NativeConnectionState =
  | 'disconnected'
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'unavailable';

export type NativeAuthState = 'unauthenticated' | 'authenticated' | 'rejected';

/** Names of the events the bridge emits through {@link NativeHalBridge.addListener}. */
export const NATIVE_EVENT = {
  /** A HAL event for a subscription: {@link NativeHalEventPayload}. */
  event: 'halEvent',
  /** The link state changed: {@link NativeConnectionStatePayload}. */
  connectionState: 'halConnectionState',
  /** The service accepted or rejected the pushed token: {@link NativeAuthStatePayload}. */
  authState: 'halAuthState',
  /**
   * The native session was lost (service died, bridge reloaded): {@link NativeSessionInvalidatedPayload}.
   * The bridge no longer holds the pushed token; JS treats the held token as rejected (renewal / `expired`), the
   * link state is NOT changed by it. Desired subscriptions are NOT lost: the native engine
   * owns them and re-establishes them once a valid token has been pushed again (JS does not resubscribe).
   */
  sessionInvalidated: 'halSessionInvalidated',
  /** Progress of the remote part of a (hybrid) subscription: {@link NativeSubscriptionStatePayload}. */
  subscriptionState: 'halSubscriptionState',
} as const;

export type NativeEventName = (typeof NATIVE_EVENT)[keyof typeof NATIVE_EVENT];

/** `halEvent`. `source` is the emitting plugin id and travels outside the JSON `data`. */
export interface NativeHalEventPayload {
  clientId: string;
  event: string;
  data: unknown;
  source?: string;
}

/** `halConnectionState`. */
export interface NativeConnectionStatePayload {
  clientId: string;
  state: NativeConnectionState;
  /** `manual` | `error` | `server_close` | `timeout` | `unavailable`; anything else is ignored. */
  reason?: string;
  /** Human-readable cause, when `state` is a failure. */
  error?: string;
}

/** `halAuthState`. `rejected`: the service refused `token` (expired, revoked) — JS decides about renewal. */
export interface NativeAuthStatePayload {
  clientId: string;
  state: NativeAuthState;
  /** The rejected token, when `state === 'rejected'`. */
  token?: string;
}

/** `halSessionInvalidated`: the Binder session is gone; the bridge no longer holds the pushed token. */
export interface NativeSessionInvalidatedPayload {
  clientId: string;
  reason?: string;
}

export type NativeRemoteSubscriptionState = 'pending' | 'active' | 'denied' | 'unavailable';

/**
 * `halSubscriptionState`. A hybrid pattern covers local and remote events: the local part starts at once,
 * the remote part joins after connection and authorization. This reports the remote part, so a denial or
 * an unavailable service never fails the local part.
 */
export interface NativeSubscriptionStatePayload {
  clientId: string;
  pattern: string;
  remote: NativeRemoteSubscriptionState;
  error?: string;
}

export interface NativeEventPayloads {
  halEvent: NativeHalEventPayload;
  halConnectionState: NativeConnectionStatePayload;
  halAuthState: NativeAuthStatePayload;
  halSessionInvalidated: NativeSessionInvalidatedPayload;
  halSubscriptionState: NativeSubscriptionStatePayload;
}

/** Handle returned by {@link NativeHalBridge.addListener}. */
export interface NativeListenerHandle {
  remove(): void | Promise<void>;
}

/** Arguments of {@link NativeHalBridge.createClient}. */
export interface NativeCreateClientOptions {
  /** Business client id (diagnostics/labelling only; token requests carry their own). */
  clientId: string;
  /** Per-command timeout the native engine should apply, in ms (JS `options.timeout`); default is the SDK's 30 s. */
  commandTimeoutMs?: number;
  /** Timeout for token requests (consent dialog included), in ms (JS `options.tokenRequestTimeout`); default 75 s. */
  tokenTimeoutMs?: number;
}

/** Arguments of {@link NativeHalBridge.requestToken}; mirrors the common `TokenRequest`. */
export interface NativeTokenRequest {
  /** Business client id. */
  clientId: string;
  serviceKey?: string;
  requestedPermissions?: string[];
}

/** Same shape as the common `TokenResult`; `expiresAt` is epoch milliseconds. */
export interface NativeTokenResult {
  token: string;
  permissions: string[];
  expiresAt?: number;
}

/** Result of {@link NativeHalBridge.execute}. The result body is wrapped so primitives survive Capacitor. */
export interface NativeExecuteResult {
  result: unknown;
  /** Plugin id of the provider that handled the call. */
  provider?: string;
  /** Concrete executor (e.g. embedded plugin id, or the remote service) that ran the call. */
  sourceId?: string;
  /** `true` if the call ran in the app process (local route), `false` if via the HAL Service. */
  local?: boolean;
}

/** What `authRequirement` is asked about. */
export type NativeAuthTarget = 'method' | 'event';

/**
 * `none`: purely local route, no token. `required`: needs a token. `partial`: for an event pattern a hybrid
 * whose local part needs no token while the remote part does; for a method (`system.describe` /
 * `system.status` of an app with embedded plugins) one with a token-free answer that a token only enriches
 * (the client maps it to `requiresAuth() === 'optional'`).
 */
export type NativeAuthRequirement = 'none' | 'partial' | 'required';

export interface NativeHalBridge {
  /**
   * Creates an independent native session and returns its bridge client id. All other methods take
   * that id as first argument. Adapters unwrap platform wrappers (`{ clientId }`) before returning.
   */
  createClient(options: NativeCreateClientOptions): Promise<string>;

  /**
   * Closes the session: cancels in-flight requests, removes its subscriptions, releases the Binder
   * connection. Must be idempotent. After this no event with that `clientId` may be emitted.
   */
  closeClient(clientId: string): Promise<void>;

  /**
   * Binds to the HAL Service (if a remote route exists). Resolves when the link is usable; rejects
   * (e.g. code `service_unavailable`) when it cannot be established. Local routes work without it.
   */
  connect(clientId: string): Promise<void>;

  /** Drops the link. `permanent` additionally forbids automatic rebinding until `connect` is called. */
  disconnect(clientId: string, permanent?: boolean): Promise<void>;

  /** Current link state — used to initialise JS state, which afterwards follows `halConnectionState`. */
  getConnectionState(clientId: string): Promise<NativeConnectionState>;

  /**
   * Requests a token from the service (permission dialog / service key). The result is returned to JS
   * only; JS then calls {@link setToken}, so the native side never decides about renewal.
   */
  requestToken(clientId: string, request: NativeTokenRequest): Promise<NativeTokenResult>;

  /** Pushes the token JS currently holds down to the session (`null` clears it). */
  setToken(clientId: string, token: string | null): Promise<void>;

  /**
   * Executes `method` (optionally `name@providerId`). `requestId` is chosen by JS, unique per client,
   * and identifies the call for {@link cancel}. Rejects with `{ code, message }`: a HAL error code
   * (`unauthorized`, `device_unavailable`, ...) or a bridge code (see `mapNativeError`).
   */
  execute(clientId: string, requestId: string, method: string, params: unknown): Promise<NativeExecuteResult>;

  /** Cancels an in-flight {@link execute}; the pending call rejects with code `cancelled`. Unknown ids are ignored. */
  cancel(clientId: string, requestId: string): Promise<void>;

  /**
   * Starts delivering events matching `patterns` (`name`, `prefix.*`, `*`, each optionally `@source`) as
   * `halEvent`. The native engine owns the desired subscriptions: it re-establishes them after reconnects
   * AND after a session invalidation (`halSessionInvalidated`), as soon as a valid token has been pushed
   * again. JS keeps its handlers and never resubscribes. For hybrid patterns the local part starts
   * immediately and the remote part's progress is reported through `halSubscriptionState`.
   */
  subscribe(clientId: string, patterns: string[]): Promise<void>;

  /** Stops delivering events for `patterns`. */
  unsubscribe(clientId: string, patterns: string[]): Promise<void>;

  /**
   * Whether the call needs a token, so JS does not demand one for local routes (embedded plugin).
   * `target` says whether `name` is a command method or an event pattern. `partial` means a hybrid
   * subscription for events; for commands it is only used for the shared device catalog methods, whose offline
   * answer needs no token.
   */
  authRequirement(clientId: string, name: string, target: NativeAuthTarget): Promise<NativeAuthRequirement>;

  /**
   * Subscribes to a bridge-wide event stream (all clients share it; JS filters by `clientId`). The
   * handle may be returned synchronously (Expo `EventSubscription`) or as a promise (Capacitor
   * `addListener`); both are accepted.
   */
  addListener<E extends NativeEventName>(
    eventName: E,
    handler: (payload: NativeEventPayloads[E]) => void,
  ): NativeListenerHandle | Promise<NativeListenerHandle>;
}
