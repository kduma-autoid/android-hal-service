import { existsSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

export class SyncError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'SyncError';
  }
}

/** What the sync hook needs from the app's Capacitor configuration. */
export interface LoadedCapacitorConfig {
  /** App root (where `capacitor.config.*` and `package.json` live). */
  rootDir: string;
  /** Absolute path of the Android project (`android.path` of the config, default `android`). */
  androidDir: string;
  /** `plugins.HalClient`, unvalidated (`undefined` when absent). */
  halConfig: unknown;
  /** How the config was obtained, for log messages. */
  source: 'capacitor-hook' | 'capacitor-cli' | 'config-json' | 'config-js';
}

/** Seam for tests: stands in for `@capacitor/cli`'s `loadConfig`. */
export interface CapacitorCliLoader {
  (rootDir: string): Promise<{ extConfig: unknown; androidDir?: string } | undefined>;
}

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function fromExtConfig(
  rootDir: string,
  extConfig: unknown,
  source: LoadedCapacitorConfig['source'],
  androidDir?: string,
): LoadedCapacitorConfig {
  const ext = isRecord(extConfig) ? extConfig : {};
  const android = isRecord(ext.android) ? ext.android : {};
  const plugins = isRecord(ext.plugins) ? ext.plugins : {};
  const path = typeof android.path === 'string' && android.path !== '' ? android.path : 'android';
  return {
    rootDir,
    androidDir: androidDir ?? resolve(rootDir, path),
    halConfig: plugins.HalClient,
    source,
  };
}

/**
 * `@capacitor/cli`'s own config loader (handles `capacitor.config.ts|js|json`, `android.path`).
 * Capacitor does not export it from the package entry, so it is imported from `dist/config`; any
 * failure (CLI not installed, internals moved, TypeScript missing) returns `undefined` and the
 * documented fallback takes over. The loader reads `process.cwd()`, hence the temporary `chdir`.
 */
export const loadWithCapacitorCli: CapacitorCliLoader = async (rootDir) => {
  let mod: { loadConfig?: () => Promise<{ app: { extConfig: unknown }; android: { platformDirAbs: string } }> };
  try {
    const req = createRequire(resolve(rootDir, 'package.json'));
    mod = req('@capacitor/cli/dist/config');
  } catch {
    return undefined;
  }
  if (typeof mod.loadConfig !== 'function') return undefined;
  const previous = process.cwd();
  try {
    process.chdir(rootDir);
    const config = await mod.loadConfig();
    return { extConfig: config.app.extConfig, androidDir: config.android.platformDirAbs };
  } catch {
    return undefined;
  } finally {
    process.chdir(previous);
  }
};

async function loadFallback(rootDir: string): Promise<LoadedCapacitorConfig> {
  const json = resolve(rootDir, 'capacitor.config.json');
  if (existsSync(resolve(rootDir, 'capacitor.config.ts'))) {
    throw new SyncError(
      'capacitor.config.ts can only be evaluated by @capacitor/cli. Install it (npm i -D @capacitor/cli), or run ' +
        'this hook through `npx cap sync` (Capacitor passes the evaluated config in CAPACITOR_CONFIG), ' +
        'or use capacitor.config.json / capacitor.config.js.',
    );
  }
  for (const name of ['capacitor.config.js', 'capacitor.config.mjs', 'capacitor.config.cjs']) {
    const file = resolve(rootDir, name);
    if (!existsSync(file)) continue;
    let mod: unknown;
    try {
      mod = await import(pathToFileURL(file).href);
    } catch (e) {
      throw new SyncError(`Could not load ${name}: ${(e as Error).message}`);
    }
    const exported = isRecord(mod) && 'default' in mod ? await mod.default : mod;
    return fromExtConfig(rootDir, exported, 'config-js');
  }
  if (!existsSync(json)) {
    throw new SyncError(`No Capacitor config found in ${rootDir} (capacitor.config.json|js|ts)`);
  }
  try {
    return fromExtConfig(rootDir, JSON.parse(readFileSync(json, 'utf8')), 'config-json');
  } catch (e) {
    throw new SyncError(`Could not parse capacitor.config.json: ${(e as Error).message}`);
  }
}

/**
 * Finds `plugins.HalClient` of the app, in this order:
 * 1. `CAPACITOR_CONFIG` (JSON) and `CAPACITOR_ROOT_DIR`, which `cap sync` / `cap add` / `cap update`
 *    export to their hooks: the fully evaluated config, TypeScript configs included;
 * 2. `@capacitor/cli`'s config loader, when the CLI is installed in the app (manual runs);
 * 3. fallback: `capacitor.config.json`, or `capacitor.config.js|mjs|cjs` through `import()`.
 */
export async function loadCapacitorConfig(
  rootDir: string,
  env: NodeJS.ProcessEnv = process.env,
  cliLoader: CapacitorCliLoader = loadWithCapacitorCli,
): Promise<LoadedCapacitorConfig> {
  const hookConfig = env.CAPACITOR_CONFIG;
  if (hookConfig !== undefined && hookConfig !== '') {
    let parsed: unknown;
    try {
      parsed = JSON.parse(hookConfig);
    } catch (e) {
      throw new SyncError(`CAPACITOR_CONFIG is not valid JSON: ${(e as Error).message}`);
    }
    return fromExtConfig(resolve(env.CAPACITOR_ROOT_DIR || rootDir), parsed, 'capacitor-hook');
  }
  const viaCli = await cliLoader(rootDir);
  if (viaCli) return fromExtConfig(rootDir, viaCli.extConfig, 'capacitor-cli', viaCli.androidDir);
  return loadFallback(rootDir);
}
