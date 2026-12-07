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

/** Result of `getModules`: the same shape as the `modulesChanged` event. */
export type NfcModules = NfcModulesChangedEvent;

export const NFC_EVENTS = {
  MODULES_CHANGED: 'sunmi.nfc.modulesChanged',
} as const;

export type NfcErrorCode =
  | 'bad_request'
  | 'unavailable'
  | 'unsupported_method'
  | 'internal_error';
