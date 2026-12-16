import { defineConfig } from 'vitepress'

export default defineConfig({
  lang: 'pl',
  title: 'HAL Service',
  description: 'Dokumentacja deweloperska HAL Service dla integratorów.',
  base: process.env.DOCS_BASE || '/docs/',
  srcDir: 'content',
  cleanUrls: true,
  head: [['link', { rel: 'icon', href: (process.env.DOCS_BASE || '/docs/') + 'hal-mark.svg' }]],
  themeConfig: {
    logo: '/hal-mark.svg',
    nav: [
      { text: 'Dokumentacja', link: '/start/' },
      { text: 'Demo', link: 'https://hal.duma.dev/' },
    ],
    sidebar: [{ text: 'Pierwsze kroki', items: [{ text: 'Wprowadzenie', link: '/start/' }] }],
    socialLinks: [{ icon: 'github', link: 'https://github.com/kduma-autoid/android-hal-service' }],
    search: { provider: 'local' },
    outline: { label: 'Na tej stronie' },
    docFooter: { prev: 'Poprzednia strona', next: 'Następna strona' },
    sidebarMenuLabel: 'Menu',
    returnToTopLabel: 'Wróć na górę',
    darkModeSwitchLabel: 'Motyw',
    lightModeSwitchTitle: 'Przełącz na jasny motyw',
    darkModeSwitchTitle: 'Przełącz na ciemny motyw',
    footer: { message: 'Dokumentacja deweloperska HAL Service', copyright: 'Kduma AutoID' },
  },
})
