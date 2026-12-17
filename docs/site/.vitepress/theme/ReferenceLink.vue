<script setup lang="ts">
import { withBase } from 'vitepress'
defineProps<{ target: 'typescript' | 'android' }>()
</script>

<template>
  <a target="_self" class="hal-api-link" :href="withBase('/reference/' + target + '/index.html')"><slot /> →</a>
</template>
