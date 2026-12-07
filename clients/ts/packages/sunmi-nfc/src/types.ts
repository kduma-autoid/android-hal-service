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
  /** Watermark transparency the Sunmi service reports for this module. Absent on older HAL services. */
  watermarkAlpha?: number;
}

export interface NfcModulesChangedEvent {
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
