import type {
  ICommandTransport,
  IAuthTransport,
  TokenRequest,
  TokenResult,
  ILogger,
  ExecuteOptions,
} from '@kduma-autoid/hal-client-common';
import { HalError, isHalErrorResponse } from '@kduma-autoid/hal-client-common';
import type { WsConnection } from './ws-connection.js';
import { WsSession } from './ws-session.js';

export interface WsCommandTransportOptions {
  /**
   * Timeout for token requests, in ms. Without a service key the service shows a permission dialog
   * and waits up to 60 s for an answer, so this is longer than the normal request timeout. Default 75000.
   */
  tokenRequestTimeout?: number;
}

/** Longer than the service's 60 s permission dialog, so the client hears the answer (or `timeout`). */
const DEFAULT_TOKEN_REQUEST_TIMEOUT = 75_000;

export class WsCommandTransport implements ICommandTransport, IAuthTransport {
  private readonly connection: WsConnection;
  private readonly logger?: ILogger;
  private readonly session: WsSession;
  private readonly removeRejected: () => void;
  private readonly removeAccepted: () => void;
  private acceptedHandlers: Array<(token: string) => void> = [];
  private rejectedHandlers: Array<(token: string) => void> = [];
  private readonly tokenRequestTimeout: number;

  /**
   * @param source A {@link WsSession} to share with a `WsEventTransport`, or a bare
   *   {@link WsConnection}, in which case the transport creates (and owns) its own session.
   */
  constructor(source: WsConnection | WsSession, logger?: ILogger, options?: WsCommandTransportOptions) {
    this.logger = logger;
    this.tokenRequestTimeout = options?.tokenRequestTimeout ?? DEFAULT_TOKEN_REQUEST_TIMEOUT;
    this.session = (
      source instanceof WsSession
        ? source
        : new WsSession(source, logger, { tokenRequestTimeout: this.tokenRequestTimeout })
    ).acquire();
    this.connection = this.session.connection;
    this.removeRejected = this.session.onTokenRejected((token) => this.notifyRejected(token));
    this.removeAccepted = this.session.onTokenAccepted((token) => {
      for (const h of [...this.acceptedHandlers]) h(token);
    });
  }

  setToken(token: string): void {
    this.session.setToken(token);
  }

  onTokenRejected(handler: (token: string) => void): () => void {
    this.rejectedHandlers.push(handler);
    return () => {
      this.rejectedHandlers = this.rejectedHandlers.filter((h) => h !== handler);
    };
  }

  onTokenAccepted(handler: (token: string) => void): () => void {
    this.acceptedHandlers.push(handler);
    return () => {
      this.acceptedHandlers = this.acceptedHandlers.filter((h) => h !== handler);
    };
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

  getToken(): string | null {
    return this.session.getToken();
  }

  async requestToken(request: TokenRequest): Promise<TokenResult> {
    this.logger?.debug('Requesting token', { clientId: request.clientId });

    const msg: Record<string, unknown> = {
      type: 'requestToken',
      clientId: request.clientId,
    };

    if (request.serviceKey !== undefined) {
      msg.serviceKey = request.serviceKey;
    }

    if (request.requestedPermissions !== undefined) {
      msg.requestedPermissions = request.requestedPermissions;
    }

    const response = await this.connection.send(msg, { timeout: this.tokenRequestTimeout });

    if (response.type === 'error') {
      throw new HalError(response.error.code, response.error.message);
    }

    if (response.type !== 'response') {
      throw new HalError('parse_error', `Unexpected message type: ${response.type}`);
    }

    if (isHalErrorResponse(response.result)) {
      throw new HalError(response.result.error, response.result.message);
    }

    const result = response.result as Record<string, unknown>;

    const tokenResult: TokenResult = {
      token: result.token as string,
      permissions: result.permissions as string[],
    };

    const expiresAt = result.expires_at;
    if (expiresAt !== undefined && expiresAt !== null) {
      tokenResult.expiresAt = expiresAt as number;
    }

    this.logger?.info('Token acquired', { permissions: tokenResult.permissions });

    return tokenResult;
  }

  async execute<T = unknown>(method: string, params?: unknown, options?: ExecuteOptions): Promise<T> {
    if (this.session.getToken() === null) {
      throw new HalError('unauthorized', 'No token set. Call requestToken() or setToken() first.');
    }

    this.logger?.debug('Executing method', { method });

    const response = await this.connection.send({
      type: 'command',
      method,
      params: params ?? {},
    });

    if (response.type === 'error') {
      throw new HalError(response.error.code, response.error.message);
    }

    if (response.type !== 'response') {
      throw new HalError('parse_error', `Unexpected message type: ${response.type}`);
    }

    if (isHalErrorResponse(response.result)) {
      throw new HalError(response.result.error, response.result.message);
    }

    this.logger?.debug('Method executed successfully', { method });

    // Surface the handling provider (frame header) without changing the return value.
    options?.onMeta?.(response.provider !== undefined ? { provider: response.provider } : {});

    return response.result as T;
  }

  dispose(): void {
    this.rejectedHandlers = [];
    this.removeRejected();
    this.removeAccepted();
    this.acceptedHandlers = [];
    this.session.release();
    this.logger?.debug('WsCommandTransport disposed');
  }
}
