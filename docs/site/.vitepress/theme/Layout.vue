<script setup lang="ts">
import DefaultTheme from 'vitepress/theme'
import { useRoute } from 'vitepress'

const route = useRoute()
declare const __HAL_DOCS_VERSION__: string
const version = __HAL_DOCS_VERSION__
</script>

<template>
  <DefaultTheme.Layout>
    <template #home-hero-info-before>
      <div class="hal-hero-version">Dokumentacja deweloperska <span>·</span> {{ version }}</div>
    </template>
    <template #home-hero-image>
      <div class="hal-console" aria-label="Przykład komendy TypeScript">
        <div class="hal-console-header">
          <span>TypeScript</span><span aria-hidden="true">● ● ●</span>
        </div>
        <pre><code><span class="hal-comment">// Katalog urządzenia</span>
<span class="hal-keyword">const</span> catalog = <span class="hal-keyword">await</span> client.getDescribe()

<span class="hal-comment">// Drukarka ESC/POS</span>
<span class="hal-keyword">await</span> client.execute(<span class="hal-string">'printer.printEscPos'</span>, {
  data: <span class="hal-string">'SEFMIFNlcnZpY2UK'</span>,
})</code></pre>
      </div>
    </template>
    <template #doc-before>
      <p v-if="route.path.includes('/versions/')" class="hal-snapshot">Archiwum dokumentacji · {{ version }}</p>
    </template>
  </DefaultTheme.Layout>
</template>
