/** Sunmi's own MSR handling, which competes with the plugin for the reader (see `getInfo`). */
export type SunmiMsrServiceState = 'enabled' | 'disabled' | 'absent' | 'unknown';

/** Result of `sunmi.card.getInfo`. */
export interface SunmiCardInfo {
  name: string;
  /** Module firmware version; `null` until the plugin has read it from the reader. */
  version: string | null;
  /** Module serial number; `null` until read. */
  sn: string | null;
  /** The plugin holds the reader and it answered as a card reader. */
  connected: boolean;
  /** The reader (USB 1A86:7523) is on the bus. */
  attached: boolean;
  /** The app has USB permission for the reader. */
  permission: boolean;
  /**
   * `enabled`: Sunmi takes the reader back on attach or on a restart of its service and types swipes into
   * the foreground app until the plugin reclaims it; `disabled`; `absent` (no Sunmi card service, e.g. CPad);
   * `unknown`.
   */
  sunmiService: SunmiMsrServiceState;
}

/** Result of `sunmi.card.openSunmiSettings`. */
export interface SunmiCardOpenSettingsResult {
  opened: boolean;
}

/**
 * Payload of `sunmi.card.swipe`: the raw reader output and the tracks parsed from it. Unlike the
 * `magneticCardReader` interface, these tracks keep their sentinels (`%…?`, `;…?`); a track the
 * card does not carry is `null`.
 */
export interface SunmiCardSwipeEvent {
  raw: string;
  track1: string | null;
  track2: string | null;
  track3: string | null;
}

export const SUNMI_CARD_EVENTS = {
  SWIPE: 'sunmi.card.swipe',
} as const;

export type SunmiCardErrorCode =
  | 'unavailable'
  | 'unsupported_method'
  | 'internal_error';
