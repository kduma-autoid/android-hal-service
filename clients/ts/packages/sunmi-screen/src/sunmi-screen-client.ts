import type { IHalClient } from '@kduma-autoid/hal-client-common';
import type { Screens, ScreensChangedEvent } from './types.js';
import { SCREEN_EVENTS } from './types.js';

export const PLUGIN_ID = 'sunmi.screen';

export class SunmiScreenClient {
  private readonly client: IHalClient;

  constructor(client: IHalClient) {
    this.client = client;
  }

  /** Connected customer screens with their details and settings. */
  async getScreens(): Promise<Screens> {
    return this.client.execute<Screens>('sunmi.screen.getScreens', {});
  }

  async setScreenEnabled(sn: string, enabled: boolean): Promise<void> {
    await this.client.execute('sunmi.screen.setScreenEnabled', { sn, enabled });
  }

  /** Turning the display on does not turn touch back on. */
  async setTouchEnabled(sn: string, enabled: boolean): Promise<void> {
    await this.client.execute('sunmi.screen.setTouchEnabled', { sn, enabled });
  }

  /** 1-100. */
  async setBrightness(sn: string, brightness: number): Promise<void> {
    await this.client.execute('sunmi.screen.setBrightness', { sn, brightness });
  }

  async setNickname(sn: string, nickname: string): Promise<void> {
    await this.client.execute('sunmi.screen.setNickname', { sn, nickname });
  }

  /** Full list on plug/unplug and on every settings change. */
  async onScreensChanged(handler: (data: ScreensChangedEvent) => void): Promise<() => Promise<void>> {
    return this.client.on<ScreensChangedEvent>(SCREEN_EVENTS.SCREENS_CHANGED, (_, data) => handler(data));
  }
}
