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
} from '@kduma-autoid/hal-client-transport-native';
import type { HalClientPlugin } from './definitions.js';

/**
 * Capacitor's own rejection codes (`CapacitorException`, `PluginCall.unimplemented()/unavailable()`)
 * mapped to the bridge codes `mapNativeError` understands: the plugin is missing or cannot run, so
 * the link to the HAL is unusable (-> `HalConnectionError`). Every other code (the `BridgeErrors`
 * strings the native side sets through `call.reject(message, code)`) passes through unchanged.
 */
const CAPACITOR_CODE_MAP: Readonly<Record<string, string>> = {
  UNIMPLEMENTED: 'connection_failed',
  UNAVAILABLE: 'connection_failed',
};

/**
 * Turns whatever the Capacitor runtime rejected with into an `Error` that carries the contract
 * `{ code, message }`. Capacitor rejects with an object `{ message, code?, data? }` (or a
 * `CapacitorException`); anything without a string `code` is returned as is and ends up as a
 * `HalTransportError` in `mapNativeError`.
 */
export function normalizeCapacitorError(error: unknown): unknown {
  if (typeof error !== 'object' || error === null) return error;
  const { code, message } = error as { code?: unknown; message?: unknown };
  if (typeof code !== 'string' || code === '') return error;
  const mapped = CAPACITOR_CODE_MAP[code] ?? code;
  if (mapped === code && error instanceof Error) return error;
  const text = typeof message === 'string' && message !== '' ? message : mapped;
  return Object.assign(new Error(text), { code: mapped, cause: error });
}

/**
 * Plugin objects whose stale native clients have been (or are being) closed. Keyed by plugin object:
 * a WebView reload keeps the native plugin instance (and its clients, with Binder connections and
 * subscriptions) alive while the JS context starts over, so the first bridge of a JS context must
 * close them. A second bridge over the same plugin in the same context must NOT, it would close the
 * first one's live clients.
 */
const resetByPlugin = new WeakMap<object, Promise<void>>();

export interface CapacitorBridge extends NativeHalBridge {
  /** Settles once the one-time `closeAll` for this plugin in this JS context has finished (rejects if it failed). */
  readonly ready: Promise<void>;
}

/**
 * `NativeHalBridge` over the `HalClient` Capacitor plugin.
 *
 * - Every call (except `addListener`) waits for the one-time `closeAll`, started when the first
 *   bridge for the plugin is created, so a client created here can never be closed by it. If that
 *   `closeAll` rejects, the error surfaces on the call and the next bridge/call retries it.
 * - Capacitor rejections are normalised with {@link normalizeCapacitorError}.
 * - `addListener` returns Capacitor's promise-based handle; native events are bridge-wide, JS
 *   filters by bridge `clientId`.
 */
export function createCapacitorBridge(plugin: HalClientPlugin): CapacitorBridge {
  const ensureReset = (): Promise<void> => {
    let reset = resetByPlugin.get(plugin);
    if (!reset) {
      reset = Promise.resolve()
        .then(() => plugin.closeAll())
        .catch((e) => {
          resetByPlugin.delete(plugin); // retry on the next call instead of caching the failure
          throw normalizeCapacitorError(e);
        });
      resetByPlugin.set(plugin, reset);
    }
    return reset;
  };
  const ready = ensureReset();
  ready.catch(() => undefined); // the failure is reported by the first call, not as an unhandled rejection

  const call = async <T>(fn: () => Promise<T>): Promise<T> => {
    await ensureReset();
    try {
      return await fn();
    } catch (e) {
      throw normalizeCapacitorError(e);
    }
  };

  return {
    ready,

    async createClient(options: NativeCreateClientOptions): Promise<string> {
      const created = await call(() => plugin.createClient(options));
      if (typeof created?.clientId !== 'string' || created.clientId === '') {
        throw Object.assign(new Error('createClient returned no bridge client id'), { code: 'internal_error' });
      }
      return created.clientId;
    },

    closeClient: (clientId) => call(() => plugin.closeClient({ clientId })),

    connect: (clientId) => call(() => plugin.connect({ clientId })),

    disconnect: (clientId, permanent) =>
      call(() => plugin.disconnect(permanent === undefined ? { clientId } : { clientId, permanent })),

    async getConnectionState(clientId: string): Promise<NativeConnectionState> {
      return (await call(() => plugin.getConnectionState({ clientId }))).state;
    },

    requestToken: (clientId: string, request: NativeTokenRequest): Promise<NativeTokenResult> =>
      call(() => plugin.requestToken({ clientId, request })),

    setToken: (clientId, token) => call(() => plugin.setToken({ clientId, token })),

    execute(clientId, requestId, method, params): Promise<NativeExecuteResult> {
      const paramsJson = params === undefined ? undefined : JSON.stringify(params);
      return call(() =>
        plugin.execute(
          paramsJson === undefined ? { clientId, requestId, method } : { clientId, requestId, method, paramsJson },
        ),
      );
    },

    cancel: (clientId, requestId) => call(() => plugin.cancel({ clientId, requestId })),

    subscribe: (clientId, patterns) => call(() => plugin.subscribe({ clientId, patterns })),

    unsubscribe: (clientId, patterns) => call(() => plugin.unsubscribe({ clientId, patterns })),

    async authRequirement(clientId: string, name: string, target: NativeAuthTarget): Promise<NativeAuthRequirement> {
      return (await call(() => plugin.authRequirement({ clientId, name, target }))).requirement;
    },

    addListener<E extends NativeEventName>(
      eventName: E,
      handler: (payload: NativeEventPayloads[E]) => void,
    ): Promise<NativeListenerHandle> {
      return Promise.resolve(plugin.addListener(eventName, handler)).catch((e) => {
        throw normalizeCapacitorError(e);
      });
    },
  };
}
