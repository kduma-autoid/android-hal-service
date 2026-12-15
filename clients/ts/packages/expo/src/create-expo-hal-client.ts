import { Platform } from 'expo';
import type { HalClient, HalClientOptions } from '@kduma-autoid/hal-client';
import { createWebHalClient } from '@kduma-autoid/hal-client/web';
import type { WebHalClientOverrides } from '@kduma-autoid/hal-client/web';
import { createNativeHalClient } from '@kduma-autoid/hal-client-transport-native';
import type { NativeHalBridge } from '@kduma-autoid/hal-client-transport-native';
import { HalNativeModuleMissingError, HalNotSupportedError } from './errors.js';
import { getExpoHalBridge } from './expo-hal-bridge.js';
import { loadHalClientModule } from './native-module.js';

/** Seams for tests and advanced setups. */
export interface ExpoHalClientOverrides extends WebHalClientOverrides {
  /** Force the platform instead of reading `Platform.OS`. */
  platform?: string;
  /** Use this bridge instead of the Android `HalClient` module (Android only). */
  bridge?: NativeHalBridge;
}

function androidBridge(): NativeHalBridge {
  try {
    return getExpoHalBridge(loadHalClientModule);
  } catch (e) {
    throw new HalNativeModuleMissingError(e);
  }
}

/**
 * Creates a HAL client for the current Expo platform:
 * - **android**: `createNativeHalClient` over the `HalClient` Expo module (embedded plugins, local routing
 *   and the HAL Service through Binder). Needs a development build or production APK, not Expo Go.
 * - **web**: `createWebHalClient` (HTTP for commands, WebSocket for events) against `baseUrl`/`host`/`port`.
 * - anything else (iOS, ...): throws {@link HalNotSupportedError}.
 *
 * The platform check happens at call time and the native module is only touched on Android, so the same
 * code bundles and runs on every platform.
 */
export function createExpoHalClient(options: HalClientOptions, overrides?: ExpoHalClientOverrides): HalClient {
  const os = overrides?.platform ?? Platform.OS;
  if (os === 'android') return createNativeHalClient(overrides?.bridge ?? androidBridge(), options);
  if (os === 'web') return createWebHalClient(options, overrides);
  throw new HalNotSupportedError(os);
}
