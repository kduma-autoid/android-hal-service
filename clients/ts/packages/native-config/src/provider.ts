import type { HalNativeConfig } from './config.js';
import { CONTROL_CHARS, MAX_INT, MAX_SHARED_PLUGINS } from './config.js';
import { HalNativeConfigError } from './errors.js';

export const SLOT_PACKAGE = 'dev.duma.android.hal.client.provider';
export const ACTION_HARDWARE_PLUGIN = 'dev.duma.android.hal.HARDWARE_PLUGIN';
export const SOURCE_APP_EMBEDDED = 'app_embedded';

/** One SHARED plugin to declare; mirrors Kotlin `ProviderPluginDeclaration`. */
export interface ProviderPluginDeclaration {
  pluginId: string;
  label?: string;
  /** Default 0. */
  version?: number;
  build?: { versionCode: number; versionName?: string };
}

export interface ProviderMetaData {
  name: string;
  value: string;
}

export interface ProviderService {
  /** `dev.duma.android.hal.client.provider.HalPluginSlot<i>`. */
  name: string;
  exported: true;
  intentAction: string;
  metaData: ProviderMetaData[];
}

/**
 * aapt2 literal-string escaping ONLY (no XML escaping): `\` -> `\\`, and a value starting with
 * `@`, `?` or `#` gets a `\` prefix (otherwise aapt2 reads a resource reference / colour).
 */
export function escapeAapt2(value: string): string {
  const literal = value.replace(/\\/g, '\\\\');
  return literal.length > 0 && '@?#'.includes(literal[0]) ? `\\${literal}` : literal;
}

/** XML attribute escaping: `& < > " '`. */
export function escapeXml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

function isBlank(s: string | undefined): s is undefined | '' {
  return s === undefined || s.trim() === '';
}

function checkInt(value: number, what: string, max = Number.MAX_SAFE_INTEGER): void {
  if (!Number.isSafeInteger(value) || value < 0 || value > max) {
    throw new HalNativeConfigError(`${what} must be an integer between 0 and ${max}, got ${value}`);
  }
}

function checkText(value: string | undefined, what: string): void {
  if (value !== undefined && CONTROL_CHARS.test(value)) {
    throw new HalNativeConfigError(`${what} must not contain control characters`);
  }
}

/**
 * Structured `<service>` declarations, one per plugin, slots assigned in input order. Meta-data
 * values are **aapt2-escaped but not XML-escaped**: that is the string that must end up in the
 * attribute after XML parsing, so object-based manifest writers (xml2js in Expo) that XML-escape on
 * serialisation produce exactly the text of {@link providerServicesXmlFromPlugins}.
 * Validation (and messages) mirror Kotlin `ProviderManifestGenerator.assign`.
 */
export function providerServicesFromPlugins(plugins: readonly ProviderPluginDeclaration[]): ProviderService[] {
  if (plugins.length > MAX_SHARED_PLUGINS) {
    throw new HalNativeConfigError(
      `At most ${MAX_SHARED_PLUGINS} plugins can be exposed to HAL from one app, got ${plugins.length}: ` +
        plugins.map((p) => p.pluginId).join(', '),
    );
  }
  const seen = new Set<string>();
  for (const p of plugins) {
    if (p.pluginId.trim() === '') throw new HalNativeConfigError('pluginId must not be blank');
    checkText(p.pluginId, `pluginId ${JSON.stringify(p.pluginId)}`);
    if (seen.has(p.pluginId)) throw new HalNativeConfigError(`Plugin '${p.pluginId}' is declared twice`);
    seen.add(p.pluginId);
  }

  return plugins.map((p, slot) => {
    const version = p.version ?? 0;
    checkInt(version, `plugin '${p.pluginId}' version`, MAX_INT);
    checkText(p.label, `plugin '${p.pluginId}' label`);
    checkText(p.build?.versionName, `plugin '${p.pluginId}' build.versionName`);
    const raw: ProviderMetaData[] = [
      { name: 'plugin.id', value: p.pluginId },
      { name: 'plugin.source', value: SOURCE_APP_EMBEDDED },
      { name: 'plugin.version', value: String(version) },
    ];
    if (p.build) {
      checkInt(p.build.versionCode, `plugin '${p.pluginId}' build.versionCode`);
      raw.push({ name: 'plugin.build.versionCode', value: String(p.build.versionCode) });
      if (!isBlank(p.build.versionName)) {
        raw.push({ name: 'plugin.build.versionName', value: p.build.versionName! });
      }
    }
    if (!isBlank(p.label)) raw.push({ name: 'plugin.label', value: p.label! });
    return {
      name: `${SLOT_PACKAGE}.HalPluginSlot${slot}`,
      exported: true,
      intentAction: ACTION_HARDWARE_PLUGIN,
      metaData: raw.map((m) => ({ name: m.name, value: escapeAapt2(m.value) })),
    };
  });
}

/**
 * The `<service>` elements as text, byte-identical to Kotlin `ProviderManifestGenerator.generate`:
 * `baseIndent` is the indentation of the `<service` line, 4 spaces per nesting level, every line
 * ends with `\n`, empty input gives `''`.
 */
export function providerServicesXmlFromPlugins(
  plugins: readonly ProviderPluginDeclaration[],
  baseIndent = '        ',
): string {
  const i1 = `${baseIndent}    `;
  const i2 = `${i1}    `;
  return providerServicesFromPlugins(plugins)
    .map((s) => {
      const lines = [
        `${baseIndent}<service`,
        `${i1}android:name="${s.name}"`,
        `${i1}android:exported="${s.exported}">`,
        `${i1}<intent-filter>`,
        `${i2}<action android:name="${s.intentAction}" />`,
        `${i1}</intent-filter>`,
        ...s.metaData.map(
          (m) => `${i1}<meta-data android:name="${m.name}" android:value="${escapeXml(m.value)}" />`,
        ),
        `${baseIndent}</service>`,
      ];
      return `${lines.join('\n')}\n`;
    })
    .join('');
}

/** SHARED plugins of the config, in config order (slot i = i-th shared plugin). */
export function sharedPluginDeclarations(config: HalNativeConfig): ProviderPluginDeclaration[] {
  return config.embeddedPlugins
    .filter((p) => p.exposure === 'shared')
    .map((p) => {
      const d: ProviderPluginDeclaration = { pluginId: p.pluginId! };
      if (p.label !== undefined) d.label = p.label;
      if (p.version !== undefined) d.version = p.version;
      return d;
    });
}

export function providerServices(config: HalNativeConfig): ProviderService[] {
  return providerServicesFromPlugins(sharedPluginDeclarations(config));
}

export function providerServicesXml(config: HalNativeConfig, baseIndent = '        '): string {
  return providerServicesXmlFromPlugins(sharedPluginDeclarations(config), baseIndent);
}
