import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'dev.duma.android.hal.example.capacitor',
  appName: 'HAL Capacitor Demo',
  webDir: 'dist',
  plugins: {
    HalClient: {
      // Compiled into the app at `cap sync` time (see README): DemoAlphaPlugin, shared with the HAL Service.
      embeddedPlugins: [
        {
          artifact: 'plugin-generic-demo-lib',
          pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
          exposure: 'shared',
          pluginId: 'demo.alpha',
          label: 'Demo Alpha (Capacitor app)',
        },
      ],
      // Development only: resolve the unreleased SDK from ~/.m2 (`./gradlew publishToMavenLocal`).
      mavenLocal: true,
    },
  },
};

export default config;
