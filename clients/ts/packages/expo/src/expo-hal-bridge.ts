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
import type { HalClientNativeModule, NativeEventEnvelope, NativeSubscription } from './native-module.js';

/** Error shape the transports understand (`mapNativeError` reads `code` and `message`). */
export interface CodedBridgeError extends Error {
  code: string;
}

// Expo wraps every native rejection as "Call to function 'HalClient.execute' has been rejected.\n→ Caused by: <message>".
const EXPO_DECORATION = /^Call to function '[^']*' has been rejected\.\s*\n?(?:→ Caused by: )?/;

/**
 * Normalises what an Expo native call rejected with to `{ code, message }`: the code is the bridge's own
 * (`CodedException(code, ...)` on the Kotlin side) and Expo's "has been rejected" prefix is removed so
 * the message is the one the bridge wrote. Anything without a string code is passed through unchanged
 * (`mapNativeError` turns it into a `HalTransportError`).
 */
export function toBridgeError(error: unknown): unknown {
  if (typeof error !== 'object' || error === null) return error;
  const { code, message } = error as { code?: unknown; message?: unknown };
  if (typeof code !== 'string' || code === '') return error;
  const text = typeof message === 'string' ? message.replace(EXPO_DECORATION, '') : '';
  const out = new Error(text !== '' ? text : code) as CodedBridgeError;
  out.code = code;
  return out;
}

async function call<T>(promise: Promise<T>): Promise<T> {
  try {
    return await promise;
  } catch (e) {
    throw toBridgeError(e);
  }
}

function parseJson<T>(text: string, what: string): T {
  try {
    return JSON.parse(text) as T;
  } catch {
    const err = new Error(`Native bridge returned invalid JSON for ${what}`) as CodedBridgeError;
    err.code = 'internal_error';
    throw err;
  }
}

interface ListenerEntry {
  handlers: Set<(payload: never) => void>;
  subscription: NativeSubscription;
}

/**
 * `NativeHalBridge` over the Android `HalClient` Expo module.
 *
 * - Method arguments that are objects travel as JSON text and results are parsed here, so the Kotlin side
 *   passes the bridge's strings through without any marshalling of its own.
 * - Rejections are normalised by {@link toBridgeError}.
 * - One native listener per event name, fanned out to every JS listener (each `NativeSession` filters
 *   by its own bridge `clientId`).
 * - **Reset on load**: the constructor asks the module to `closeAll()`, so native clients left over from a
 *   previous JS context (Fast Refresh, reload) do not leak; `createClient` waits for it. Create one
 *   instance per JS context ({@link getExpoHalBridge}); a second one would close the first one's clients.
 */
export class ExpoHalBridge implements NativeHalBridge {
  private readonly listeners = new Map<string, ListenerEntry>();
  private readonly reset: Promise<void>;

  constructor(private readonly module: HalClientNativeModule) {
    // A failed reset only means there was nothing (or nothing we could close) to clean up.
    this.reset = (async () => {
      try {
        await this.module.closeAll();
      } catch {
        // see above
      }
    })();
  }

  async createClient(options: NativeCreateClientOptions): Promise<string> {
    await this.reset;
    return call(this.module.createClient(JSON.stringify(options)));
  }

  closeClient(clientId: string): Promise<void> {
    return call(this.module.closeClient(clientId));
  }

  connect(clientId: string): Promise<void> {
    return call(this.module.connect(clientId));
  }

  disconnect(clientId: string, permanent?: boolean): Promise<void> {
    return call(this.module.disconnect(clientId, permanent === true));
  }

  async getConnectionState(clientId: string): Promise<NativeConnectionState> {
    return (await call(this.module.getConnectionState(clientId))) as NativeConnectionState;
  }

  async requestToken(clientId: string, request: NativeTokenRequest): Promise<NativeTokenResult> {
    const json = await call(this.module.requestToken(clientId, JSON.stringify(request)));
    return parseJson<NativeTokenResult>(json, 'requestToken');
  }

  setToken(clientId: string, token: string | null): Promise<void> {
    return call(this.module.setToken(clientId, token));
  }

  async execute(clientId: string, requestId: string, method: string, params: unknown): Promise<NativeExecuteResult> {
    // `undefined` has no JSON form; the bridge treats null/blank as "no parameters".
    const paramsJson = params === undefined ? null : (JSON.stringify(params) ?? null);
    const json = await call(this.module.execute(clientId, requestId, method, paramsJson));
    return parseJson<NativeExecuteResult>(json, 'execute');
  }

  cancel(clientId: string, requestId: string): Promise<void> {
    return call(this.module.cancel(clientId, requestId));
  }

  subscribe(clientId: string, patterns: string[]): Promise<void> {
    return call(this.module.subscribe(clientId, patterns));
  }

  unsubscribe(clientId: string, patterns: string[]): Promise<void> {
    return call(this.module.unsubscribe(clientId, patterns));
  }

  async authRequirement(clientId: string, name: string, target: NativeAuthTarget): Promise<NativeAuthRequirement> {
    return (await call(this.module.authRequirement(clientId, name, target))) as NativeAuthRequirement;
  }

  addListener<E extends NativeEventName>(
    eventName: E,
    handler: (payload: NativeEventPayloads[E]) => void,
  ): NativeListenerHandle {
    const typed = handler as (payload: never) => void;
    let entry = this.listeners.get(eventName);
    if (entry === undefined) {
      const created: ListenerEntry = {
        handlers: new Set(),
        subscription: this.module.addListener(eventName, (envelope) => this.dispatch(created, envelope)),
      };
      this.listeners.set(eventName, created);
      entry = created;
    }
    const target = entry;
    target.handlers.add(typed);
    let removed = false;
    return {
      remove: () => {
        if (removed) return;
        removed = true;
        target.handlers.delete(typed);
        if (target.handlers.size === 0 && this.listeners.get(eventName) === target) {
          this.listeners.delete(eventName);
          target.subscription.remove();
        }
      },
    };
  }

  private dispatch(entry: ListenerEntry, envelope: NativeEventEnvelope): void {
    if (typeof envelope?.json !== 'string') return;
    let payload: unknown;
    try {
      payload = JSON.parse(envelope.json);
    } catch {
      return; // A malformed event cannot be attributed to a client; drop it.
    }
    for (const handler of [...entry.handlers]) {
      try {
        (handler as (p: unknown) => void)(payload);
      } catch (e) {
        // One failing listener must not starve the others.
        console.error('HAL event listener threw', e);
      }
    }
  }
}

let shared: ExpoHalBridge | null = null;

/**
 * The bridge of this JS context. Created on first use, which also resets the native side; when the JS
 * bundle reloads this module is evaluated afresh, so the next client again starts from a clean slate.
 */
export function getExpoHalBridge(loadModule: () => HalClientNativeModule): ExpoHalBridge {
  if (shared === null) shared = new ExpoHalBridge(loadModule());
  return shared;
}

/** Test seam: forget the shared bridge. */
export function resetSharedExpoHalBridge(): void {
  shared = null;
}
