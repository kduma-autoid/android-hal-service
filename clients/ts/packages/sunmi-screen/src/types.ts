/** Settings of one customer screen; null when the Sunmi service has not saved that value. */
export interface ScreenSettings {
  screenEnabled: boolean | null;
  touchEnabled: boolean | null;
  /** 1-100. */
  brightness: number | null;
}

/** A connected customer screen. */
export interface Screen {
  sn: string;
  model: string | null;
  /** Name set in Sunmi settings or with setNickname. */
  nickname: string | null;
  display: {
    widthPx: number | null;
    heightPx: number | null;
    sizeInch: number | null;
  };
  /** The screen has an NFC module (listed by sunmi.nfc with the same SN). */
  hasNfc: boolean;
  firmware: {
    app: string | null;
    fw: string | null;
    hw: string | null;
    resource: string | null;
    uboot: string | null;
  };
  settings: ScreenSettings;
}

/** Body of getScreens and of the screensChanged event. */
export interface Screens {
  screens: Screen[];
}

export type ScreensChangedEvent = Screens;

export const SCREEN_EVENTS = {
  SCREENS_CHANGED: 'sunmi.screen.screensChanged',
} as const;

export type ScreenErrorCode =
  | 'bad_request'
  | 'unavailable'
  | 'unsupported_method'
  | 'internal_error';
