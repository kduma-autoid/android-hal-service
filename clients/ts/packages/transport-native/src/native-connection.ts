import type {
  IConnectable,
  ConnectionState,
  ConnectionStateHandler,
  ILogger,
} from '@kduma-autoid/hal-client-common';
import { HalConnectionError } from '@kduma-autoid/hal-client-common';
import { mapNativeError } from './native-errors.js';
import type { NativeSession } from './native-session.js';

/**
 * Link state of the native session as an `IConnectable`. Native states map 1:1 onto
 * `ConnectionState`, including `unavailable` (no HAL Service to bind to). Commands do not require
 * `connect()`: the bridge binds on demand and local routes work without a link.
 */
export class NativeConnection implements IConnectable {
  private released = false;
  /** Bumped by every connect()/permanent disconnect so a late release does not undo a newer connect(). */
  private epoch = 0;

  constructor(
    private readonly session: NativeSession,
    private readonly logger?: ILogger,
  ) {
    session.acquire();
  }

  get connectionState(): ConnectionState {
    return this.session.connectionState;
  }

  onConnectionStateChange(handler: ConnectionStateHandler): () => void {
    return this.session.onConnectionStateChange(handler);
  }

  async connect(): Promise<void> {
    this.epoch++;
    if (this.released) {
      // Like Android's HalClient, connect() after disconnect(true) works: take the session back. It can only
      // be gone when this was its last user.
      if (this.session.isDisposed) {
        throw new HalConnectionError('The native session was closed by disconnect(true); create a new client');
      }
      this.session.acquire();
      this.released = false;
    }
    const id = await this.session.ready;
    try {
      await this.session.bridge.connect(id);
      // The event stream normally reports it; reading it makes connect() deterministic.
      this.session.applyState(await this.session.bridge.getConnectionState(id));
    } catch (e) {
      throw mapNativeError(e);
    }
    if (this.session.connectionState === 'unavailable') {
      throw new HalConnectionError('HAL Service is unavailable');
    }
  }

  /**
   * `permanent` forbids rebinding until `connect()` and releases this connection's hold on the native
   * session (closed once all other users are done). `connect()` afterwards works again as long as the session
   * is still alive (it is whenever the client's transports are), and a later `disconnect(true)` works too.
   */
  disconnect(permanent?: boolean): void {
    if (this.released) return;
    const epoch = permanent ? ++this.epoch : this.epoch;
    void this.session.ready
      .then((id) => this.session.bridge.disconnect(id, permanent))
      .catch((e: unknown) => this.logger?.warn('Native disconnect failed', e))
      .finally(() => {
        if (permanent && this.epoch === epoch) this.release();
      });
    if (permanent) this.session.applyState('disconnected', 'manual');
  }

  private release(): void {
    if (this.released) return;
    this.released = true;
    this.session.release();
  }
}
