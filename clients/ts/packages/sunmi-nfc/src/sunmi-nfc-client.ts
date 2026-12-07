import type { IHalClient } from '@kduma-autoid/hal-client-common';
import type {
  NfcAntennaLocationsSnapshot,
  NfcModules,
  NfcModulesChangedEvent,
} from './types.js';
import { NFC_EVENTS } from './types.js';

export const PLUGIN_ID = 'sunmi.nfc';

export class SunmiNfcClient {
  private readonly client: IHalClient;

  constructor(client: IHalClient) {
    this.client = client;
  }

  /**
   * Current NFC modules, without waiting for a change. Rejects with `unavailable` until the
   * Sunmi service has reported the list (shortly after the HAL service starts).
   */
  async getModules(): Promise<NfcModules> {
    return this.client.execute<NfcModules>('sunmi.nfc.getModules', {});
  }

  async switchModule(sn?: string): Promise<void> {
    await this.client.execute('sunmi.nfc.switchModule', { sn: sn ?? '' });
  }

  async setWatermarkAlpha(alpha: number): Promise<void> {
    await this.client.execute('sunmi.nfc.setWatermarkAlpha', { alpha });
  }

  async getAntennaLocations(): Promise<NfcAntennaLocationsSnapshot> {
    return this.client.execute<NfcAntennaLocationsSnapshot>('sunmi.nfc.getAntennaLocations', {});
  }

  async onModulesChanged(handler: (data: NfcModulesChangedEvent) => void): Promise<() => Promise<void>> {
    return this.client.on<NfcModulesChangedEvent>(NFC_EVENTS.MODULES_CHANGED, (_, data) => handler(data));
  }

  async onAntennaLocationsChanged(
    handler: (data: NfcAntennaLocationsSnapshot) => void,
  ): Promise<() => Promise<void>> {
    return this.client.on<NfcAntennaLocationsSnapshot>(
      NFC_EVENTS.ANTENNA_LOCATIONS_CHANGED,
      (_, data) => handler(data),
    );
  }
}
