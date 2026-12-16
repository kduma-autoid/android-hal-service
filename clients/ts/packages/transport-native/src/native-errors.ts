import { HalConnectionError, HalError, HalTimeoutError, HalTransportError } from '@kduma-autoid/hal-client-common';

/** Bridge-level codes meaning "the link to the HAL Service is not usable" (-> `HalConnectionError`). */
export const NATIVE_CONNECTION_ERROR_CODES: readonly string[] = [
  'service_unavailable',
  'service_not_installed',
  'not_connected',
  'binder_died',
  'session_invalidated',
  'connection_failed',
];

/** Bridge-level codes meaning the bridge itself gave up waiting (-> `HalTimeoutError`). */
export const NATIVE_TIMEOUT_ERROR_CODES: readonly string[] = ['request_timeout', 'bridge_timeout'];

/**
 * Turns whatever a native bridge rejected with into the SDK's error classes, so that auth recovery
 * (`isAuthError`, `TOKEN_DENIAL_CODES`) works unchanged:
 * - already an SDK error: returned as is;
 * - `{ code, message }` with a link code: `HalConnectionError`; with a bridge timeout code: `HalTimeoutError`;
 * - any other string `code` (the HAL codes: `unauthorized`, `forbidden`, `user_denied`, `cancelled`, ...):
 *   `HalError(code, message)`;
 * - everything else: `HalTransportError`.
 */
export function mapNativeError(error: unknown): Error {
  if (error instanceof HalError || error instanceof HalTransportError) return error;
  if (typeof error === 'object' && error !== null) {
    const { code, message } = error as { code?: unknown; message?: unknown };
    const text = typeof message === 'string' && message !== '' ? message : undefined;
    if (typeof code === 'string' && code !== '') {
      if (NATIVE_CONNECTION_ERROR_CODES.includes(code)) {
        return new HalConnectionError(text ?? `HAL link unavailable (${code})`, error);
      }
      if (NATIVE_TIMEOUT_ERROR_CODES.includes(code)) return new HalTimeoutError(text);
      return new HalError(code, text ?? code);
    }
    return new HalTransportError(text ?? 'Native bridge call failed', error);
  }
  if (typeof error === 'string') return new HalTransportError(error);
  return new HalTransportError('Native bridge call failed', error);
}
