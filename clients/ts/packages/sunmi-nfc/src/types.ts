/**
 * host = built-in, ext = legacy external, accessory = external NFC reader,
 * subScreen = NFC in an external customer screen.
 */
export type NfcModuleType = 'host' | 'ext' | 'accessory' | 'subScreen' | 'unknown';

export interface NfcModule {
  sn: string;
  /** Absent on older HAL services. */
  type?: NfcModuleType;
  /** Whether this module is the currently active reader. Absent on older HAL services. */
  selected?: boolean;
  /** Whether this module shows an NFC watermark (an external reader does not). Absent on older HAL services. */
  hasWatermark?: boolean;
}

export interface NfcModulesChangedEvent {
  /**
   * Watermark transparency (0-100). One value shared by every module with a watermark;
   * null when none has one. Absent on older HAL services.
   */
  watermarkAlpha?: number | null;
  modules: NfcModule[];
}

export type NfcAntennaLocationsState = 'initializing' | 'ready' | 'unavailable';
export type NfcAntennaController = 'builtin' | 'external' | 'unknown';
export type NfcAntennaRotationDegrees = 0 | 90 | 180 | 270;
export type NfcLocationUnavailableReason =
  | 'external_location_unknown'
  | 'reader_identity_unknown'
  | 'missing_location'
  | 'invalid_location'
  | 'settings_unreadable'
  | 'display_unavailable'
  | 'unsupported_display_metrics';

export interface NfcAntennaRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface NfcAntennaLocation {
  displayId: number;
  displayWidthPx: number;
  displayHeightPx: number;
  rotationDegrees: NfcAntennaRotationDegrees;
  rect: NfcAntennaRect;
  /** True when the natural-coordinate interpretation was necessarily inferred. */
  estimated: boolean;
}

export interface NfcAntennaModule {
  sn: string;
  sdkType: number;
  selected: boolean;
  reader: NfcAntennaController;
  location: NfcAntennaLocation | null;
  locationUnavailableReason: NfcLocationUnavailableReason | null;
}

export interface NfcAntennaLocationsSnapshot {
  state: NfcAntennaLocationsState;
  controller: NfcAntennaController;
  modules: NfcAntennaModule[];
}

/** Result of `getModules`: the same shape as the `modulesChanged` event. */
export type NfcModules = NfcModulesChangedEvent;

export const NFC_EVENTS = {
  MODULES_CHANGED: 'sunmi.nfc.modulesChanged',
  ANTENNA_LOCATIONS_CHANGED: 'sunmi.nfc.antennaLocationsChanged',
} as const;

export type NfcErrorCode =
  | 'bad_request'
  | 'unavailable'
  | 'unsupported_method'
  | 'internal_error';
