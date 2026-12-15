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

  /** `permanent` also closes the native session (once all other users of it are done). */
  disconnect(permanent?: boolean): void {
    if (this.released) return;
    void this.session.ready
      .then((id) => this.session.bridge.disconnect(id, permanent))
      .catch((e: unknown) => this.logger?.warn('Native disconnect failed', e))
      .finally(() => {
        if (permanent) this.release();
      });
    if (permanent) this.session.applyState('disconnected', 'manual');
  }

  private release(): void {
    if (this.released) return;
    this.released = true;
    this.session.release();
  }
}
