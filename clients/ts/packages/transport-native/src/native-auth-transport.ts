import type { IAuthTransport, TokenRequest, TokenResult } from '@kduma-autoid/hal-client-common';
import { HalError, HalTimeoutError } from '@kduma-autoid/hal-client-common';
import { mapNativeError } from './native-errors.js';
import type { NativeSession } from './native-session.js';

/**
 * Requests tokens through the bridge. The result is handed back to JS; the `TokenManager` then pushes
 * the token down to the session via the command/event transports' `setToken`.
 */
export class NativeAuthTransport implements IAuthTransport {
  /** Holds no resources of its own, so it does not keep the session alive (`HalClient` never disposes it). */
  constructor(private readonly session: NativeSession) {}

  async requestToken(request: TokenRequest): Promise<TokenResult> {
    // JS guard: the native timeout (consent dialog included) normally fires first; this only catches a
    // bridge that never answers. Never retried automatically.
    let timer: ReturnType<typeof setTimeout> | undefined;
    const guard = new Promise<never>((_, reject) => {
      timer = setTimeout(
        () => reject(new HalTimeoutError(`Native token request timed out after ${this.session.tokenGuardMs}ms`)),
        this.session.tokenGuardMs,
      );
    });
    guard.catch(() => undefined);
    const run = this.request(request);
    run.catch(() => undefined);
    try {
      return await Promise.race([run, guard]);
    } finally {
      clearTimeout(timer);
    }
  }

  private async request(request: TokenRequest): Promise<TokenResult> {
    const id = await this.session.ready;
    let result;
    try {
      result = await this.session.bridge.requestToken(id, {
        clientId: request.clientId,
        ...(request.serviceKey !== undefined && { serviceKey: request.serviceKey }),
        ...(request.requestedPermissions !== undefined && { requestedPermissions: request.requestedPermissions }),
      });
    } catch (e) {
      throw mapNativeError(e);
    }
    if (typeof result?.token !== 'string' || result.token === '') {
      throw new HalError('internal_error', 'The native bridge returned no token');
    }
    const tokenResult: TokenResult = { token: result.token, permissions: result.permissions ?? [] };
    if (result.expiresAt !== undefined && result.expiresAt !== null) tokenResult.expiresAt = result.expiresAt;
    return tokenResult;
  }

  dispose(): void {
    /* nothing to release */
  }
}
