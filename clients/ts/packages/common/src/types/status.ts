import type { CatalogRemoteError } from './describe.js';

export interface VersionInfo {
  name?: string;
  code?: number;
}

export interface StatusResponse {
  /** Absent in the offline shape, see {@link isOfflineStatus}. */
  uptime: number;
  version?: VersionInfo;
  /** Absent in the offline shape, see {@link isOfflineStatus}. */
  plugins: Record<string, PluginStatus>;
  /** Absent in the offline shape, see {@link isOfflineStatus}. */
  transports: Record<string, TransportStatus>;
  /** `offline` when the SDK could not ask HAL: the body is then {@link OfflineStatusResponse}. */
  mode?: 'online' | 'offline';
  /** This app's own embedded plugins; present when the SDK serves the shared catalog (native bridge). */
  local?: LocalStatus;
  /** Why HAL could not be queried (`mode: 'offline'` only). */
  remoteError?: CatalogRemoteError;
}

export interface LocalStatus {
  plugins: LocalPluginStatus[];
}

export interface LocalPluginStatus {
  pluginId: string;
  version: number;
  available: boolean;
  shared: boolean;
  sourceId?: string | null;
  ownershipReleased: boolean;
}

/**
 * What `getStatus()` returns when HAL was not consulted or could not be reached and the SDK answered from
 * the app's own plugins: HAL's `uptime`, `plugins` and `transports` do not exist then, only `local`.
 */
export interface OfflineStatusResponse {
  mode: 'offline';
  local: LocalStatus;
  remoteError?: CatalogRemoteError;
}

/**
 * True for the offline shape of `system.status` (HAL missing, no usable token, or disconnected for good).
 * `uptime` / `plugins` / `transports` of {@link StatusResponse} must not be read then.
 */
export function isOfflineStatus(status: StatusResponse | OfflineStatusResponse): status is OfflineStatusResponse {
  return status.mode === 'offline';
}

export interface PluginStatus {
  version: number;
  capabilities: string[];
  source: string;
  package?: string;
}

export interface TransportStatus {
  running: boolean;
  toggleable?: boolean;
  enabled?: boolean;
}
