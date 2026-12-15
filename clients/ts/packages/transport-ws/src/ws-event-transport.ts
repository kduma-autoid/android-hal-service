import type {
  IEventTransport,
  EventHandler,
  ILogger,
} from '@kduma-autoid/hal-client-common';
import { HalError, matchSubscription } from '@kduma-autoid/hal-client-common';
import type { WsConnection } from './ws-connection.js';
import { WsSession } from './ws-session.js';
import type { WsServerMessage } from './types/message.js';

interface HandlerEntry {
  pattern: string;
  handler: EventHandler;
}

export class WsEventTransport implements IEventTransport {
  private readonly connection: WsConnection;
  private readonly logger?: ILogger;
  /** Present when constructed from a {@link WsSession}: this transport then authenticates itself. */
  private readonly session: WsSession | null;
  private removeRejected: (() => void) | null = null;
  private removeAccepted: (() => void) | null = null;
  private acceptedHandlers: Array<(token: string) => void> = [];
  private rejectedHandlers: Array<(token: string) => void> = [];
  private token: string | null = null;
  private handlers: HandlerEntry[] = [];
  /** Event patterns the server accepted for this client — re-subscribed on every new socket. */
  private readonly serverSubscriptions = new Set<string>();
  private unsubscribeFromConnection: (() => void) | null = null;
  private removeSessionHook: (() => void) | null = null;

  /**
   * @param source A {@link WsSession} (the transport works standalone: subscriptions wait for the
   *   session to be authenticated, and the socket is opened on demand if the session was created with
   *   `autoConnect`), or a bare {@link WsConnection} that another transport authenticates
   *   (legacy composition with `WsCommandTransport`).
   */
  constructor(source: WsConnection | WsSession, logger?: ILogger) {
    this.session = source instanceof WsSession ? source.acquire() : null;
    this.connection = source instanceof WsSession ? source.connection : source;
    this.logger = logger;
    if (this.session !== null) {
      this.removeAccepted = this.session.onTokenAccepted((token) => {
        for (const h of [...this.acceptedHandlers]) h(token);
      });
      this.removeRejected = this.session.onTokenRejected((token) => {
        for (const handler of [...this.rejectedHandlers]) {
          try {
            handler(token);
          } catch (e) {
            this.logger?.error('Token-rejected handler threw', e);
          }
        }
      });
    }

    this.unsubscribeFromConnection = this.connection.onMessage((msg: WsServerMessage) => {
      if (msg.type === 'event') {
        this.dispatchEvent(msg.event, msg.data, msg.source);
      }
    });

    // Subscriptions live in the server's per-socket session: restore them after authenticating
    // (order 10, after the command transport's authenticate at order 0).
    this.removeSessionHook = this.connection.addSessionHook(async (send) => {
      if (this.serverSubscriptions.size === 0) return;
      const events = [...this.serverSubscriptions];
      const response = await send({ type: 'subscribe', events });
      if (response.type === 'error') {
        this.logger?.warn('Re-subscribing events failed', { code: response.error.code, events });
        throw new HalError(response.error.code, response.error.message);
      }
      this.logger?.debug('Re-subscribed events', { events });
    }, 10);
  }

  setToken(token: string): void {
    this.token = token;
    this.session?.setToken(token);
    this.logger?.debug('Token set');
  }

  getToken(): string | null {
    return this.session?.getToken() ?? this.token;
  }

  /** Subscriptions need an authenticated socket — when this transport owns the session's auth. */
  requiresAuth(_pattern?: string): boolean {
    return this.session !== null;
  }

  /** The service accepted the token when authenticating the socket (session mode only). */
  onTokenAccepted(handler: (token: string) => void): () => void {
    this.acceptedHandlers.push(handler);
    return () => {
      this.acceptedHandlers = this.acceptedHandlers.filter((h) => h !== handler);
    };
  }

  /** Reports a token the service rejected while authenticating the socket (session mode only). */
  onTokenRejected(handler: (token: string) => void): () => void {
    this.rejectedHandlers.push(handler);
    return () => {
      this.rejectedHandlers = this.rejectedHandlers.filter((h) => h !== handler);
    };
  }

  async subscribe(events: string[]): Promise<void> {
    this.logger?.debug('Subscribing to events', { events });
    await this.session?.whenAuthenticated();

    const response = await this.connection.send({
      type: 'subscribe',
      events,
    });

    if (response.type === 'error') {
      throw new HalError(response.error.code, response.error.message);
    }

    for (const e of events) this.serverSubscriptions.add(e);
    this.logger?.debug('Subscribed to events', { events });
  }

  async unsubscribe(events: string[]): Promise<void> {
    this.logger?.debug('Unsubscribing from events', { events });

    // No socket means no server-side subscription left to remove (they die with the socket).
    if (this.session !== null && this.connection.connectionState === 'disconnected') {
      for (const e of events) this.serverSubscriptions.delete(e);
      return;
    }

    const response = await this.connection.send({
      type: 'unsubscribe',
      events,
    });

    for (const e of events) this.serverSubscriptions.delete(e);

    if (response.type === 'error') {
      throw new HalError(response.error.code, response.error.message);
    }

    this.logger?.debug('Unsubscribed from events', { events });
  }

  on<T = unknown>(pattern: string, handler: EventHandler<T>): () => void {
    const entry: HandlerEntry = { pattern, handler: handler as EventHandler };
    this.handlers.push(entry);

    return () => {
      this.handlers = this.handlers.filter((h) => h !== entry);
    };
  }

  off(pattern: string): void {
    this.handlers = this.handlers.filter((h) => h.pattern !== pattern);
  }

  dispose(): void {
    this.handlers = [];
    this.serverSubscriptions.clear();
    this.rejectedHandlers = [];
    this.removeRejected?.();
    this.removeRejected = null;
    this.removeAccepted?.();
    this.removeAccepted = null;
    this.acceptedHandlers = [];
    this.session?.release();
    this.removeSessionHook?.();
    this.removeSessionHook = null;

    if (this.unsubscribeFromConnection !== null) {
      this.unsubscribeFromConnection();
      this.unsubscribeFromConnection = null;
    }

    this.logger?.debug('WsEventTransport disposed');
  }

  private dispatchEvent(eventName: string, data: unknown, source?: string): void {
    this.logger?.debug('Dispatching event', { event: eventName, source });

    for (const entry of this.handlers) {
      if (matchSubscription(entry.pattern, eventName, source)) {
        try {
          entry.handler(eventName, data, { source });
        } catch (e) {
          this.logger?.error('Event handler threw', e);
        }
      }
    }
  }
}
