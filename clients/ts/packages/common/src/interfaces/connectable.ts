export type ConnectionState =
  | 'disconnected'
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  /**
   * The link cannot be established right now and will not be retried automatically, e.g. the
   * HAL Service is not installed or the native bridge is unavailable. Only produced by transports
   * that distinguish this from a plain `disconnected` (the native bridge).
   */
  | 'unavailable';

export type DisconnectReason =
  | 'manual'
  | 'error'
  | 'server_close'
  | 'timeout'
  | 'unavailable';

export interface ConnectionStateEvent {
  state: ConnectionState;
  reason?: DisconnectReason;
  error?: Error;
}

export type ConnectionStateHandler = (event: ConnectionStateEvent) => void;

export interface IConnectable {
  connect(): Promise<void>;
  disconnect(permanent?: boolean): void;
  readonly connectionState: ConnectionState;
  onConnectionStateChange(handler: ConnectionStateHandler): () => void;
}
