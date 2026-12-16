import type {
  ICommandTransport,
  ExecuteOptions,
  CommandMeta,
  ILogger,
} from '@kduma-autoid/hal-client-common';
import { HalError, HalTimeoutError } from '@kduma-autoid/hal-client-common';
import { mapNativeError } from './native-errors.js';
import type { NativeSession } from './native-session.js';

/**
 * Executes commands through the bridge. Local routes need no token ({@link requiresAuth} asks the
 * bridge), tokens are pushed down with {@link setToken}, and `ExecuteOptions.signal` cancels the
 * request on the device.
 */
export class NativeCommandTransport implements ICommandTransport {
  private rejectedHandlers: Array<(token: string) => void> = [];
  private readonly removeRejected: () => void;
  private readonly removeAccepted: () => void;
  private acceptedHandlers: Array<(token: string) => void> = [];
  private released = false;

  constructor(
    private readonly session: NativeSession,
    private readonly logger?: ILogger,
  ) {
    session.acquire();
    this.removeAccepted = session.onTokenAccepted((token) => {
      for (const h of [...this.acceptedHandlers]) h(token);
    });
    this.removeRejected = session.onTokenRejected((token) => {
      for (const h of [...this.rejectedHandlers]) {
        try {
          h(token);
        } catch (e) {
          this.logger?.error('Token-rejected handler threw', e);
        }
      }
    });
  }

  setToken(token: string): void {
    this.session.setToken(token);
  }

  getToken(): string | null {
    return this.session.getToken();
  }

  /**
   * Asks the bridge whether `method` needs a token: `false` for local routes, `'optional'` for methods with
   * a token-free answer (`system.describe` / `system.status` with embedded plugins: the offline catalog; a token
   * gives the merged online one), else `true`. Events use `'partial'` for hybrid patterns, see the event transport.
   */
  async requiresAuth(method: string): Promise<boolean | 'optional'> {
    const id = await this.session.ready;
    try {
      const requirement = await this.session.bridge.authRequirement(id, method, 'method');
      return requirement === 'none' ? false : requirement === 'partial' ? 'optional' : true;
    } catch (e) {
      throw mapNativeError(e);
    }
  }

  onTokenAccepted(handler: (token: string) => void): () => void {
    this.acceptedHandlers.push(handler);
    return () => {
      this.acceptedHandlers = this.acceptedHandlers.filter((h) => h !== handler);
    };
  }

  onTokenRejected(handler: (token: string) => void): () => void {
    this.rejectedHandlers.push(handler);
    return () => {
      this.rejectedHandlers = this.rejectedHandlers.filter((h) => h !== handler);
    };
  }

  async execute<T = unknown>(method: string, params?: unknown, options?: ExecuteOptions): Promise<T> {
    const signal = options?.signal;
    const cancelled = () => new HalError('cancelled', 'Request cancelled');
    if (signal?.aborted) throw cancelled();

    const bridge = this.session.bridge;
    let aborted = false;
    let sent: { id: string; requestId: string } | null = null;
    const cancelNative = () => {
      if (sent !== null) {
        const { id, requestId } = sent;
        void bridge.cancel(id, requestId).catch((e: unknown) => this.logger?.warn('Cancelling a request failed', e));
      }
    };
    // Attached before any await: an abort during `ready`/token push must not be lost.
    const onAbort = () => {
      aborted = true;
      cancelNative();
    };
    signal?.addEventListener('abort', onAbort, { once: true });

    let timer: ReturnType<typeof setTimeout> | undefined;
    const guard = new Promise<never>((_, reject) => {
      timer = setTimeout(() => {
        // The caller is told it timed out: whatever is still stalled (ready, token push) must not reach the device later.
        aborted = true;
        cancelNative();
        reject(new HalTimeoutError(`Native command '${method}' timed out after ${this.session.commandGuardMs}ms`));
      }, this.session.commandGuardMs);
    });
    guard.catch(() => undefined);

    const run = async (): Promise<T> => {
      const id = await this.session.ready;
      if (aborted) throw cancelled();
      // The token must be in the native session before the call (it is a no-op without one).
      await this.session.flushToken();
      // Last chance to stop before the command reaches the device (it may e.g. print).
      if (aborted) throw cancelled();
      const requestId = this.session.newRequestId();
      sent = { id, requestId };
      this.logger?.debug('Executing method', { method, requestId });
      const response = await bridge.execute(id, requestId, method, params ?? {});
      const meta: CommandMeta = {};
      if (response.provider !== undefined) meta.provider = response.provider;
      if (response.sourceId !== undefined) meta.sourceId = response.sourceId;
      if (response.local !== undefined) meta.local = response.local;
      options?.onMeta?.(meta);
      return response.result as T;
    };
    const running = run();
    running.catch(() => undefined);

    try {
      return await Promise.race([running, guard]);
    } catch (e) {
      throw mapNativeError(e);
    } finally {
      clearTimeout(timer);
      signal?.removeEventListener('abort', onAbort);
    }
  }

  dispose(): void {
    if (this.released) return;
    this.released = true;
    this.rejectedHandlers = [];
    this.removeRejected();
    this.removeAccepted();
    this.acceptedHandlers = [];
    this.session.release();
  }
}
