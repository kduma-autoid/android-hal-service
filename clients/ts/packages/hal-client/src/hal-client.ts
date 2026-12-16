import type {
  IConnectable,
  IAuthTransport,
  ICommandTransport,
  IEventTransport,
  IHalClient,
  ConnectionState,
  ConnectionStateHandler,
  TokenRequest,
  TokenResult,
  HealthResponse,
  StatusResponse,
  DescribeOptions,
  DescribeResponse,
  EventMeta,
  ExecuteOptions,
  AuthState,
  AuthStateHandler,
} from '@kduma-autoid/hal-client-common';
import { InMemoryTokenStore, EventSubscriberAdapter, HalError, isAuthError } from '@kduma-autoid/hal-client-common';
import type { HalClientOptions } from './hal-client-options.js';
import { TokenManager } from './token-manager.js';

export class HalClient implements IHalClient {
  private readonly tokenManager: TokenManager;
  private connection: IConnectable | null = null;
  private commandTransport: ICommandTransport | null = null;
  private eventTransport: IEventTransport | null = null;
  private eventSubscriber: EventSubscriberAdapter | null = null;
  private removeTokenRejected: (() => void) | null = null;
  private removeEventTokenRejected: (() => void) | null = null;
  private removeAccepted: Array<() => void> = [];
  private rejectionInFlight: string | null = null;

  constructor(options: HalClientOptions) {
    const tokenStore = options.tokenStore ?? new InMemoryTokenStore();
    this.tokenManager = new TokenManager(
      tokenStore,
      undefined,
      undefined,
      undefined,
      {
        serviceKey: options.serviceKey,
        clientId: options.clientId,
        requestedPermissions: options.requestedPermissions,
        onTokenExpired: options.onTokenExpired,
        autoRequestToken: options.autoRequestToken,
      },
    );
  }

  // --- Wiring ---

  useConnection(connection: IConnectable): this {
    this.connection = connection;
    return this;
  }

  useAuthTransport(transport: IAuthTransport): this {
    this.tokenManager.registerAuthTransport(transport);
    return this;
  }

  useCommandTransport(transport: ICommandTransport): this {
    this.commandTransport = transport;
    this.tokenManager.registerCommandTransport(transport);
    // A token rejected outside a command (WebSocket re-authenticating after a reconnect) is handled
    // like a rejected command: renewed if possible, otherwise the auth state turns `expired`.
    this.removeTokenRejected?.();
    this.removeTokenRejected = transport.onTokenRejected?.((token) => this.handleRejected(token)) ?? null;
    this.watchAccepted(transport);
    return this;
  }

  useEventTransport(transport: IEventTransport): this {
    this.eventTransport = transport;
    this.eventSubscriber = new EventSubscriberAdapter(transport);
    this.tokenManager.registerEventTransport(transport);
    // Same for a rejection on the event channel (e.g. a WebSocket session next to HTTP commands).
    this.removeEventTokenRejected?.();
    this.removeEventTokenRejected = transport.onTokenRejected?.((token) => this.handleRejected(token)) ?? null;
    this.watchAccepted(transport);
    return this;
  }

  private watchAccepted(transport: ICommandTransport | IEventTransport): void {
    const off = transport.onTokenAccepted?.((token) => this.tokenManager.noteTokenAccepted(token));
    if (off) this.removeAccepted.push(off);
  }

  /** One renewal per rejected token, even when both channels report the same rejection. */
  private handleRejected(token: string): void {
    if (this.rejectionInFlight === token) return;
    this.rejectionInFlight = token;
    void this.tokenManager.handleUnauthorized(token).finally(() => {
      if (this.rejectionInFlight === token) this.rejectionInFlight = null;
    });
  }

  // --- Auth ---

  async requestToken(request?: Partial<TokenRequest>): Promise<TokenResult> {
    return this.tokenManager.requestToken(request);
  }

  async authenticate(token: string): Promise<void> {
    this.tokenManager.authenticateWithExistingToken(token);
  }

  get isAuthenticated(): boolean {
    return this.tokenManager.isAuthenticated();
  }

  get token(): string | null {
    return this.tokenManager.getToken();
  }

  get permissions(): string[] {
    return this.tokenManager.getPermissions();
  }

  /** Where authorization stands — see {@link AuthState}. */
  get authState(): AuthState {
    return this.tokenManager.authState;
  }

  /** Subscribes to auth state changes, e.g. to prompt for `requestToken()` once it turns `expired`. */
  onAuthStateChange(handler: AuthStateHandler): () => void {
    return this.tokenManager.onAuthStateChange(handler);
  }

  // --- Commands ---

  async execute<T = unknown>(method: string, params?: unknown, options?: ExecuteOptions): Promise<T> {
    if (this.commandTransport === null) {
      throw new Error('No command transport configured. Call useCommandTransport() first.');
    }

    const transport = this.commandTransport;
    // An aborted call must never reach the transport. A consent dialog already open cannot be closed,
    // but nothing proceeds after it.
    const signal = options?.signal;
    const checkAborted = () => {
      if (signal?.aborted) throw new HalError('cancelled', 'Request cancelled');
    };
    checkAborted();
    // Transports may declare routes that need no token (e.g. local native routes); absent = required.
    const needsAuth = (await transport.requiresAuth?.(method)) ?? true;
    checkAborted();
    if (!needsAuth) return transport.execute<T>(method, params, options);
    if (needsAuth === 'optional') {
      // Use a token if one can be had without a user dialog (service key, auto-renewable; with `autoRequestToken`
      // that may show the consent dialog), never fail (or flag the token as expired) for lack of one: the call has a token-free answer, e.g. the offline catalog of the native bridge.
      // Deliberately no `withAuthRetry`: a rejected token degrades the answer, the transport reports it.
      if (this.tokenManager.canRenewAutomatically) {
        try {
          await this.tokenManager.ensureValidToken();
        } catch {
          checkAborted();
        }
        checkAborted();
      }
      return transport.execute<T>(method, params, options);
    }
    await this.tokenManager.ensureValidToken();
    checkAborted();
    return this.withAuthRetry(() => transport.execute<T>(method, params, options), checkAborted);
  }

  /**
   * Runs `call`; if the service rejects the token (`unauthorized`: expired, revoked), renews it when
   * possible and retries once. Otherwise the error propagates and the auth state turns `expired`.
   * `beforeRetry` may throw to veto the retry (cancelled meanwhile).
   */
  private async withAuthRetry<T>(call: () => Promise<T>, beforeRetry?: () => void): Promise<T> {
    const used = this.tokenManager.getToken();
    let result: T;
    try {
      result = await call();
    } catch (error) {
      if (!isAuthError(error) || !(await this.tokenManager.handleUnauthorized(used))) throw error;
      beforeRetry?.();
      result = await call();
      this.tokenManager.noteTokenAccepted(this.tokenManager.getToken());
      return result;
    }
    // The service honoured a call that needed auth: the token in use is proven good.
    this.tokenManager.noteTokenAccepted(used);
    return result;
  }

  // --- System convenience ---

  async getHealth(): Promise<HealthResponse> {
    return this.execute<HealthResponse>('system.ping');
  }

  async getStatus(): Promise<StatusResponse> {
    return this.execute<StatusResponse>('system.status');
  }

  async getDescribe(options?: DescribeOptions): Promise<DescribeResponse> {
    return this.execute<DescribeResponse>('system.describe', options);
  }

  // --- Connection ---

  async connect(): Promise<void> {
    if (this.connection === null) {
      throw new Error('No connection configured. Call useConnection() first.');
    }
    return this.connection.connect();
  }

  disconnect(permanent?: boolean): void {
    if (this.connection === null) {
      throw new Error('No connection configured. Call useConnection() first.');
    }
    this.connection.disconnect(permanent);
  }

  get connectionState(): ConnectionState {
    if (this.connection === null) {
      return 'disconnected';
    }
    return this.connection.connectionState;
  }

  onConnectionStateChange(handler: ConnectionStateHandler): () => void {
    if (this.connection === null) {
      throw new Error('No connection configured. Call useConnection() first.');
    }
    return this.connection.onConnectionStateChange(handler);
  }

  // --- Events (IEventSubscriber) ---

  async on<T = unknown>(
    event: string,
    handler: (eventName: string, data: T, meta?: EventMeta) => void,
  ): Promise<() => Promise<void>> {
    if (this.eventSubscriber === null) {
      throw new Error('No event transport configured. Call useEventTransport() first.');
    }
    const subscriber = this.eventSubscriber;
    // Only transports that declare `requiresAuth` opt in to the up-front token check; the rest keep
    // the old behaviour (the service's `unauthorized` triggers the renewal retry below).
    const transport = this.eventTransport;
    const requiresAuth = transport?.requiresAuth;
    if (requiresAuth !== undefined && transport !== null) {
      const requirement = await requiresAuth.call(transport, event);
      if (requirement === false) return subscriber.on<T>(event, handler);
      if (requirement === 'partial') {
        // Hybrid pattern: the local part starts right away; the remote part joins once a token exists.
        // A token is fetched in the background only if that needs no dialog — never auto-prompt.
        if (this.tokenManager.canObtainTokenSilently()) void this.tokenManager.ensureValidToken().catch(() => undefined);
        return subscriber.on<T>(event, handler);
      }
      await this.tokenManager.ensureValidToken();
    }
    return this.withAuthRetry(() => subscriber.on<T>(event, handler));
  }

  // --- Lifecycle ---

  dispose(): void {
    this.removeTokenRejected?.();
    this.removeTokenRejected = null;
    this.removeEventTokenRejected?.();
    this.removeEventTokenRejected = null;
    for (const off of this.removeAccepted) off();
    this.removeAccepted = [];
    this.tokenManager.clearToken();
    this.tokenManager.dispose();

    if (this.eventTransport) {
      this.eventSubscriber = null;
      this.eventTransport.dispose();
      this.eventTransport = null;
    }

    if (this.commandTransport) {
      this.commandTransport.dispose();
      this.commandTransport = null;
    }

    if (this.connection) {
      this.connection.disconnect(true);
      this.connection = null;
    }
  }
}
