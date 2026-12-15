import type { HalNativeConfig } from './config.js';
import { HalNativeConfigError } from './errors.js';

export const HAL_GROUP = 'dev.duma.android.hal';

const SHORT_NAME = /^[A-Za-z0-9][A-Za-z0-9._-]*$/;
const COORD_PART = /^[A-Za-z0-9][A-Za-z0-9._+-]*$/;

/**
 * Short name -> `dev.duma.android.hal:<name>:<sdkVersion>`; full `group:name:version` passes through.
 * Anything else (classifiers, ranges, whitespace, quotes) is rejected.
 */
export function resolveArtifact(artifact: string, sdkVersion: string): string {
  if (SHORT_NAME.test(artifact)) return `${HAL_GROUP}:${artifact}:${sdkVersion}`;
  const parts = artifact.split(':');
  if (parts.length === 3 && parts.every((p) => COORD_PART.test(p))) return artifact;
  throw new HalNativeConfigError(
    `invalid artifact ${JSON.stringify(artifact)}: expected a short name or group:name:version`,
    { field: 'artifact' },
  );
}

/**
 * Ordered, de-duplicated `implementation` coordinates: bridge always; embedded when there is any
 * embedded plugin; provider when any plugin is shared; then each plugin artifact.
 */
export function gradleDependencies(config: HalNativeConfig): string[] {
  const v = config.sdkVersion;
  const out: string[] = [`${HAL_GROUP}:hal-client-bridge:${v}`];
  const plugins = config.embeddedPlugins;
  if (plugins.length > 0) out.push(`${HAL_GROUP}:hal-client-embedded:${v}`);
  if (plugins.some((p) => p.exposure === 'shared')) out.push(`${HAL_GROUP}:hal-client-provider:${v}`);
  plugins.forEach((p, index) => {
    try {
      out.push(resolveArtifact(p.artifact, v));
    } catch (e) {
      if (e instanceof HalNativeConfigError) {
        throw new HalNativeConfigError(e.message.replace(/^artifact: /, ''), { index, field: 'artifact' });
      }
      throw e;
    }
  });
  return [...new Set(out)];
}

/**
 * Repository declarations in both Gradle dialects, one per line, no trailing newline (stable text, so
 * adapters can wrap it in `upsertBlock` markers idempotently). Order: `mavenLocal()` (dev only, when
 * enabled), the HAL repo, then `extraMavenRepositories`. Duplicate URLs are emitted once.
 */
export function gradleRepositoryBlock(config: HalNativeConfig): { kotlin: string; groovy: string } {
  const urls = [...new Set([config.mavenUrl, ...config.extraMavenRepositories])];
  const kotlin = urls.map((u) => `maven { url = uri("${u}") }`);
  const groovy = urls.map((u) => `maven { url '${u}' }`);
  if (config.mavenLocal) {
    kotlin.unshift('mavenLocal()');
    groovy.unshift('mavenLocal()');
  }
  return { kotlin: kotlin.join('\n'), groovy: groovy.join('\n') };
}
