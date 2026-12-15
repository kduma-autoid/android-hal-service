import { readFileSync } from 'node:fs';
import { defineConfig } from 'tsup';

const { version } = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8')) as { version: string };

export default defineConfig({
  // `index` is browser code (the Capacitor runtime), `sync`/`cli` are Node-only build tooling.
  entry: ['src/index.ts', 'src/sync.ts', 'src/cli.ts'],
  format: ['cjs', 'esm'],
  platform: 'node',
  dts: { entry: ['src/index.ts', 'src/sync.ts'] },
  clean: true,
  tsconfig: 'tsconfig.build.json',
  define: { __HAL_PACKAGE_VERSION__: JSON.stringify(version) },
});
