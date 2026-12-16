export interface TokenRequest {
  clientId: string;
  /**
   * Signed service key (JWT) issued by the developer portal.
   *
   * A key restricted to `origins` can only be redeemed by a client that sends an `Origin` header, which a
   * browser always does on `POST /api/token` and on the WebSocket handshake. A Node or React Native HTTP
   * client sends none and gets `restriction_mismatch`: it needs a key without an `origins` restriction.
   * `Origin` only protects against other websites in a browser (a non-browser client can forge it), so
   * keep the key itself secret.
   */
  serviceKey?: string;
  requestedPermissions?: string[];
}

export interface TokenResult {
  token: string;
  permissions: string[];
  expiresAt?: number;
}

/**
 * Where the client's authorization stands:
 * - `unauthenticated` — no token yet (or cleared);
 * - `authenticated` — a token the service accepts as far as the client knows;
 * - `refreshing` — a new token is being obtained automatically (service key / `autoRequestToken`);
 * - `expired` — the service rejected the token (expired or revoked) and it cannot be renewed
 *   automatically: the app should call `requestToken()` (which may show the permission dialog);
 * - `denied` — the last token request was refused (`user_denied`, `invalid_key`, `key_expired`,
 *   `restriction_mismatch`).
 */
export type AuthState = 'unauthenticated' | 'authenticated' | 'refreshing' | 'expired' | 'denied';

export type AuthStateHandler = (state: AuthState) => void;
