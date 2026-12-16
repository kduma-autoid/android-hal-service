import type { ITokenAware } from './token-aware.js';
import type { ExecuteOptions } from '../types/command.js';

export interface ICommandTransport extends ITokenAware {
  /**
   * Executes a command and returns the result body. Pass {@link ExecuteOptions.onMeta} to also
   * observe response metadata (e.g. the handling provider) without changing the return value.
   */
  execute<T = unknown>(method: string, params?: unknown, options?: ExecuteOptions): Promise<T>;
  /**
   * Optional: whether `method` needs a valid token. `HalClient` only calls `ensureValidToken()`
   * for methods that do — e.g. local routes of the native bridge need none. Absent = `true`.
   *
   * - `false`: no token; the call goes straight to the transport.
   * - `true`: a valid token first (renewed when it can be), then the call, renewed and retried once when the
   *   service rejects it.
   * - `'optional'`: use or renew a token if it can be had silently (a service key or `autoRequestToken`),
   *   never fail for lack of one. The method has a token-free answer, e.g. the offline device catalog of the
   *   native bridge; a token only makes the answer richer (the merged online catalog). The client never
   *   opens a consent dialog, never marks the token expired and never retries for such a call.
   */
  requiresAuth?(method: string): boolean | 'optional' | Promise<boolean | 'optional'>;
  /**
   * Optional: reports that the service rejected a token outside of a command — e.g. a WebSocket
   * re-authenticating after a reconnect. `token` is the one that was rejected.
   */
  onTokenRejected?(handler: (token: string) => void): () => void;
  /**
   * Optional: reports that the service accepted `token` outside of a command (e.g. a WebSocket
   * `authenticate` succeeded). Lets the client treat the token as proven good.
   */
  onTokenAccepted?(handler: (token: string) => void): () => void;
  dispose(): void;
}
