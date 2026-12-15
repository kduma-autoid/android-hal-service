import type { PluginListenerHandle } from '@capacitor/core';
import type {
  NativeAuthRequirement,
  NativeAuthTarget,
  NativeConnectionState,
  NativeCreateClientOptions,
  NativeEventName,
  NativeEventPayloads,
  NativeExecuteResult,
  NativeTokenRequest,
  NativeTokenResult,
} from '@kduma-autoid/hal-client-transport-native';

/** Capacitor plugin name: `registerPlugin` and `@CapacitorPlugin(name = ...)` must agree. */
export const HAL_PLUGIN_NAME = 'HalClient';

/**
 * The raw `HalClient` Capacitor plugin: one method per `NativeHalBridge` contract method plus
 * `closeAll`. Capacitor call options are always one JSON object and results are objects too, so
 * plain-string results are wrapped (`{ clientId }`, `{ state }`, `{ requirement }`) and `execute`
 * parameters travel as JSON text (`paramsJson`) so that `null`/primitives survive.
 *
 * Apps use {@link createCapacitorHalClient} instead; this interface is exported for custom
 * adapters and tests. Rejections carry `{ code, message }` (see `normalizeCapacitorError`).
 */
export interface HalClientPlugin {
  /** Closes every native client. Called once per JS context before the first use (see `createCapacitorBridge`). */
  closeAll(): Promise<void>;
  /** Business `clientId` + timeouts; resolves with the bridge client id. */
  createClient(options: NativeCreateClientOptions): Promise<{ clientId: string }>;
  closeClient(options: { clientId: string }): Promise<void>;
  connect(options: { clientId: string }): Promise<void>;
  disconnect(options: { clientId: string; permanent?: boolean }): Promise<void>;
  getConnectionState(options: { clientId: string }): Promise<{ state: NativeConnectionState }>;
  requestToken(options: { clientId: string; request: NativeTokenRequest }): Promise<NativeTokenResult>;
  setToken(options: { clientId: string; token: string | null }): Promise<void>;
  execute(options: {
    clientId: string;
    requestId: string;
    method: string;
    /** JSON text of the parameters; omitted when there are none. */
    paramsJson?: string;
  }): Promise<NativeExecuteResult>;
  cancel(options: { clientId: string; requestId: string }): Promise<void>;
  subscribe(options: { clientId: string; patterns: string[] }): Promise<void>;
  unsubscribe(options: { clientId: string; patterns: string[] }): Promise<void>;
  authRequirement(options: {
    clientId: string;
    name: string;
    target: NativeAuthTarget;
  }): Promise<{ requirement: NativeAuthRequirement }>;
  /** Bridge-wide events under the contract names (`halEvent`, `halConnectionState`, ...). */
  addListener<E extends NativeEventName>(
    eventName: E,
    listener: (payload: NativeEventPayloads[E]) => void,
  ): Promise<PluginListenerHandle>;
  removeAllListeners(): Promise<void>;
}
