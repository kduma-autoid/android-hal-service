import { defineConfig } from 'tsup';

// No `"type": "module"` in package.json: `.js` is CommonJS (Expo `require`s `app.plugin.js` and the plugin),
// `.mjs` is the ESM build of the JS API.
export default defineConfig([
  {
    entry: ['src/index.ts'],
    format: ['cjs', 'esm'],
    dts: true,
    clean: true,
    tsconfig: 'tsconfig.build.json',
    // Provided by the app (Expo SDK / React Native), never bundled.
    external: ['expo', 'react-native'],
  },
  {
    // Config plugin, loaded by `expo prebuild` through app.plugin.js (Node, CommonJS).
    entry: { index: 'plugin/src/index.ts' },
    outDir: 'plugin/dist',
    format: ['cjs'],
    platform: 'node',
    dts: true,
    clean: true,
    tsconfig: 'tsconfig.build.json',
    // `expo/config-plugins` comes from the app's own `expo` so mods run against its config-plugins version.
    external: ['expo', 'expo/config-plugins'],
  },
]);
