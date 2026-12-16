export { createExpoHalClient } from './create-expo-hal-client.js';
export type { ExpoHalClientOverrides } from './create-expo-hal-client.js';
export { ExpoHalBridge, getExpoHalBridge, toBridgeError } from './expo-hal-bridge.js';
export { loadHalClientModule, NATIVE_MODULE_NAME } from './native-module.js';
export type { HalClientNativeModule, NativeEventEnvelope, NativeSubscription } from './native-module.js';
export { HalNativeModuleMissingError, HalNotSupportedError } from './errors.js';

// Low-level building blocks, for assembling a client by hand.
export { HalClient } from '@kduma-autoid/hal-client';
export type { HalClientOptions } from '@kduma-autoid/hal-client';
export { createWebHalClient } from '@kduma-autoid/hal-client/web';
export * from '@kduma-autoid/hal-client-transport-native';
export * from '@kduma-autoid/hal-client-transport-http';
export * from '@kduma-autoid/hal-client-transport-ws';
export * from '@kduma-autoid/hal-client-common';
