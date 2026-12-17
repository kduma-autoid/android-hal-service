<script setup lang="ts">
import { onMounted, ref } from 'vue'

const versions = ref<string[]>([])
const state = ref<'loading' | 'ready' | 'error'>('loading')

onMounted(async () => {
  try {
    const response = await fetch('/docs/versions.json')
    if (!response.ok) throw new Error('Version index unavailable')
    const items: unknown = await response.json()
    if (!Array.isArray(items) || !items.every((item) => typeof item === 'string' && /^v\d+\.\d+\.\d+$/.test(item))) {
      throw new Error('Invalid version index')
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
    <li><a target="_self" href="/docs/">Current documentation</a></li>
    <li v-for="version in versions" :key="version">
      <a target="_self" :href="'/docs/versions/' + version + '/'">{{ version }}</a>
    </li>
  </ul>
  <p v-if="state === 'loading'" role="status">Loading archived versions…</p>
  <p v-else-if="state === 'error'" role="status">The version index is unavailable.</p>
</template>
