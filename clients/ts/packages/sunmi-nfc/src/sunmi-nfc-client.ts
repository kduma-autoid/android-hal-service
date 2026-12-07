import type { IHalClient } from '@kduma-autoid/hal-client-common';
import type { NfcModules, NfcModulesChangedEvent } from './types.js';
import { NFC_EVENTS } from './types.js';

export const PLUGIN_ID = 'sunmi.nfc';

export class SunmiNfcClient {
  private readonly client: IHalClient;

  constructor(client: IHalClient) {
    this.client = client;
  }

  /** Current snapshot; `state` is `initializing` until the Sunmi service reports the list. */
  async getModules(): Promise<NfcModules> {
    return this.client.execute<NfcModules>('sunmi.nfc.getModules', {});
  }

  /** Without `sn` the built-in (host) module is selected; an unlisted `sn` is `bad_request`. */
  async switchModule(sn?: string): Promise<void> {
    await this.client.execute('sunmi.nfc.switchModule', { sn: sn ?? '' });
  }

  /** 0-100; `unavailable` while the NFC adapter restarts after `switchModule`. */
  async setWatermarkAlpha(alpha: number): Promise<void> {
    await this.client.execute('sunmi.nfc.setWatermarkAlpha', { alpha });
  }

  /** Full snapshot on every change of modules, selection, watermark, antenna location or display. */
  async onModulesChanged(handler: (data: NfcModulesChangedEvent) => void): Promise<() => Promise<void>> {
    return this.client.on<NfcModulesChangedEvent>(NFC_EVENTS.MODULES_CHANGED, (_, data) => handler(data));
  }
}
