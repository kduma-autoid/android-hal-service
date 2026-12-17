import { defineConfig } from 'vitepress'
import hardware from '../.generated/hardware.json'

const base = process.env.DOCS_BASE || '/docs/'
const group = (text: string, folder: string, pages: [string, string][]) => ({
  text,
  collapsed: true,
  items: pages.map(([label, slug]) => ({ text: label, link: `/${folder}/${slug}` })),
})

export default defineConfig({
  lang: 'en',
  title: 'HAL Service',
  description: 'Developer documentation for integrating HAL Service.',
  base,
  assetsDir: process.env.DOCS_ASSETS_DIR || 'assets',
  srcDir: 'content',
  srcExclude: hardware.hasContracts ? [] : ['guides/creating-a-plugin.md'],
  cleanUrls: true,
  // Keep routing metadata available when a preview host blocks inline scripts.
  metaChunk: true,
  head: [['link', { rel: 'icon', href: base + 'hal-mark.svg' }]],
  markdown: {
    config(md) {
      md.core.ruler.before('normalize', 'hal-version', state => {
        state.src = state.src.replaceAll('__HAL_VERSION__', hardware.version)
      })
    },
  },
  vite: {
    define: { __HAL_DOCS_VERSION__: JSON.stringify(hardware.version) },
  },
  themeConfig: {
    logo: '/hal-mark.svg',
    nav: [
      { text: 'Getting started', link: '/getting-started/', activeMatch: '^/getting-started/' },
      { text: 'SDKs', link: '/sdks/typescript', activeMatch: '^/sdks/' },
      { text: 'Hardware', link: '/hardware/', activeMatch: '^/hardware/' },
      { text: 'API', link: '/api/', activeMatch: '^/api/' },
      { text: 'Versions', link: '/releases' },
      { text: 'Demo', link: 'https://hal.duma.dev/' },
    ],
    sidebar: [
      group('Getting started', 'getting-started', [
        ['Introduction', ''], ['Installation', 'installation'], ['First command', 'first-command'],
        ['First event', 'first-event'],
      ]),
      group('SDKs', 'sdks', [
        ['JavaScript / TypeScript', 'typescript'], ['Expo', 'expo'], ['Capacitor', 'capacitor'],
        ['Android Kotlin', 'kotlin'], ['Android Java', 'java'],
      ]),
      group('Guides', 'guides', [
        ['Authentication', 'authentication'], ['Commands and events', 'commands-and-events'],
        ['Transport selection', 'transport-selection'], ['Reconnection', 'reconnection'],
        ['Embedded plugins', 'embedded-plugins'], ['Hybrid mode', 'hybrid-mode'],
        ['Provider selection', 'provider-selection'],
        ...(hardware.hasContracts ? [['Create a plugin', 'creating-a-plugin'] as [string, string]] : []),
      ]),
      hardware.sidebar,
      group('API reference', 'api', [
        ['Overview', ''], ['TypeScript', 'typescript'], ['Kotlin / Java', 'android'], ['HTTP', 'http'],
        ['WebSocket', 'websocket'], ['AIDL', 'aidl'], ['Intent and Broadcast', 'intent-broadcast'],
      ]),
      group('Examples', 'examples', [
        ['Web', 'web'], ['Expo', 'expo'], ['Capacitor', 'capacitor'],
        ['Kotlin', 'kotlin'], ['Java', 'java'],
      ]),
    ],
    socialLinks: [{ icon: 'github', link: 'https://github.com/kduma-autoid/android-hal-service' }],
    search: { provider: 'local' },
    footer: { message: 'HAL Service developer documentation', copyright: 'Kduma AutoID' },
  },
})
