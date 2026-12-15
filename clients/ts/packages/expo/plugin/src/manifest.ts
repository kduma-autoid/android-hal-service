import { SLOT_PACKAGE, providerServices } from '@kduma-autoid/hal-client-native-config';
import type { HalNativeConfig } from '@kduma-autoid/hal-client-native-config';

/** Minimal shape of the xml2js manifest tree that this module touches. */
interface XmlElement {
  $: Record<string, string>;
  [child: string]: unknown;
}

interface Application {
  service?: XmlElement[];
}

/** `HalPluginSlot<i>` services are ours; nothing else in the manifest is touched. */
function isOurs(service: XmlElement): boolean {
  return service.$?.['android:name']?.startsWith(`${SLOT_PACKAGE}.`) ?? false;
}

/**
 * Replaces the provider `<service>` entries (those named `dev.duma.android.hal.client.provider.*`) with the
 * ones the config calls for: one per `shared` plugin, in config order. Foreign services keep their
 * position; ours are appended after them, so applying this repeatedly yields the same manifest. With no
 * shared plugin all of ours are removed (and an empty `service` list is not left behind).
 */
export function patchProviderServices(application: Application, config: HalNativeConfig): void {
  const kept = (application.service ?? []).filter((s) => !isOurs(s));
  const ours: XmlElement[] = providerServices(config).map((s) => ({
    $: { 'android:name': s.name, 'android:exported': String(s.exported) },
    'intent-filter': [{ action: [{ $: { 'android:name': s.intentAction } }] }],
    'meta-data': s.metaData.map((m) => ({ $: { 'android:name': m.name, 'android:value': m.value } })),
  }));
  const all = [...kept, ...ours];
  if (all.length === 0) delete application.service;
  else application.service = all;
}
