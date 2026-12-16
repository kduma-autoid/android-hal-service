import type { HalClient } from '@kduma-autoid/hal-client';
import { allEvents, allMethods } from '@kduma-autoid/hal-client-common';

/**
 * What a `barcodeScanner` provider offers beyond the interface, read from its descriptor rather than from its id, so the
 * demo works with every USB scanner plugin (SS2222, Newland CEM200 and NS021, …) that has these methods and events.
 */
export interface ScannerFeatures {
  /** `pluginId.stateChanged@pluginId` if the scanner publishes its state, else null. */
  stateEvent: string | null;
  /** `startContinuous` and `stop`: it reads successive codes without a trigger each. */
  continuous: boolean;
  /** `setBeep` and `beep`: its good-read beep can be held and played on demand. */
  beepControl: boolean;
}

/** States of a scanner that is reading, as the USB scanner plugins name them. */
export const ACTIVE_SCANNER_STATES = ['STARTING', 'SCANNING'];

const NONE: ScannerFeatures = { stateEvent: null, continuous: false, beepControl: false };

export async function scannerFeatures(client: HalClient, pluginId: string): Promise<ScannerFeatures> {
  const describe = await client.getDescribe();
  const plugin = describe.plugins.find((p) => p.pluginId === pluginId);
  if (!plugin) return NONE;
  const methods = new Set(allMethods(plugin).map((m) => m.name));
  const has = (name: string) => methods.has(`${pluginId}.${name}`);
  const stateChanged = `${pluginId}.stateChanged`;
  return {
    stateEvent: allEvents(plugin).some((e) => e.name === stateChanged) ? `${stateChanged}@${pluginId}` : null,
    continuous: has('startContinuous') && has('stop'),
    beepControl: has('setBeep') && has('beep'),
  };
}
