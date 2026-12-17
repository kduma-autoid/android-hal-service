<script setup lang="ts">
import DefaultTheme from 'vitepress/theme'
import { onContentUpdated, useData, useRoute, withBase } from 'vitepress'
import type { DefaultTheme as ThemeConfig } from 'vitepress'
import { computed, onMounted, onUnmounted } from 'vue'

const route = useRoute()
const { theme } = useData<ThemeConfig.Config>()
const groups = computed(() => Array.isArray(theme.value.sidebar) ? theme.value.sidebar : [])
// Keep the generated heading IDs available to VitePress search and shared links.
function openLinkedOperation() {
  if (!location.hash.startsWith('#api-')) return
  const heading = document.getElementById(location.hash.slice(1))
  const operation = heading?.closest<HTMLDetailsElement>('details.hal-operation')
  if (operation) operation.open = true
}
onContentUpdated(openLinkedOperation)
onMounted(() => {
  document.documentElement.classList.add('hal-docs-ready')
  openLinkedOperation()
  window.addEventListener('hashchange', openLinkedOperation)
})
onUnmounted(() => window.removeEventListener('hashchange', openLinkedOperation))

declare const __HAL_DOCS_VERSION__: string
const version = __HAL_DOCS_VERSION__
</script>

<template>
  <DefaultTheme.Layout>
    <template #nav-bar-content-after>
      <details class="hal-static-menu">
        <summary aria-label="Menu"><span aria-hidden="true" /></summary>
        <nav aria-label="Documentation">
          <section v-for="group in groups" :key="group.text">
            <p>{{ group.text }}</p>
            <ul>
              <li v-for="item in group.items" :key="item.link">
                <a v-if="item.link" :href="withBase(item.link)" target="_self">{{ item.text }}</a>
              </li>
            </ul>
          </section>
          <a :href="withBase('/releases')" target="_self">Versions</a>
          <a href="https://hal.duma.dev/">Demo</a>
          <a href="https://github.com/kduma-autoid/android-hal-service">GitHub</a>
        </nav>
      </details>
    </template>
    <template #home-hero-info-before>
      <div class="hal-hero-version">Developer documentation <span>·</span> {{ version }}</div>
    </template>
    <template #home-hero-image>
      <div class="hal-console" aria-label="TypeScript command example">
        <div class="hal-console-header">
          <span>TypeScript</span><span aria-hidden="true">● ● ●</span>
        </div>
        <pre><code><span class="hal-comment">// Device catalog</span>
<span class="hal-keyword">const</span> catalog = <span class="hal-keyword">await</span> client.getDescribe()

<span class="hal-comment">// ESC/POS printer</span>
<span class="hal-keyword">await</span> client.execute(<span class="hal-string">'printer.printEscPos'</span>, {
  data: <span class="hal-string">'SEFMIFNlcnZpY2UK'</span>,
})</code></pre>
      </div>
    </template>
    <template #doc-before>
      <p v-if="route.path.includes('/versions/')" class="hal-snapshot">Archived documentation · {{ version }}</p>
    </template>
  </DefaultTheme.Layout>
</template>
