import { defineConfig } from 'vitepress'

const base = process.env.DOCS_BASE || '/docs/'
const group = (text: string, folder: string, pages: [string, string][]) => ({
  text,
  collapsed: false,
  items: pages.map(([label, slug]) => ({ text: label, link: `/${folder}/${slug}` })),
})

export default defineConfig({
  lang: 'pl',
  title: 'HAL Service',
  description: 'Dokumentacja deweloperska HAL Service dla integratorów.',
  base,
  srcDir: 'content',
  cleanUrls: true,
  head: [['link', { rel: 'icon', href: base + 'hal-mark.svg' }]],
  vite: {
    define: { __HAL_DOCS_VERSION__: JSON.stringify(process.env.DOCS_VERSION || '0.0.18') },
  },
  themeConfig: {
    logo: '/hal-mark.svg',
    nav: [
      { text: 'Pierwsze kroki', link: '/start/', activeMatch: '^/start/' },
      { text: 'SDK', link: '/sdks/typescript', activeMatch: '^/sdks/' },
      { text: 'API', link: '/api/', activeMatch: '^/api/' },
      { text: 'Wersje', link: '/wersje' },
      { text: 'Demo', link: 'https://hal.duma.dev/' },
    ],
    sidebar: [
      group('Pierwsze kroki', 'start', [
        ['Wprowadzenie', ''], ['Instalacja', 'instalacja'], ['Pierwsza komenda', 'komenda'],
        ['Pierwsze zdarzenie', 'zdarzenie'],
      ]),
      group('SDK', 'sdks', [
        ['JavaScript / TypeScript', 'typescript'], ['Expo', 'expo'], ['Capacitor', 'capacitor'],
        ['Android Kotlin', 'kotlin'], ['Android Java', 'java'],
      ]),
      group('Poradniki', 'poradniki', [
        ['Autoryzacja', 'autoryzacja'], ['Komendy i zdarzenia', 'komendy-zdarzenia'],
        ['Wybór transportu', 'transport'], ['Ponowne połączenie', 'reconnect'],
        ['Pluginy osadzone', 'pluginy-osadzone'], ['Tryb hybrydowy', 'hybryda'],
        ['Wybór providera', 'providerzy'],
      ]),
      group('Sprzęt', 'sprzet', [
        ['Skanery kodów', 'skanery'], ['Drukarki', 'drukarki'], ['Wagi', 'wagi'], ['NFC', 'nfc'],
        ['Pozostałe urządzenia', 'pozostale'],
      ]),
      group('Referencja API', 'api', [
        ['Indeks', ''], ['TypeScript', 'typescript'], ['Kotlin / Java', 'android'], ['HTTP', 'http'],
        ['WebSocket', 'websocket'], ['AIDL', 'aidl'], ['Intent i Broadcast', 'intent-broadcast'],
      ]),
      group('Przykłady', 'przyklady', [
        ['Web', 'web'], ['Expo', 'expo'], ['Capacitor', 'capacitor'],
        ['Kotlin', 'kotlin'], ['Java', 'java'],
      ]),
    ],
    socialLinks: [{ icon: 'github', link: 'https://github.com/kduma-autoid/android-hal-service' }],
    search: {
      provider: 'local',
      options: {
        translations: {
          button: { buttonText: 'Szukaj', buttonAriaLabel: 'Szukaj w dokumentacji' },
          modal: {
            displayDetails: 'Pokaż szczegóły',
            resetButtonTitle: 'Wyczyść wyszukiwanie',
            backButtonTitle: 'Zamknij wyszukiwanie',
            noResultsText: 'Brak wyników dla',
            footer: {
              selectText: 'wybierz',
              selectKeyAriaLabel: 'Enter',
              navigateText: 'nawiguj',
              navigateUpKeyAriaLabel: 'Strzałka w górę',
              navigateDownKeyAriaLabel: 'Strzałka w dół',
              closeText: 'zamknij',
              closeKeyAriaLabel: 'Escape',
            },
          },
        },
      },
    },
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
