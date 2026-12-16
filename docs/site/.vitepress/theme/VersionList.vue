<script setup lang="ts">
import { onMounted, ref } from 'vue'

const versions = ref<string[]>([])
const state = ref<'loading' | 'ready' | 'error'>('loading')

onMounted(async () => {
  try {
    const response = await fetch('/docs/versions.json')
    if (!response.ok) throw new Error('Brak indeksu wersji')
    const items: unknown = await response.json()
    if (!Array.isArray(items) || !items.every((item) => typeof item === 'string' && /^v\d+\.\d+\.\d+$/.test(item))) {
      throw new Error('Niewłaściwy indeks wersji')
    }
    versions.value = items
    state.value = 'ready'
  } catch {
    state.value = 'error'
  }
})
</script>

<template>
  <ul class="hal-version-list">
    <li><a target="_self" href="/docs/">Bieżąca dokumentacja</a></li>
    <li v-for="version in versions" :key="version">
      <a target="_self" :href="'/docs/versions/' + version + '/'">{{ version }}</a>
    </li>
  </ul>
  <p v-if="state === 'loading'" role="status">Wczytywanie archiwum…</p>
  <p v-else-if="state === 'error'" role="status">Indeks archiwum jest niedostępny. Aktualna wersja jest dostępna powyżej.</p>
</template>
