import { requireNativeModule } from 'expo';

/** Name under which the Android module registers itself (`Name("HalClient")` in `HalClientModule.kt`). */
export const NATIVE_MODULE_NAME = 'HalClient';

/**
 * Event channel payload. The native module forwards the bridge's JSON text untouched (it is the
 * bridge that serialises, the module stays thin), so every event is `{ json: '<payload JSON>' }`.
 */
export interface NativeEventEnvelope {
  json: string;
}

/** The subset of Expo's `EventSubscription` this package needs. */
export interface NativeSubscription {
  remove(): void;
}

/**
 * The surface of the Android `HalClient` Expo module (see `android/.../HalClientModule.kt`). Everything
 * that is not a plain string/boolean/list crosses as JSON text: options, token requests, params and the
 * results. `closeAll` is not part of the `NativeHalBridge` contract; it exists to drop clients left over
 * from a previous JS context.
 */
export interface HalClientNativeModule {
  createClient(optionsJson: string): Promise<string>;
  closeClient(clientId: string): Promise<void>;
  closeAll(): Promise<void>;
  connect(clientId: string): Promise<void>;
  disconnect(clientId: string, permanent: boolean): Promise<void>;
  getConnectionState(clientId: string): Promise<string>;
  requestToken(clientId: string, requestJson: string): Promise<string>;
  setToken(clientId: string, token: string | null): Promise<void>;
  execute(clientId: string, requestId: string, method: string, paramsJson: string | null): Promise<string>;
  cancel(clientId: string, requestId: string): Promise<void>;
  subscribe(clientId: string, patterns: string[]): Promise<void>;
  unsubscribe(clientId: string, patterns: string[]): Promise<void>;
  authRequirement(clientId: string, name: string, target: string): Promise<string>;
  addListener(eventName: string, listener: (event: NativeEventEnvelope) => void): NativeSubscription;
}

/** Resolves the native module; throws Expo's "Cannot find native module" outside a development build. */
export function loadHalClientModule(): HalClientNativeModule {
  return requireNativeModule<HalClientNativeModule>(NATIVE_MODULE_NAME);
}
