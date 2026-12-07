import type { IHalClient } from '@kduma-autoid/hal-client-common';
import type { SunmiCardInfo, SunmiCardOpenSettingsResult, SunmiCardSwipeEvent } from './types.js';
import { SUNMI_CARD_EVENTS } from './types.js';

export const PLUGIN_ID = 'sunmi.card';

/**
 * Client for the native API of the `sunmi.card` plugin — the passive magnetic stripe reader of the
 * Sunmi FLEX 3 and CPad, driven by HAL over USB. The reader listens continuously; swipes arrive as {@link onSwipe} events. For a
 * backend-independent API use the `magneticCardReader` interface facade instead.
 */
export class SunmiCardClient {
  private readonly client: IHalClient;

  constructor(client: IHalClient) {
    this.client = client;
  }

  /** Reader name, version, serial number, connection state and Sunmi's own MSR handling. */
  async getInfo(): Promise<SunmiCardInfo> {
    return this.client.execute<SunmiCardInfo>('sunmi.card.getInfo', {});
  }

  /**
   * Opens Sunmi's card reader settings screen on the device, where its MSR function can be switched off
   * so it no longer competes with HAL for the reader. Fails with `unavailable` when the HAL app may not
   * display over other apps, since Android 10+ then blocks opening a screen from the background.
   */
  async openSunmiSettings(): Promise<SunmiCardOpenSettingsResult> {
    return this.client.execute<SunmiCardOpenSettingsResult>('sunmi.card.openSunmiSettings', {});
  }

  /** Subscribes to card swipes (raw reader output plus parsed tracks, with sentinels). */
  async onSwipe(handler: (data: SunmiCardSwipeEvent) => void): Promise<() => Promise<void>> {
    return this.client.on<SunmiCardSwipeEvent>(SUNMI_CARD_EVENTS.SWIPE, (_, data) => handler(data));
  }
}
