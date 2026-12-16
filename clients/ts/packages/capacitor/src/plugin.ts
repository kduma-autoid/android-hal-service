import { registerPlugin } from '@capacitor/core';
import { HAL_PLUGIN_NAME } from './definitions.js';
import type { HalClientPlugin } from './definitions.js';

/**
 * The registered Capacitor plugin (`registerPlugin("HalClient")`). On Android it is the native `HalClientPlugin`; on web Capacitor
 * loads {@link HalClientWeb} lazily (only if a method is called, which `createCapacitorHalClient`
 * never does on web).
 */
export const HalClientNative = registerPlugin<HalClientPlugin>(HAL_PLUGIN_NAME, {
  web: () => import('./web.js').then((m) => new m.HalClientWeb()),
});
