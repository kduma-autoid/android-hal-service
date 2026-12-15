import { gradleDependencies, gradleRepositoryBlock, upsertBlock } from '@kduma-autoid/hal-client-native-config';
import type { HalNativeConfig } from '@kduma-autoid/hal-client-native-config';

const REPOSITORIES_ID = 'hal-client-expo.repositories';
const DEPENDENCIES_ID = 'hal-client-expo.dependencies';

/**
 * Adds the HAL Maven repositories to the root `build.gradle` as a separate trailing `allprojects` block.
 * A block of its own (instead of an edit inside Expo's template `allprojects { repositories { ... } }`)
 * keeps the patch independent of the template layout, and since it comes last, google()/mavenCentral()
 * are consulted first for everything that is not a HAL artifact.
 */
export function patchProjectBuildGradle(contents: string, config: HalNativeConfig, language: 'groovy' | 'kt'): string {
  const repositories = gradleRepositoryBlock(config)[language === 'kt' ? 'kotlin' : 'groovy'];
  const block = `allprojects {\n  repositories {\n${repositories
    .split('\n')
    .map((l) => `    ${l}`)
    .join('\n')}\n  }\n}`;
  return upsertBlock(contents, REPOSITORIES_ID, block, 'end', { file: 'android/build.gradle' });
}

/** Adds the HAL dependencies as a marked block at the top of the app module's `dependencies { }`. */
export function patchAppBuildGradle(contents: string, config: HalNativeConfig): string {
  const block = gradleDependencies(config)
    .map((coordinate) => `implementation("${coordinate}")`)
    .join('\n');
  return upsertBlock(contents, DEPENDENCIES_ID, block, { after: /^dependencies\s*\{/ }, {
    indent: '    ',
    file: 'android/app/build.gradle',
  });
}
