import { cpSync, mkdtempSync, readFileSync, existsSync, writeFileSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

export const FIXTURES = new URL('../fixtures/', import.meta.url).pathname;

export interface AppProject {
  root: string;
  android: string;
  read(rel: string): string;
  exists(rel: string): boolean;
  write(rel: string, text: string): void;
  /** Writes capacitor.config.json. */
  config(halClient: unknown, extra?: Record<string, unknown>): void;
}

/** A fresh copy of a fixture Android project inside a temp Capacitor app root. */
export function appProject(fixture: 'capacitor-9-android' | 'settings-drm' = 'capacitor-9-android'): AppProject {
  const root = mkdtempSync(join(tmpdir(), 'hal-cap-sync-'));
  const android = join(root, 'android');
  cpSync(join(FIXTURES, fixture), android, { recursive: true });
  writeFileSync(join(root, 'package.json'), '{"name":"app","version":"1.0.0"}\n');
  const project: AppProject = {
    root,
    android,
    read: (rel) => readFileSync(join(android, rel), 'utf8'),
    exists: (rel) => existsSync(join(android, rel)),
    write: (rel, text) => {
      mkdirSync(join(android, rel, '..'), { recursive: true });
      writeFileSync(join(android, rel), text);
    },
    config: (halClient, extra = {}) =>
      writeFileSync(
        join(root, 'capacitor.config.json'),
        JSON.stringify({ appId: 'dev.test.app', appName: 'App', webDir: 'dist', ...extra, plugins: halClient === undefined ? {} : { HalClient: halClient } }, null, 2),
      ),
  };
  return project;
}

export const DEMO_SHARED = {
  embeddedPlugins: [
    {
      artifact: 'plugin-generic-demo-lib',
      pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
      exposure: 'shared',
      pluginId: 'demo.alpha',
      label: 'Demo Alpha',
    },
  ],
};

export const PATCHED_FILES = ['build.gradle', 'app/build.gradle', 'app/src/main/AndroidManifest.xml'] as const;
export const REGISTRY = 'app/src/main/java/dev/duma/android/hal/generated/HalGeneratedPlugins.kt';
