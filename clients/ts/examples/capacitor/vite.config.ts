import { defineConfig } from 'vite';

// `base: './'`: the Android WebView serves the bundle from https://localhost/, a relative base keeps both working.
export default defineConfig({
  base: './',
});
