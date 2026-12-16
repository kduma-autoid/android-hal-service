import { existsSync, readFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import {
  GENERATED_REGISTRY_RELATIVE_PATH,
  gradleDependencies,
  gradleRepositoryBlock,
  providerServicesXml,
  sharedPluginDeclarations,
  syncGeneratedRegistryFile,
  updateTextFile,
  upsertBlock,
} from '@kduma-autoid/hal-client-native-config';
import type { HalNativeConfig } from '@kduma-autoid/hal-client-native-config';
import { SyncError } from './load-config.js';

/** Marker ids, so users can find and (rarely) remove the blocks: `// <hal:repositories>` ... */
export const MARKER_REPOSITORIES = 'repositories';
export const MARKER_DEPENDENCIES = 'dependencies';
export const MARKER_PROVIDER = 'provider-services';

const INDENT_UNIT = '    ';

interface GradleFile {
  path: string;
  kotlin: boolean;
}

function findGradleFile(dir: string, base: string): GradleFile | undefined {
  for (const [name, kotlin] of [[`${base}.gradle`, false], [`${base}.gradle.kts`, true]] as const) {
    const path = join(dir, name);
    if (existsSync(path)) return { path, kotlin };
  }
  return undefined;
}

/** Lines keep their terminators so the rest of the file stays byte-identical. */
function splitKeepEol(text: string): string[] {
  return text.match(/[^\n]*\n|[^\n]+$/g) ?? [];
}

/**
 * Index (in `lines`, starting the search at `from`) of the line that closes the `{` opened on line
 * `from`; -1 if unbalanced. Counts braces per line, which is enough for Gradle build scripts
 * (string literals with braces are `$var`/`${...}` pairs that balance).
 */
function closingLine(lines: string[], from: number): number {
  let depth = 0;
  for (let i = from; i < lines.length; i++) {
    for (const ch of lines[i]) {
      if (ch === '{') depth++;
      else if (ch === '}' && --depth === 0) return i;
    }
  }
  return -1;
}

/**
 * Inserts/updates/removes a marker block located by two anchors: the first line matching `region`
 * opens the scope, the first line matching `anchor` after it is the block's anchor. `place: 'start'`
 * puts the block right after the anchor line, `'end'` right before the line closing the anchor's
 * `{ ... }` (used for repositories: the HAL repository must come after google()/mavenCentral() so
 * that it never gets asked for, or shadows, third-party artifacts). The block's position is
 * remembered by its markers afterwards, so later runs ignore both anchors.
 */
function upsertScopedBlock(
  text: string,
  id: string,
  block: string,
  scope: { region: RegExp; anchor: RegExp; what: string; place?: 'start' | 'end' },
  file: string,
): string {
  const open = `// <hal:${id}>`;
  if (text.includes(open) || block.trim() === '') {
    return upsertBlock(text, id, block, 'end', { file });
  }
  const missing = () =>
    new SyncError(
      `${file}: cannot find ${scope.what}; add the HAL ${id} manually between the markers // <hal:${id}> ... // </hal:${id}>`,
    );
  const lines = splitKeepEol(text);
  const regionAt = lines.findIndex((l) => scope.region.test(l));
  if (regionAt < 0) throw missing();
  const anchorAt = lines.findIndex((l, i) => i >= regionAt && scope.anchor.test(l));
  if (anchorAt < 0) throw missing();
  const indent = /^\s*/.exec(lines[anchorAt])![0] + INDENT_UNIT;

  if (scope.place === 'end') {
    const closeAt = closingLine(lines, anchorAt);
    if (closeAt < 0) throw missing();
    const before = lines.slice(0, closeAt).join('');
    return upsertBlock(before, id, block, 'end', { file, indent }) + lines.slice(closeAt).join('');
  }
  const head = lines.slice(0, regionAt).join('');
  const tail = lines.slice(regionAt).join('');
  return head + upsertBlock(tail, id, block, { after: scope.anchor }, { file, indent });
}

export interface SyncResult {
  /** Files written or removed, relative to the Android project. */
  changed: string[];
  warnings: string[];
}

/**
 * Brings the Android project in line with `config` (idempotent):
 * - Maven repositories (`mavenLocal()` for development, the HAL repo, extras): in `settings.gradle`'s
 *   `dependencyResolutionManagement { repositories }` when the project uses it, otherwise in the root
 *   `build.gradle`'s `allprojects { repositories }` (Capacitor 9 template). Always present: the plugin
 *   module itself depends on `hal-client-bridge`.
 * - App dependencies in `app/build.gradle(.kts)`: bridge, embedded, provider and the plugin artifacts.
 * - `<service>` elements of the shared plugins in `app/src/main/AndroidManifest.xml`; removed when none.
 * - `HalGeneratedPlugins.kt`; removed when there are no embedded plugins.
 */
export function patchAndroidProject(androidDir: string, config: HalNativeConfig): SyncResult {
  if (!existsSync(androidDir)) {
    throw new SyncError(`Android project not found at ${androidDir}; run \`npx cap add android\` first`);
  }
  const result: SyncResult = { changed: [], warnings: [] };
  const rel = (p: string) => relative(androidDir, p).split('\\').join('/');
  const note = (changed: boolean, path: string) => {
    if (changed) result.changed.push(rel(path));
  };

  // --- repositories
  const repos = gradleRepositoryBlock(config);
  const settings = findGradleFile(androidDir, 'settings');
  const root = findGradleFile(androidDir, 'build');
  if (!root && !settings) {
    throw new SyncError(`No build.gradle or settings.gradle in ${androidDir}`);
  }
  const settingsText = settings ? readFileSync(settings.path, 'utf8') : '';
  const useSettings =
    settings !== undefined &&
    (/dependencyResolutionManagement\s*\{/.test(settingsText) || settingsText.includes('// <hal:repositories>'));
  if (useSettings && settings) {
    note(
      updateTextFile(settings.path, (t) =>
        upsertScopedBlock(
          t,
          MARKER_REPOSITORIES,
          settings.kotlin ? repos.kotlin : repos.groovy,
          { region: /dependencyResolutionManagement\s*\{/, anchor: /\brepositories\s*\{\s*$/, place: 'end', what: 'dependencyResolutionManagement { repositories { in settings.gradle' },
          rel(settings.path),
        ),
      ),
      settings.path,
    );
  } else if (root) {
    note(
      updateTextFile(root.path, (t) =>
        upsertScopedBlock(
          t,
          MARKER_REPOSITORIES,
          root.kotlin ? repos.kotlin : repos.groovy,
          { region: /^\s*allprojects\s*\{/, anchor: /\brepositories\s*\{\s*$/, place: 'end', what: 'allprojects { repositories { in build.gradle' },
          rel(root.path),
        ),
      ),
      root.path,
    );
    if (root.kotlin === false) {
      const major = /com\.android\.tools\.build:gradle:(\d+)/.exec(readFileSync(root.path, 'utf8'))?.[1];
      if (major !== undefined && Number(major) < 9 && config.embeddedPlugins.length > 0) {
        result.warnings.push(
          `Android Gradle Plugin ${major}.x detected: HalGeneratedPlugins.kt needs Kotlin support in the app module ` +
            "(AGP 9+ has it built in; older versions need `apply plugin: 'kotlin-android'`).",
        );
      }
    }
  }

  // --- app dependencies
  const app = findGradleFile(join(androidDir, 'app'), 'build');
  if (!app) throw new SyncError(`No app/build.gradle(.kts) in ${androidDir}`);
  const deps = gradleDependencies(config)
    .map((c) => (app.kotlin ? `implementation("${c}")` : `implementation "${c}"`))
    .join('\n');
  note(
    updateTextFile(app.path, (t) =>
      upsertScopedBlock(
        t,
        MARKER_DEPENDENCIES,
        deps,
        { region: /^dependencies\s*\{/, anchor: /^dependencies\s*\{\s*$/, what: 'the top-level dependencies { block in app/build.gradle' },
        rel(app.path),
      ),
    ),
    app.path,
  );

  // --- provider services
  const manifest = join(androidDir, 'app', 'src', 'main', 'AndroidManifest.xml');
  const services = providerServicesXml(config, '');
  const hasShared = sharedPluginDeclarations(config).length > 0;
  note(
    updateTextFile(
      manifest,
      (t) => {
        if (hasShared && !/<\/application\s*>/.test(t)) {
          throw new SyncError(`${rel(manifest)}: no </application> element to add the HAL provider services to`);
        }
        return upsertBlock(t, MARKER_PROVIDER, services, { before: /<\/application\s*>/ }, {
          comment: 'xml',
          indent: INDENT_UNIT + INDENT_UNIT,
          file: rel(manifest),
        });
      },
      { optional: !hasShared },
    ),
    manifest,
  );

  // --- generated registry
  const registryPath = join(androidDir, GENERATED_REGISTRY_RELATIVE_PATH);
  const existedBefore = existsSync(registryPath);
  const before = existedBefore ? readFileSync(registryPath, 'utf8') : undefined;
  syncGeneratedRegistryFile(androidDir, config);
  const after = existsSync(registryPath) ? readFileSync(registryPath, 'utf8') : undefined;
  if (before !== after) result.changed.push(rel(registryPath));

  return result;
}
