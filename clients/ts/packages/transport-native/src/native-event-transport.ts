import type { IEventTransport, EventHandler, ILogger } from '@kduma-autoid/hal-client-common';
import { matchSubscription } from '@kduma-autoid/hal-client-common';
import { mapNativeError } from './native-errors.js';
import type { NativeSubscriptionStatePayload } from './native-hal-bridge.js';
import type { NativeSession } from './native-session.js';

interface HandlerEntry {
  pattern: string;
  handler: EventHandler;
}

/**
 * Subscriptions and events through the bridge. The bridge emits events for all clients on one stream;
 * the session keeps only those tagged with this client's bridge `clientId`, which are then matched
 * against the local handlers (`name[@source]` patterns, same semantics as the WebSocket transport).
 *
 * Subscription ownership: the native engine owns the *desired* subscriptions and re-establishes them
 * after reconnects and after a session invalidation (`halSessionInvalidated`), once a valid token has
 * been pushed again. This transport keeps its local handlers and never resubscribes by itself.
 *
 * Hybrid patterns (local + remote): the local part starts immediately; the remote part's progress,
 * denial or unavailability is reported through {@link onSubscriptionState} without failing the local part.
 */
export class NativeEventTransport implements IEventTransport {
  private handlers: HandlerEntry[] = [];
  private readonly removeEventListener: () => void;
  private readonly removeRejected: () => void;
  private readonly removeAccepted: () => void;
  private acceptedHandlers: Array<(token: string) => void> = [];
  private rejectedHandlers: Array<(token: string) => void> = [];
  private released = false;

  constructor(
    private readonly session: NativeSession,
    private readonly logger?: ILogger,
  ) {
    session.acquire();
    this.removeEventListener = session.onEvent((p) => this.dispatch(p.event, p.data, p.source));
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
   * Asks the bridge whether subscribing to `pattern` needs a token: `false` for local-only patterns,
   * `'partial'` for hybrid ones (local part immediately, remote part once authorized), else `true`.
   */
  async requiresAuth(pattern: string): Promise<boolean | 'partial'> {
    const id = await this.session.ready;
    try {
      const requirement = await this.session.bridge.authRequirement(id, pattern, 'event');
      return requirement === 'none' ? false : requirement === 'partial' ? 'partial' : true;
    } catch (e) {
      throw mapNativeError(e);
    }
  }

  /** Progress of the remote part of hybrid subscriptions (`pending`, `active`, `denied`, `unavailable`). */
  onSubscriptionState(handler: (state: NativeSubscriptionStatePayload) => void): () => void {
    return this.session.onSubscriptionState(handler);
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

  async subscribe(events: string[]): Promise<void> {
    const id = await this.session.ready;
    await this.session.flushToken();
    this.logger?.debug('Subscribing to events', { events });
    try {
      await this.session.bridge.subscribe(id, events);
    } catch (e) {
      throw mapNativeError(e);
    }
  }

  async unsubscribe(events: string[]): Promise<void> {
    const id = await this.session.ready;
    try {
      await this.session.bridge.unsubscribe(id, events);
    } catch (e) {
      throw mapNativeError(e);
    }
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
    if (this.released) return;
    this.released = true;
    this.handlers = [];
    this.rejectedHandlers = [];
    this.removeEventListener();
    this.removeRejected();
    this.removeAccepted();
    this.acceptedHandlers = [];
    this.session.release();
  }

  private dispatch(eventName: string, data: unknown, source?: string): void {
    for (const entry of [...this.handlers]) {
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
