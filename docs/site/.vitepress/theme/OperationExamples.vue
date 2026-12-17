<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
const props = defineProps<{ source: string }>()
const data = computed(() => JSON.parse(decodeURIComponent(props.source)))
const languages = ['TypeScript','Expo','Capacitor','Kotlin','Java','HTTP','WebSocket']
const selected = ref('TypeScript')
const index = ref(0)
const copied = ref(false)
onMounted(() => {
  try {
    const saved = localStorage.getItem('hal-language')
    if (saved && languages.includes(saved)) selected.value = saved
  } catch {}
})
watch(selected, language => {
  try { localStorage.setItem('hal-language', language) } catch {}
})
const sample = computed(() => data.value.examples[index.value])
const fields = ref<HTMLElement>()
const editor = ref<HTMLTextAreaElement>()
const edited = ref<Record<string, unknown>>()
const valid = ref(true)
let form: { destroy(): void; sync(): void } | undefined
async function toggle(event: Event) {
  if (!(event.target as HTMLDetailsElement).open || form) return
  await import('../../../../client/hal-forms.js')
  if (!editor.value || !fields.value || form) return
  editor.value.value = JSON.stringify(sample.value.input, null, 2)
  form = (window as any).HalForms.attach(fields.value, editor.value, data.value.name, {
    onValidity(ok: boolean) {
      valid.value = ok
      if (ok) edited.value = JSON.parse(editor.value!.value || '{}')
    }
  })
}
watch(sample, value => {
  edited.value = undefined
  if (!editor.value || !form) return
  editor.value.value = JSON.stringify(value.input, null, 2)
  form.sync()
})
onBeforeUnmount(() => form?.destroy())
const code = computed(() => {
  const { id, name, event, clientClass, method } = data.value
  const input = edited.value ?? sample.value.input ?? {}
  const params = JSON.stringify(input)
  const key = JSON.stringify(name)
  const argument = JSON.stringify(params)
  const ws = event ? {id:'4', type:'subscribe', events:[name]} : {id:'4', type:'command', method:name, params:input}
  switch (selected.value) {
    case 'HTTP':
      if (event) return 'Events require a WebSocket connection. Open the WebSocket tab for the subscription frame.'
      return 'curl --fail-with-body "$BASE_URL/api/execute" \\\n  -H "Authorization: Bearer $TOKEN" \\\n  -H "Content-Type: application/json" \\\n  --data-binary @- <<\'JSON\'\n' + JSON.stringify({method:name,params:input}) + '\nJSON'
    case 'WebSocket': return JSON.stringify(ws,null,2)
    case 'Kotlin':
      return event ? 'val job = scope.launch {\n    client.events(' + key + ').collect { println(it.data) }\n}\n// On disposal\njob.cancel()'
        : 'val result = client.execute(' + key + ', ' + argument.replaceAll('$','\\$') + ')'
    case 'Java':
      return event ? 'var subscription = client.on(' + key + ',\n    event -> System.out.println(event.getData()),\n    error -> System.err.println(error.getMessage()));\n// On disposal\nsubscription.close();'
        : 'client.executeAsync(' + key + ',\n    ' + argument + ',\n    result -> System.out.println(result),\n    error -> System.err.println(error.getMessage()));'
    default: {
      const typed = selected.value === 'TypeScript'
      const init = typed ? 'import { ' + clientClass + ' } from "@kduma-autoid/hal-client/hardware/' + id + '";\n\nconst hardware = new ' + clientClass + '(client);\n' : ''
      const call = typed ? 'hardware.' + method + '(' : 'client.' + (event ? 'on' : 'execute') + '(' + key + ', '
      return init + (event ? 'const stop = await ' + call + (typed ? 'data' : '(_, data)') + ' => console.log(data));\n// On disposal\nawait stop();'
        : 'await ' + call + JSON.stringify(input,null,2) + ');')
    }
  }
})
watch(code, () => { copied.value = false })
async function copy() {
  await navigator.clipboard.writeText(code.value)
  copied.value = true
}
</script>

<template>
  <section class="operation-sample">
    <select v-if="data.examples.length > 1" aria-label="Example" v-model="index">
      <option v-for="(example,i) in data.examples" :key="i" :value="i">{{ example.title }}</option>
    </select>
    <strong v-else>{{ sample.title }}</strong>
    <details v-if="!data.event" @toggle="toggle">
      <summary>Edit parameters</summary>
      <p>Changes update the snippet locally. No command is sent to the device.</p>
      <div ref="fields"></div>
      <textarea aria-label="JSON parameters" ref="editor" rows="5" spellcheck="false"></textarea>
    </details>
    <div class="languages" role="group" aria-label="Technology">
      <button v-for="lang in languages" :key="lang" :aria-pressed="lang === selected" @click="selected = lang">{{ lang }}</button>
    </div>
    <pre v-if="valid"><code>{{ code }}</code></pre>
    <button @click="copy" v-if="valid && (!data.event || selected !== 'HTTP')">{{ copied ? 'Copied' : 'Copy code' }}</button>
    <template v-if="data.event || sample.output !== undefined">
      <h5>{{ data.event ? 'Event payload' : 'Example response' }}</h5>
      <pre><code>{{ JSON.stringify(data.event ? sample.payload : sample.output,null,2) }}</code></pre>
    </template>
  </section>
</template>

<style scoped>
.operation-sample { margin-top: 12px; min-width:0 }
textarea { width:100%; border:1px solid var(--vp-c-divider); border-radius:6px; padding:8px; font:13px/1.6 var(--vp-font-family-mono) }
.languages { display:flex; flex-wrap:wrap; gap:2px; margin-top:10px; border-bottom:1px solid var(--vp-c-divider) }
button,select { font-size:13px; font-weight:600; padding:4px 7px; border-radius:6px; color:var(--vp-c-text-2) }
select { border:1px solid var(--vp-c-divider); max-width:100%; appearance:auto }
button:hover,button[aria-pressed=true] { color:var(--vp-c-brand-1); background:var(--vp-c-brand-soft) }
pre { padding:14px; margin:8px 0; overflow:auto; border-radius:8px; background:var(--vp-code-block-bg); line-height:1.65 }
pre code { color:var(--vp-c-text-1); padding:0; background:none; white-space:pre; font-size:13px }
</style>
