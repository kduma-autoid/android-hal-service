export { createCapacitorHalClient } from './factory.js';
export type { CapacitorHalClientOverrides } from './factory.js';
export { HalNotSupportedError } from './errors.js';
export { HalClientNative } from './plugin.js';
export { HAL_PLUGIN_NAME } from './definitions.js';
export type { HalClientPlugin } from './definitions.js';
export { createCapacitorBridge, normalizeCapacitorError } from './bridge.js';
export type { CapacitorBridge } from './bridge.js';

// Low-level building blocks, for assembling a client by hand.
export * from '@kduma-autoid/hal-client-common';
export * from '@kduma-autoid/hal-client-transport-native';
export * from '@kduma-autoid/hal-client-transport-http';
export * from '@kduma-autoid/hal-client-transport-ws';
export { HalClient, TokenManager } from '@kduma-autoid/hal-client';
export type { HalClientOptions } from '@kduma-autoid/hal-client';
export { createWebHalClient } from '@kduma-autoid/hal-client/web';
export type { WebHalClientOverrides } from '@kduma-autoid/hal-client/web';
