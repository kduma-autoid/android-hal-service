import { AndroidConfig, withAndroidManifest, withAppBuildGradle, withDangerousMod, withProjectBuildGradle } from 'expo/config-plugins';
import type { ConfigPlugin } from 'expo/config-plugins';
import { syncGeneratedRegistryFile } from '@kduma-autoid/hal-client-native-config';
import { patchAppBuildGradle, patchProjectBuildGradle } from './gradle.js';
import { patchProviderServices } from './manifest.js';
import { resolveConfig } from './options.js';
import type { HalClientPluginOptions } from './options.js';

export type { HalClientPluginOptions } from './options.js';

/**
 * Config plugin of `@kduma-autoid/hal-client-expo`. During `expo prebuild` it
 * 1. adds the HAL Maven repository to the root `build.gradle`,
 * 2. adds the HAL dependencies (bridge, embedded host, provider, plugin artifacts) to `app/build.gradle`,
 * 3. declares the provider `<service>` slots of `shared` plugins in `AndroidManifest.xml`,
 * 4. writes (or removes) `HalGeneratedPlugins.kt`, the registry the bridge loads at process start.
 *
 * Every step is idempotent: running prebuild again, with or without `--clean`, produces identical files.
 */
const withHalClient: ConfigPlugin<HalClientPluginOptions | void> = (config, options) => {
  const halConfig = resolveConfig(options);

  config = withProjectBuildGradle(config, (c) => {
    c.modResults.contents = patchProjectBuildGradle(c.modResults.contents, halConfig, c.modResults.language);
    return c;
  });

  config = withAppBuildGradle(config, (c) => {
    c.modResults.contents = patchAppBuildGradle(c.modResults.contents, halConfig);
    return c;
  });

  config = withAndroidManifest(config, (c) => {
    patchProviderServices(AndroidConfig.Manifest.getMainApplicationOrThrow(c.modResults), halConfig);
    return c;
  });

  // Dangerous mods run before the base mods, on the freshly templated (or existing) android/ directory.
  config = withDangerousMod(config, [
    'android',
    (c) => {
      syncGeneratedRegistryFile(c.modRequest.platformProjectRoot, halConfig);
      return c;
    },
  ]);

  return config;
};

export default withHalClient;
