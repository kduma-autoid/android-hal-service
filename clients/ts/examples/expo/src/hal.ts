import { Platform } from 'react-native';
import { createExpoHalClient } from '@kduma-autoid/hal-client-expo';
import type { HalClient } from '@kduma-autoid/hal-client-expo';

export interface HalSettings {
  /** Web only: where the HAL Service's HTTP/WebSocket API listens. Android talks to HAL through the native bridge. */
  baseUrl: string;
  /** Comma separated permission names passed to `requestToken`. */
  permissions: string;
}

export const DEFAULT_SETTINGS: HalSettings = {
  baseUrl: 'http://localhost:8400',
  permissions: 'system',
};

export const CLIENT_ID = 'hal-expo-example';

export function parsePermissions(text: string): string[] {
  return text
    .split(',')
    .map((p) => p.trim())
    .filter((p) => p !== '');
}

/** One client per settings change; `dispose()` it when replaced. */
export function createHalClient(settings: HalSettings): HalClient {
  return createExpoHalClient({
    clientId: CLIENT_ID,
    requestedPermissions: parsePermissions(settings.permissions),
    // Ignored by the native bridge on Android (it binds to the HAL Service itself).
    baseUrl: Platform.OS === 'web' ? settings.baseUrl : undefined,
  });
}
