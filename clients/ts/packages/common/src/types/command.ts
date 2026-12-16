export interface ExecuteRequest {
  method: string;
  params?: unknown;
}

export interface ExecuteResponse<T = unknown> {
  result?: T;
  error?: string;
  message?: string;
}

/** Transport-level metadata for a command response, delivered alongside the result body. */
export interface CommandMeta {
  /**
   * Plugin id of the provider that handled the call — present for interface methods (the resolved
   * default, or the one pinned via `method@providerId`), absent for native/system methods.
   */
  provider?: string;
  /**
   * Identifier of the concrete executor (source) that ran the call, e.g. an embedded plugin or the
   * remote HAL Service. Set by transports that know the executor (native bridge); absent otherwise.
   */
  sourceId?: string;
  /**
   * `true` when the call was executed locally in the app process (embedded plugin, no HAL Service
   * round trip, no token needed); `false` when it went through the HAL Service. Absent if unknown.
   */
  local?: boolean;
}

/**
 * The part of `AbortSignal` the SDK needs, so `common` does not depend on DOM typings. Any real
 * `AbortSignal` satisfies it.
 */
export interface AbortSignalLike {
  readonly aborted: boolean;
  addEventListener(type: 'abort', listener: () => void, options?: { once?: boolean }): void;
  removeEventListener(type: 'abort', listener: () => void): void;
}

/** Options for a command execution. */
export interface ExecuteOptions {
  /**
   * Cancels the call when aborted. Honoured by transports that can cancel in-flight work (the native
   * bridge cancels the request on the device and rejects with a `cancelled` {@link HalError});
   * transports that cannot simply ignore it.
   */
  signal?: AbortSignalLike;
  /**
   * Invoked with response metadata (e.g. the handling provider) when the response arrives, so a
   * caller can observe it without changing what `execute` returns (still just the result body).
   */
  onMeta?: (meta: CommandMeta) => void;
}
