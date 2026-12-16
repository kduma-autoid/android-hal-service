import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { HalNativeConfigError, parseHalNativeConfig } from '@kduma-autoid/hal-client-native-config';
import type { HalNativeConfig } from '@kduma-autoid/hal-client-native-config';

/** Plugin options (`app.json` -> `expo.plugins`); identical to Capacitor's `plugins.HalClient`. */
export interface HalClientPluginOptions {
  embeddedPlugins?: Array<{
    /** Short name (`plugin-generic-demo-lib`) or full `group:name:version`. */
    artifact: string;
    /** Fully qualified class of the `HalPlugin` implementation (public, no-arg constructor). */
    pluginClass: string;
    /** `private` (default): only this app's own client sees it. `shared`: also published to HAL (needs `pluginId`). */
    exposure?: 'private' | 'shared';
    /** Required when `exposure` is `shared`. */
    pluginId?: string;
    label?: string;
    version?: number;
  }>;
  /** Maven repository serving the HAL artifacts. */
  mavenUrl?: string;
  /** HAL release to depend on. Default: the version of this npm package. */
  sdkVersion?: string;
  /** Development only: resolve artifacts from `~/.m2` first. */
  mavenLocal?: boolean;
  /** Development only: extra repositories (`https:` or `file:` URLs). */
  extraMavenRepositories?: string[];
}

export const PACKAGE_NAME = '@kduma-autoid/hal-client-expo';

/** Version of this npm package. Both `plugin/src` and `plugin/dist` sit two levels below the package root. */
export function packageVersion(): string {
  const pkg = JSON.parse(readFileSync(join(__dirname, '..', '..', 'package.json'), 'utf8')) as { version: string };
  return pkg.version;
}

/** Validates the options; errors name the offending entry and are prefixed with the package name. */
export function resolveConfig(options: HalClientPluginOptions | void | null): HalNativeConfig {
  try {
    return parseHalNativeConfig(options ?? undefined, { packageVersion: packageVersion() });
  } catch (e) {
    if (e instanceof HalNativeConfigError) {
      throw new Error(`${PACKAGE_NAME}: invalid plugin options: ${e.message}`);
    }
    throw e;
  }
}
