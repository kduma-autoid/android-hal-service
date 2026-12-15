import { defineConfig } from 'tsup';

export default defineConfig({
  entry: ['src/index.ts', 'src/http.ts', 'src/ws.ts', 'src/web.ts'],
  format: ['cjs', 'esm'],
  dts: true,
  clean: true,
  tsconfig: 'tsconfig.build.json',
});
