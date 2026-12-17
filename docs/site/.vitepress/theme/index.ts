import DefaultTheme from 'vitepress/theme'
import Layout from './Layout.vue'
import ReferenceLink from './ReferenceLink.vue'
import VersionList from './VersionList.vue'
import './style.css'

export default {
  extends: DefaultTheme,
  Layout,
  enhanceApp({ app }) {
    app.component('ReferenceLink', ReferenceLink)
    app.component('VersionList', VersionList)
  },
} satisfies typeof DefaultTheme
