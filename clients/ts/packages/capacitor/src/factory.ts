import { Capacitor } from '@capacitor/core';
import { HalClient } from '@kduma-autoid/hal-client';
import type { HalClientOptions } from '@kduma-autoid/hal-client';
import { createWebHalClient } from '@kduma-autoid/hal-client/web';
import type { WebHalClientOverrides } from '@kduma-autoid/hal-client/web';
import { HalError } from '@kduma-autoid/hal-client-common';
import { createNativeHalClient } from '@kduma-autoid/hal-client-transport-native';
import { createCapacitorBridge } from './bridge.js';
import type { HalClientPlugin } from './definitions.js';
import { HalClientNative } from './plugin.js';

/** Test seams of {@link createCapacitorHalClient}. */
export interface CapacitorHalClientOverrides {
  /** Platform id instead of `Capacitor.getPlatform()` (`android`, `web`, `ios`, ...). */
  platform?: string;
  /** The native plugin instead of the registered `HalClient` proxy. */
  plugin?: HalClientPlugin;
  /** Overrides of the web client (HTTP/WebSocket adapters). */
  web?: WebHalClientOverrides;
}

/**
 * Creates the HAL client for the current Capacitor platform.
 *
 * - `android`: the native bridge. Every call goes through the `HalClient` plugin to the HAL SDK
 *   (embedded plugins run in the app process, the rest over Binder to the HAL Service). Options that
 *   only make sense on the network (`baseUrl`, `host`, WebSocket tuning, ...) are ignored.
 * - `web`: `createWebHalClient`, HTTP for token and commands, WebSocket for events; it needs
 *   `baseUrl`/`host` to reach a HAL Service.
 * - anything else (`ios`): rejected with a `HalError('unsupported_platform')` at creation. The HAL
 *   Service is an Android app.
 */
export function createCapacitorHalClient(
  options: HalClientOptions,
  overrides: CapacitorHalClientOverrides = {},
): HalClient {
  const platform = overrides.platform ?? Capacitor.getPlatform();
  switch (platform) {
    case 'android':
      return createNativeHalClient(createCapacitorBridge(overrides.plugin ?? HalClientNative), options);
    case 'web':
      return createWebHalClient(options, overrides.web);
    default:
      throw new HalError(
        'unsupported_platform',
        `HAL is not available on '${platform}': the Capacitor client supports Android (native bridge) and web (HTTP/WebSocket) only`,
      );
  }
}
