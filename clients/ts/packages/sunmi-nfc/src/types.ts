/** initializing until the Sunmi service reports the module list. */
export type NfcState = 'initializing' | 'ready' | 'unavailable';

/** Active controller from the Sunmi settings. */
export type NfcController = 'builtin' | 'external' | 'unknown';

/**
 * host = built-in, ext = legacy external, accessory = external NFC reader,
 * subScreen = NFC in an external customer screen.
 */
export type NfcModuleType = 'host' | 'ext' | 'accessory' | 'subScreen' | 'unknown';

export type NfcAntennaRotationDegrees = 0 | 90 | 180 | 270;

/** Why `location` is null. Sunmi reports the antenna location of the built-in reader only. */
export type NfcLocationUnavailableReason =
  | 'notBuiltIn'
  | 'missingLocation'
  | 'invalidLocation'
  | 'settingsUnreadable'
  | 'displayUnavailable'
  | 'unsupportedDisplayMetrics';

export interface NfcAntennaRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

/** Antenna rect in full-display pixels for the current rotation (not dp or CSS pixels). */
export interface NfcAntennaLocation {
  displayId: number;
  displayWidthPx: number;
  displayHeightPx: number;
  rotationDegrees: NfcAntennaRotationDegrees;
  rect: NfcAntennaRect;
  /** True when the natural-coordinate interpretation was necessarily inferred. */
  estimated: boolean;
}

export interface NfcModule {
  sn: string;
  type: NfcModuleType;
  /** Whether this module is the active reader. */
  selected: boolean;
  /** Whether this module shows an NFC watermark (an external reader does not). */
  hasWatermark: boolean;
  location: NfcAntennaLocation | null;
  locationUnavailableReason: NfcLocationUnavailableReason | null;
}

/** Body of `getModules` and of the `modulesChanged` event. */
export interface NfcModules {
  state: NfcState;
  controller: NfcController;
  /** Watermark transparency (0-100), shared by every module with a watermark; null when none has one. */
  watermarkAlpha: number | null;
  modules: NfcModule[];
}

export type NfcModulesChangedEvent = NfcModules;

export const NFC_EVENTS = {
  MODULES_CHANGED: 'sunmi.nfc.modulesChanged',
} as const;

export type NfcErrorCode =
  | 'bad_request'
  | 'unavailable'
  | 'unsupported_method'
  | 'internal_error';
