import { HalNativeConfigError } from './errors.js';

export const DEFAULT_MAVEN_URL = 'https://hal-registry.duma.dev/maven';
export const MAX_SHARED_PLUGINS = 16;

export type EmbeddedExposure = 'private' | 'shared';

export interface EmbeddedPluginConfig {
  /** Short name (`plugin-generic-demo-lib`) or full `group:name:version` coordinates. */
  artifact: string;
  /** Fully qualified JVM class name of the `HalPlugin` implementation (public, no-arg constructor). */
  pluginClass: string;
  exposure: EmbeddedExposure;
  /** `plugin.id` written to the manifest; required when `exposure` is `shared`. */
  pluginId?: string;
  label?: string;
  /** The plugin's own version (`plugin.version`). */
  version?: number;
}

/** Validated configuration with every default applied. */
export interface HalNativeConfig {
  embeddedPlugins: EmbeddedPluginConfig[];
  mavenUrl: string;
  sdkVersion: string;
  /** Development only: resolve artifacts from `~/.m2` first (`mavenLocal()`). */
  mavenLocal: boolean;
  /** Development only: extra repositories (https: or file: URLs), after the HAL repo. */
  extraMavenRepositories: string[];
}

const TOP_KEYS = new Set([
  'embeddedPlugins',
  'mavenUrl',
  'sdkVersion',
  'mavenLocal',
  'extraMavenRepositories',
]);
const ENTRY_KEYS = new Set(['artifact', 'pluginClass', 'exposure', 'pluginId', 'label', 'version']);
const FQCN = /^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+$/;
// eslint-disable-next-line no-control-regex
export const CONTROL_CHARS = /[\u0000-\u001f\u007f]/;
export const MAX_INT = 2147483647;
const SDK_VERSION = /^[0-9A-Za-z][0-9A-Za-z.+_-]*$/;

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function optionalString(
  value: unknown,
  index: number,
  field: string,
): string | undefined {
  if (value === undefined) return undefined;
  if (typeof value !== 'string') {
    throw new HalNativeConfigError('must be a string', { index, field });
  }
  if (CONTROL_CHARS.test(value)) {
    throw new HalNativeConfigError('must not contain control characters', { index, field });
  }
  return value;
}

function parseEntry(raw: unknown, index: number): EmbeddedPluginConfig {
  if (!isRecord(raw)) {
    throw new HalNativeConfigError('must be an object', { index });
  }
  for (const key of Object.keys(raw)) {
    if (!ENTRY_KEYS.has(key)) {
      throw new HalNativeConfigError(`unknown option '${key}'`, { index, field: key });
    }
  }

  const artifact = raw.artifact;
  if (typeof artifact !== 'string' || artifact.trim() === '') {
    throw new HalNativeConfigError('is required and must be a non-empty string', {
      index,
      field: 'artifact',
    });
  }

  const pluginClass = raw.pluginClass;
  if (typeof pluginClass === 'string' && pluginClass.includes('$')) {
    throw new HalNativeConfigError(
      `must not contain '$'; write the source name of a nested class (com.example.Outer.Inner, not com.example.Outer$Inner), got ${JSON.stringify(pluginClass)}`,
      { index, field: 'pluginClass' },
    );
  }
  if (typeof pluginClass !== 'string' || !FQCN.test(pluginClass)) {
    throw new HalNativeConfigError(
      `must be a fully qualified JVM class name (e.g. com.example.MyPlugin), got ${JSON.stringify(pluginClass)}`,
      { index, field: 'pluginClass' },
    );
  }

  const exposureRaw = raw.exposure ?? 'private';
  if (exposureRaw !== 'private' && exposureRaw !== 'shared') {
    throw new HalNativeConfigError(
      `must be 'private' or 'shared', got ${JSON.stringify(exposureRaw)}`,
      { index, field: 'exposure' },
    );
  }

  const pluginId = optionalString(raw.pluginId, index, 'pluginId');
  if (exposureRaw === 'shared' && (pluginId === undefined || pluginId.trim() === '')) {
    throw new HalNativeConfigError("is required (non-empty) when exposure is 'shared'", {
      index,
      field: 'pluginId',
    });
  }
  if (pluginId !== undefined && pluginId.trim() === '') {
    throw new HalNativeConfigError('must not be empty', { index, field: 'pluginId' });
  }

  const label = optionalString(raw.label, index, 'label');

  const version = raw.version;
  if (version !== undefined && (typeof version !== 'number' || !Number.isSafeInteger(version) || version < 0 || version > MAX_INT)) {
    throw new HalNativeConfigError(
      `must be an integer between 0 and ${MAX_INT}, got ${JSON.stringify(version)}`,
      { index, field: 'version' },
    );
  }

  const entry: EmbeddedPluginConfig = { artifact: artifact.trim(), pluginClass, exposure: exposureRaw };
  if (pluginId !== undefined) entry.pluginId = pluginId;
  if (label !== undefined) entry.label = label;
  if (version !== undefined) entry.version = version;
  return entry;
}

function parseMavenUrl(
  value: unknown,
  field = 'mavenUrl',
  allowFile = false,
): string {
  if (typeof value !== 'string') {
    throw new HalNativeConfigError('must be a string', { field });
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    throw new HalNativeConfigError(`must be a valid URL, got ${JSON.stringify(value)}`, {
      field,
    });
  }
  if (url.protocol !== 'https:' && !(allowFile && url.protocol === 'file:')) {
    throw new HalNativeConfigError(
      `must use ${allowFile ? 'https or file' : 'https'}, got ${JSON.stringify(value)}`,
      { field },
    );
  }
  if (url.username !== '' || url.password !== '') {
    throw new HalNativeConfigError(
      'must not contain credentials (user:pass@); put them in gradle.properties or environment variables',
      { field },
    );
  }
  // The URL is pasted into Gradle scripts inside quotes: refuse anything that could break out.
  if (/[\s"'\\$`]/.test(value)) {
    throw new HalNativeConfigError(
      'must not contain whitespace, quotes, backslashes, $ or backticks',
      { field },
    );
  }
  return value;
}

/**
 * Validates the plugin options shared by `app.json` (Expo) and `capacitor.config`
 * (`plugins.HalClient`) and applies defaults. `undefined`/`null` input means "no options".
 */
export function parseHalNativeConfig(
  input: unknown,
  opts: { packageVersion: string },
): HalNativeConfig {
  const raw = input === undefined || input === null ? {} : input;
  if (!isRecord(raw)) {
    throw new HalNativeConfigError('configuration must be an object');
  }
  for (const key of Object.keys(raw)) {
    if (!TOP_KEYS.has(key)) {
      throw new HalNativeConfigError(`unknown option '${key}'`, { field: key });
    }
  }

  const sdkVersion = raw.sdkVersion === undefined ? opts.packageVersion : raw.sdkVersion;
  if (typeof sdkVersion !== 'string' || !SDK_VERSION.test(sdkVersion)) {
    throw new HalNativeConfigError(
      `must be a version string such as 0.0.17, got ${JSON.stringify(sdkVersion)}`,
      { field: 'sdkVersion' },
    );
  }

  const mavenUrl = parseMavenUrl(raw.mavenUrl ?? DEFAULT_MAVEN_URL);

  const mavenLocal = raw.mavenLocal === undefined ? false : raw.mavenLocal;
  if (typeof mavenLocal !== 'boolean') {
    throw new HalNativeConfigError('must be a boolean', { field: 'mavenLocal' });
  }

  const extraRaw = raw.extraMavenRepositories === undefined ? [] : raw.extraMavenRepositories;
  if (!Array.isArray(extraRaw)) {
    throw new HalNativeConfigError('must be an array of URLs', { field: 'extraMavenRepositories' });
  }
  const extraMavenRepositories = extraRaw.map((u, i) =>
    parseMavenUrl(u, `extraMavenRepositories[${i}]`, true),
  );

  const list = raw.embeddedPlugins === undefined ? [] : raw.embeddedPlugins;
  if (!Array.isArray(list)) {
    throw new HalNativeConfigError('must be an array', { field: 'embeddedPlugins' });
  }

  const embeddedPlugins = list.map(parseEntry);

  const classes = new Map<string, number>();
  const sharedIds = new Map<string, number>();
  embeddedPlugins.forEach((p, index) => {
    const firstClass = classes.get(p.pluginClass);
    if (firstClass !== undefined) {
      throw new HalNativeConfigError(
        `'${p.pluginClass}' is already declared at embeddedPlugins[${firstClass}]`,
        { index, field: 'pluginClass' },
      );
    }
    classes.set(p.pluginClass, index);
    if (p.exposure === 'shared') {
      const firstId = sharedIds.get(p.pluginId!);
      if (firstId !== undefined) {
        throw new HalNativeConfigError(
          `Plugin '${p.pluginId}' is declared twice (also at embeddedPlugins[${firstId}])`,
          { index, field: 'pluginId' },
        );
      }
      sharedIds.set(p.pluginId!, index);
    }
  });

  if (sharedIds.size > MAX_SHARED_PLUGINS) {
    throw new HalNativeConfigError(
      `At most ${MAX_SHARED_PLUGINS} plugins can be exposed to HAL from one app, got ${sharedIds.size}: ` +
        [...sharedIds.keys()].join(', '),
      { field: 'embeddedPlugins' },
    );
  }

  return { embeddedPlugins, mavenUrl, sdkVersion, mavenLocal, extraMavenRepositories };
}
