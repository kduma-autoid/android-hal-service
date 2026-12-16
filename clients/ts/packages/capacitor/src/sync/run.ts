import { resolve } from 'node:path';
import { HalNativeConfigError, parseHalNativeConfig } from '@kduma-autoid/hal-client-native-config';
import { loadCapacitorConfig, SyncError } from './load-config.js';
import type { CapacitorCliLoader } from './load-config.js';
import { patchAndroidProject } from './patch-android.js';
import type { SyncResult } from './patch-android.js';
import { PACKAGE_VERSION } from './version.js';

export interface SyncOptions {
  /** App root; default `CAPACITOR_ROOT_DIR` or the current directory. */
  projectDir?: string;
  env?: NodeJS.ProcessEnv;
  /** Replaces the `@capacitor/cli` config loader (tests). */
  cliLoader?: CapacitorCliLoader;
  log?: (line: string) => void;
}

export interface SyncOutcome {
  /** `skipped`: not the Android platform. */
  status: 'synced' | 'skipped';
  result?: SyncResult;
}

/**
 * The `capacitor:sync:after` hook: `plugins.HalClient` of the Capacitor config -> validated native
 * configuration -> idempotent patches of the Android project (see `patchAndroidProject`).
 * Throws `SyncError` / `HalNativeConfigError` (invalid config) for the CLI to turn into exit code 1.
 */
export async function runSync(options: SyncOptions = {}): Promise<SyncOutcome> {
  const env = options.env ?? process.env;
  const log = options.log ?? ((line) => console.log(line));
  const platform = env.CAPACITOR_PLATFORM_NAME;
  if (platform !== undefined && platform !== '' && platform !== 'android') {
    log(`hal-capacitor-sync: skipping platform '${platform}' (HAL is Android only)`);
    return { status: 'skipped' };
  }
  const rootDir = resolve(options.projectDir ?? env.CAPACITOR_ROOT_DIR ?? process.cwd());
  const loaded = await loadCapacitorConfig(rootDir, env, options.cliLoader);
  const config = parseHalNativeConfig(loaded.halConfig, { packageVersion: PACKAGE_VERSION });
  const result = patchAndroidProject(loaded.androidDir, config);

  for (const w of result.warnings) log(`hal-capacitor-sync: warning: ${w}`);
  const embedded = config.embeddedPlugins.length;
  const summary = `${embedded} embedded plugin${embedded === 1 ? '' : 's'}, HAL SDK ${config.sdkVersion}`;
  if (result.changed.length === 0) log(`hal-capacitor-sync: android project already up to date (${summary})`);
  else {
    log(`hal-capacitor-sync: updated android project (${summary})`);
    for (const f of result.changed) log(`  ${f}`);
  }
  return { status: 'synced', result };
}

/** Reads `--project <dir>`/`--project=<dir>`/`--help`; unknown arguments are an error. */
export function parseArgs(argv: readonly string[]): { projectDir?: string; help: boolean } {
  let projectDir: string | undefined;
  let help = false;
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--help' || a === '-h') help = true;
    else if (a === '--project') {
      const v = argv[++i];
      if (!v) throw new SyncError('--project needs a directory');
      projectDir = v;
    } else if (a.startsWith('--project=')) projectDir = a.slice('--project='.length);
    else throw new SyncError(`unknown argument '${a}' (see --help)`);
  }
  return { projectDir, help };
}

export const USAGE = `Usage: hal-capacitor-sync [--project <dir>]

Applies plugins.HalClient of the Capacitor config to the Android project: Maven repositories,
dependencies, provider <service> declarations and HalGeneratedPlugins.kt. Idempotent.
Add it as the "capacitor:sync:after" script of the app's package.json.
Exit code 1 on an invalid configuration.`;

/** CLI body; returns the process exit code. */
export async function main(
  argv: readonly string[],
  env: NodeJS.ProcessEnv = process.env,
  io: { log: (l: string) => void; error: (l: string) => void } = { log: console.log, error: console.error },
): Promise<number> {
  try {
    const args = parseArgs(argv);
    if (args.help) {
      io.log(USAGE);
      return 0;
    }
    await runSync({ projectDir: args.projectDir, env, log: io.log });
    return 0;
  } catch (e) {
    if (e instanceof HalNativeConfigError) {
      io.error(`hal-capacitor-sync: invalid plugins.HalClient configuration: ${e.message}`);
    } else if (e instanceof SyncError) {
      io.error(`hal-capacitor-sync: ${e.message}`);
    } else {
      io.error(`hal-capacitor-sync: ${(e as Error)?.stack ?? String(e)}`);
    }
    return 1;
  }
}
