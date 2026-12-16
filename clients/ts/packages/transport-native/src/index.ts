export type {
  NativeHalBridge,
  NativeConnectionState,
  NativeAuthState,
  NativeEventName,
  NativeEventPayloads,
  NativeHalEventPayload,
  NativeConnectionStatePayload,
  NativeAuthStatePayload,
  NativeSessionInvalidatedPayload,
  NativeListenerHandle,
  NativeCreateClientOptions,
  NativeTokenRequest,
  NativeTokenResult,
  NativeExecuteResult,
  NativeAuthTarget,
  NativeAuthRequirement,
  NativeSubscriptionStatePayload,
  NativeRemoteSubscriptionState,
} from './native-hal-bridge.js';
export { NATIVE_EVENT } from './native-hal-bridge.js';

export { mapNativeError, NATIVE_CONNECTION_ERROR_CODES, NATIVE_TIMEOUT_ERROR_CODES } from './native-errors.js';
export { NativeSession, mapNativeConnectionState, GUARD_GRACE_MS } from './native-session.js';
export type { NativeSessionOptions } from './native-session.js';
export { NativeConnection } from './native-connection.js';
export { NativeAuthTransport } from './native-auth-transport.js';
export { NativeCommandTransport } from './native-command-transport.js';
export { NativeEventTransport } from './native-event-transport.js';
export { createNativeHalClient } from './create-native-hal-client.js';
