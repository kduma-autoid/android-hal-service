import type { EventHandler } from '../types/event.js';
import type { ITokenAware } from './token-aware.js';

export interface IEventTransport extends ITokenAware {
  subscribe(events: string[]): Promise<void>;
  unsubscribe(events: string[]): Promise<void>;
  /**
   * Optional: whether subscribing to `pattern` needs a valid token (absent = `true`).
   * - `true`: `HalClient` obtains/validates the token first.
   * - `false`: no token needed (purely local pattern); the check is skipped.
   * - `'partial'`: hybrid pattern — the local part needs no token, the remote part does. `HalClient`
   *   subscribes immediately, and in the background obtains a token only if it can be had
   *   automatically (service key or auto-renewable); with `autoRequestToken` that may open the consent dialog,
   *   otherwise it never asks the user.
   */
  requiresAuth?(pattern: string): boolean | 'partial' | Promise<boolean | 'partial'>;
  /** Optional: the service rejected a token on this channel (e.g. WebSocket re-authentication). */
  onTokenRejected?(handler: (token: string) => void): () => void;
  /** Optional: the service accepted `token` on this channel (e.g. WebSocket authenticate succeeded). */
  onTokenAccepted?(handler: (token: string) => void): () => void;
  on<T = unknown>(pattern: string, handler: EventHandler<T>): () => void;
  off(pattern: string): void;
  dispose(): void;
}
