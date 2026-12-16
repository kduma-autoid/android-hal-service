import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { loadCapacitorConfig, SyncError } from '../sync.js';
import { appProject, DEMO_SHARED } from './helpers/android-project.js';

describe('loadCapacitorConfig', () => {
  it('prefers the evaluated config Capacitor exports to its hooks (CAPACITOR_CONFIG, TypeScript configs included)', async () => {
    const p = appProject();
    p.config({ embeddedPlugins: [] }); // on disk: ignored
    const loaded = await loadCapacitorConfig(
      '/somewhere/else',
      { CAPACITOR_CONFIG: JSON.stringify({ plugins: { HalClient: DEMO_SHARED }, android: { path: 'native' } }), CAPACITOR_ROOT_DIR: p.root },
      async () => {
        throw new Error('the CLI loader must not run in hook mode');
      },
    );
    expect(loaded).toMatchObject({ rootDir: p.root, androidDir: join(p.root, 'native'), halConfig: DEMO_SHARED, source: 'capacitor-hook' });
  });

  it('uses the @capacitor/cli loader when it is available, taking its android directory', async () => {
    const loaded = await loadCapacitorConfig('/app', {}, async (root) => {
      expect(root).toBe('/app');
      return { extConfig: { plugins: { HalClient: { mavenLocal: true } } }, androidDir: '/app/platforms/android' };
    });
    expect(loaded).toMatchObject({ androidDir: '/app/platforms/android', halConfig: { mavenLocal: true }, source: 'capacitor-cli' });
  });

  it('falls back to capacitor.config.json', async () => {
    const p = appProject();
    p.config(DEMO_SHARED, { android: { path: 'droid' } });
    const loaded = await loadCapacitorConfig(p.root, {}, async () => undefined);
    expect(loaded).toMatchObject({ androidDir: join(p.root, 'droid'), halConfig: DEMO_SHARED, source: 'config-json' });
  });

  it('falls back to capacitor.config.js (ESM default export and CommonJS)', async () => {
    const p = appProject();
    writeFileSync(join(p.root, 'capacitor.config.mjs'), `export default { plugins: { HalClient: { sdkVersion: '9.9.9' } } };\n`);
    expect(await loadCapacitorConfig(p.root, {}, async () => undefined)).toMatchObject({
      halConfig: { sdkVersion: '9.9.9' },
      source: 'config-js',
    });
    const q = appProject();
    writeFileSync(join(q.root, 'capacitor.config.cjs'), `module.exports = { plugins: { HalClient: { sdkVersion: '8.8.8' } } };\n`);
    expect((await loadCapacitorConfig(q.root, {}, async () => undefined)).halConfig).toEqual({ sdkVersion: '8.8.8' });
  });

  it('explains how to proceed for capacitor.config.ts without the CLI', async () => {
    const p = appProject();
    writeFileSync(join(p.root, 'capacitor.config.ts'), 'export default {};\n');
    await expect(loadCapacitorConfig(p.root, {}, async () => undefined)).rejects.toThrow(/@capacitor\/cli.*cap sync/s);
  });

  it('reports a missing or broken config', async () => {
    const empty = appProject();
    await expect(loadCapacitorConfig(empty.root, {}, async () => undefined)).rejects.toBeInstanceOf(SyncError);
    const broken = appProject();
    writeFileSync(join(broken.root, 'capacitor.config.json'), '{ nope');
    await expect(loadCapacitorConfig(broken.root, {}, async () => undefined)).rejects.toThrow(/Could not parse/);
    await expect(loadCapacitorConfig(broken.root, { CAPACITOR_CONFIG: '{ nope' })).rejects.toThrow(/CAPACITOR_CONFIG is not valid JSON/);
  });

  it('treats a config without plugins.HalClient as "no options"', async () => {
    const p = appProject();
    mkdirSync(p.android, { recursive: true });
    p.config(undefined);
    const loaded = await loadCapacitorConfig(p.root, {}, async () => undefined);
    expect(loaded.halConfig).toBeUndefined();
  });
});
