import type { ILogger } from '@kduma-autoid/hal-client-common';
import { HalConnectionError, HalError, HalTimeoutError } from '@kduma-autoid/hal-client-common';
import type { WsConnection } from './ws-connection.js';
import type { WsServerMessage } from './types/message.js';

/**
 * Authentication status of the WebSocket session. The server keeps the token per socket, so every
 * new socket starts `unauthenticated` and is authenticated again with the current token.
 */
export type WsAuthStatus = 'unauthenticated' | 'authenticating' | 'authenticated' | 'rejected';

export interface WsSessionOptions {
  /**
   * Timeout for token requests in ms. Without a service key the service shows a permission dialog
   * and waits up to 60 s, so this is longer than a normal request. Default 75000.
   */
  tokenRequestTimeout?: number;
  /**
   * Open the socket on demand: {@link WsSession.whenAuthenticated} (used by event subscriptions)
   * connects a disconnected {@link WsConnection} instead of failing. Default `false`.
   */
  autoConnect?: boolean;
  /** How long {@link WsSession.whenAuthenticated} waits for the session to authenticate, in ms. Default 30000. */
  authTimeout?: number;
}

const DEFAULT_TOKEN_REQUEST_TIMEOUT = 75_000;
const DEFAULT_AUTH_TIMEOUT = 30_000;

/**
 * Owns the authentication of one {@link WsConnection}: holds the current token, authenticates every
 * new socket with it (session hook, order 0 — before event re-subscription at order 10),
 * re-authenticates on token change, and reports tokens the service rejected.
 *
 * Extracted from `WsCommandTransport` so that `WsEventTransport` can work without a command
 * transport (the web client sends commands over HTTP but still needs an authenticated socket for
 * subscriptions). A session can be shared by several transports; it is reference-counted, see
 * {@link acquire}/{@link release}.
 */
export class WsSession {
  readonly connection: WsConnection;
  /** Timeout used for `requestToken` frames. */
  readonly tokenRequestTimeout: number;

  private readonly logger?: ILogger;
  private readonly autoConnect: boolean;
  private readonly authTimeout: number;
  private token: string | null = null;
  private _authStatus: WsAuthStatus = 'unauthenticated';
  private rejectedHandlers: Array<(token: string) => void> = [];
  private acceptedHandlers: Array<(token: string) => void> = [];
  private statusHandlers: Array<(status: WsAuthStatus) => void> = [];
  private readonly removeSessionHook: () => void;
  private readonly removeStateListener: (() => void) | null;
  /** Rejecters of pending {@link whenAuthenticated} waits, so timeout/dispose can remove their listeners. */
  private readonly settleWaiters = new Set<(e: unknown) => void>();
  private users = 0;
  private disposed = false;

  constructor(connection: WsConnection, logger?: ILogger, options?: WsSessionOptions) {
    this.connection = connection;
    this.logger = logger;
    this.tokenRequestTimeout = options?.tokenRequestTimeout ?? DEFAULT_TOKEN_REQUEST_TIMEOUT;
    this.autoConnect = options?.autoConnect ?? false;
    this.authTimeout = options?.authTimeout ?? DEFAULT_AUTH_TIMEOUT;

    // The server keeps the token per socket: every new socket (and every new token) is authenticated
    // first, before anything else may use the connection.
    this.removeSessionHook = connection.addSessionHook(async (send) => {
      const token = this.token;
      if (token === null) return;
      // The outcome only counts while this socket is still the current one: a superseded socket's late
      // response or timeout must not overwrite the status of its successor.
      const socket = connection.socketGeneration;
      const current = () => this.token === token && connection.socketGeneration === socket;
      this.setStatus('authenticating');
      let response: WsServerMessage;
      try {
        response = await send({ type: 'authenticate', token });
      } catch (e) {
        // Transport failure (socket dropped mid-handshake), not a verdict on the token.
        if (current()) this.setStatus('unauthenticated');
        throw e;
      }
      if (response.type === 'error') {
        this.logger?.warn('WebSocket authenticate rejected', { code: response.error.code });
        if (current()) {
          this.setStatus(response.error.code === 'unauthorized' ? 'rejected' : 'unauthenticated');
          if (response.error.code === 'unauthorized') this.notifyRejected(token);
        }
        throw new HalError(response.error.code, response.error.message);
      }
      if (current()) {
        this.setStatus('authenticated');
        this.notify(this.acceptedHandlers, token);
      }
    }, 0);

    // A dropped socket loses the server-side session; the token itself is kept for the next one.
    this.removeStateListener =
      connection.onConnectionStateChange?.((event) => {
        if (event.state === 'disconnected' || event.state === 'reconnecting') {
          if (this._authStatus !== 'rejected') this.setStatus('unauthenticated');
        }
      }) ?? null;
  }

  get authStatus(): WsAuthStatus {
    return this._authStatus;
  }

  getToken(): string | null {
    return this.token;
  }

  /** Sets the token and (re-)authenticates the live socket, if any; otherwise the next socket does. */
  setToken(token: string): void {
    if (this.disposed) return;
    const unchanged = token === this.token;
    this.token = token;
    this.logger?.debug('Token set');
    if (unchanged && (this._authStatus === 'authenticated' || this._authStatus === 'authenticating')) return;
    if (this.connection.connectionState === 'connected') this.setStatus('authenticating');
    else if (this._authStatus === 'rejected') this.setStatus('unauthenticated');
    // Requests sent meanwhile wait for it (see WsConnection.send).
    void this.connection.restoreSession();
  }

  /** Reports a token the service rejected while (re-)authenticating the socket. */
  onTokenRejected(handler: (token: string) => void): () => void {
    this.rejectedHandlers.push(handler);
    return () => {
      this.rejectedHandlers = this.rejectedHandlers.filter((h) => h !== handler);
    };
  }

  /** The service accepted `token` when authenticating the socket. */
  onTokenAccepted(handler: (token: string) => void): () => void {
    this.acceptedHandlers.push(handler);
    return () => {
      this.acceptedHandlers = this.acceptedHandlers.filter((h) => h !== handler);
    };
  }

  private notify(handlers: Array<(token: string) => void>, token: string): void {
    for (const handler of [...handlers]) {
      try {
        handler(token);
      } catch (e) {
        this.logger?.error('Token handler threw', e);
      }
    }
  }

  onAuthStatusChange(handler: (status: WsAuthStatus) => void): () => void {
    this.statusHandlers.push(handler);
    return () => {
      this.statusHandlers = this.statusHandlers.filter((h) => h !== handler);
    };
  }

  /** Sends a frame over the connection (waits while the session is being restored). */
  send(msg: Record<string, unknown>, options?: { timeout?: number }): Promise<WsServerMessage> {
    return this.connection.send(msg, options);
  }

  /**
   * Resolves once the socket is authenticated with the current token. Opens the socket first when
   * `autoConnect` is set. Rejects with `unauthorized` when there is no token or the service rejected
   * it, with {@link HalConnectionError} when the socket is unavailable and with
   * {@link HalTimeoutError} when authentication (including opening the socket) does not settle
   * within `authTimeout`.
   */
  async whenAuthenticated(): Promise<void> {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const timeout = new Promise<never>((_, reject) => {
      timer = setTimeout(
        () => reject(new HalTimeoutError('Timed out waiting for the WebSocket session to authenticate')),
        this.authTimeout,
      );
    });
    const holder: { cancel?: (e: unknown) => void } = {};
    const attempt = this.authenticated(holder);
    // The loser of the race must not surface as an unhandled rejection.
    attempt.catch(() => undefined);
    timeout.catch(() => undefined);
    try {
      await Promise.race([attempt, timeout]);
    } catch (e) {
      if (e instanceof HalTimeoutError) holder.cancel?.(e);
      throw e;
    } finally {
      clearTimeout(timer);
    }
  }

  private async authenticated(holder: { cancel?: (e: unknown) => void }): Promise<void> {
    this.assertUsable();
    if (this._authStatus === 'authenticated') return;

    if (this.connection.connectionState === 'disconnected') {
      if (!this.autoConnect) throw new HalConnectionError('Not connected');
      // Session hooks run on open, so the status is settled when connect() resolves.
      await this.connection.connect();
    }
    if (this._authStatus === 'unauthenticated' && this.connection.connectionState === 'connected') {
      await this.connection.restoreSession().catch(() => undefined);
    }

    await this.waitForSettled(holder);
  }

  private waitForSettled(holder: { cancel?: (e: unknown) => void }): Promise<void> {
    const check = (): 'ok' | 'wait' => {
      this.assertUsable();
      if (this._authStatus === 'authenticated') return 'ok';
      if (this._authStatus === 'rejected') {
        throw new HalError('unauthorized', 'The service rejected the WebSocket token.');
      }
      return 'wait';
    };
    if (check() === 'ok') return Promise.resolve();

    return new Promise<void>((resolve, reject) => {
      const finish = (fn: () => void) => {
        off();
        this.settleWaiters.delete(abort);
        fn();
      };
      const abort = (e: unknown) => finish(() => reject(e));
      const off = this.onAuthStatusChange(() => {
        try {
          if (check() === 'ok') finish(resolve);
          else if (this.connection.connectionState === 'disconnected' && !this.autoConnect) {
            finish(() => reject(new HalConnectionError('Not connected')));
          }
        } catch (e) {
          abort(e);
        }
      });
      // Lets the timeout (and dispose) drop this listener instead of leaking it.
      this.settleWaiters.add(abort);
      holder.cancel = abort;
    });
  }

  private dropWaiters(error: unknown): void {
    for (const abort of [...this.settleWaiters]) abort(error);
  }

  private assertUsable(): void {
    if (this.disposed) throw new HalConnectionError('WebSocket session disposed');
    if (this.token === null) {
      throw new HalError('unauthorized', 'No token set. Call requestToken() or setToken() first.');
    }
  }

  private setStatus(status: WsAuthStatus): void {
    if (this._authStatus === status) return;
    this._authStatus = status;
    for (const handler of [...this.statusHandlers]) {
      try {
        handler(status);
      } catch (e) {
        this.logger?.error('Auth status handler threw', e);
      }
    }
  }

  private notifyRejected(token: string): void {
    for (const handler of [...this.rejectedHandlers]) {
      try {
        handler(token);
      } catch (e) {
        this.logger?.error('Token-rejected handler threw', e);
      }
    }
  }

  /** Registers a user (transport) of this session; the session is disposed when the last one releases it. */
  acquire(): this {
    this.users++;
    return this;
  }

  release(): void {
    this.users = Math.max(0, this.users - 1);
    if (this.users === 0) this.dispose();
  }

  /** Drops the token and hooks. Does not close the connection. Idempotent. */
  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    this.token = null;
    this.removeSessionHook();
    this.removeStateListener?.();
    this.rejectedHandlers = [];
    this.acceptedHandlers = [];
    this.setStatus('unauthenticated');
    this.dropWaiters(new HalConnectionError('WebSocket session disposed'));
    this.statusHandlers = [];
    this.logger?.debug('WsSession disposed');
  }
}
