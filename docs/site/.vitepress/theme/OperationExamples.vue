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
const raw = ref(false)
let form: { destroy(): void; sync(): void } | undefined
async function toggle(event: Event) {
  if (!(event.target as HTMLDetailsElement).open || form) return
  await import('../../../../client/hal-forms.js')
  if (!editor.value || !fields.value || form) return
  editor.value.value = JSON.stringify(sample.value.input, null, 2)
  form = (window as any).HalForms.attach(fields.value, editor.value, data.value.name, {
    externalExamples: true,
    onValidity(ok: boolean) {
      valid.value = ok
      if (ok) edited.value = JSON.parse(editor.value!.value || '{}')
    }
  })
}
function reset() {
  edited.value = undefined
  if (!editor.value || !form) return
  editor.value.value = JSON.stringify(sample.value.input, null, 2)
  form.sync()
}
watch(sample, reset)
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
    <div class="sample-heading">
      <strong>{{ data.event ? 'Subscription example' : 'Example' }}</strong>
      <div v-if="data.examples.length > 1" class="switch" role="group" aria-label="Example">
        <button v-for="(example,i) in data.examples" :key="i" :aria-pressed="index === i"
          @click="index = i">{{ example.title }}</button>
      </div>
      <span v-else-if="!data.event && sample.title !== 'Example'" class="caption">{{ sample.title }}</span>
    </div>
    <details v-if="data.editable" class="params" @toggle="toggle">
      <summary>
        <svg viewBox="0 0 20 20" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true">
          <path d="M2 6h3m4 0h9M2 14h9m4 0h3"/><circle cx="7" cy="6" r="2"/><circle cx="13" cy="14" r="2"/>
        </svg>
        Edit parameters
      </summary>
      <div class="editor">
        <div class="toolbar">
          <div class="switch" role="group" aria-label="Parameter editor">
            <button :aria-pressed="!raw" @click="raw = false">Fields</button>
            <button :aria-pressed="raw" @click="raw = true">JSON</button>
          </div>
          <button class="reset" @click="reset">Reset</button>
        </div>
        <div ref="fields" :class="{ 'raw-mode': raw }"></div>
        <textarea v-show="raw" aria-label="JSON parameters" ref="editor" rows="7" spellcheck="false"></textarea>
        <small>Edits update the code below. Nothing is sent to the device.</small>
      </div>
    </details>
    <div class="languages" role="group" aria-label="Technology">
      <button v-for="lang in languages" :key="lang" :aria-pressed="lang === selected" @click="selected = lang">{{ lang }}</button>
    </div>
    <template v-if="valid">
      <pre><code>{{ code }}</code></pre>
      <button class="copy" @click="copy" v-if="!data.event || selected !== 'HTTP'">{{ copied ? 'Copied' : 'Copy code' }}</button>
    </template>
    <span v-else class="invalid">Correct the parameters to preview the code.</span>
    <template v-if="data.event || sample.output !== undefined">
      <div class="sample-heading">
        <strong>{{ data.event ? 'Example event payload' : 'Example response' }}</strong>
        <span v-if="data.event && sample.title !== 'Example'" class="caption">{{ sample.title }}</span>
      </div>
      <pre><code>{{ JSON.stringify(data.event ? sample.payload : sample.output,null,2) }}</code></pre>
    </template>
  </section>
</template>

<style scoped>
.operation-sample { margin-top: 18px; min-width:0; border-top: 1px solid var(--vp-c-divider) }
.sample-heading, .toolbar, .languages, .switch { display:flex; flex-wrap:wrap; gap:6px; align-items:center }
.sample-heading { margin: 16px 0 10px; gap: 8px 12px; font-size: 15px }
.caption { font-size: 14px; color: var(--vp-c-text-2) }
.caption::before { content: '·'; margin-right: 10px }
.switch { padding:3px; gap:2px; border-radius:9px; background:var(--vp-c-bg-soft) }
.switch button { flex: 1 1 auto }
button, .params > summary { font-size:13px; font-weight:600; line-height:20px; padding:6px 9px; border-radius:6px; color:var(--vp-c-text-2) }
button:hover, button[aria-pressed=true] { color:var(--vp-c-brand-1); background:var(--vp-c-brand-soft) }
.switch button[aria-pressed=true] { background:var(--vp-c-bg); box-shadow:0 1px 4px #102c291c, 0 0 0 1px var(--vp-c-divider) }
.params { border:1px solid var(--vp-c-divider); border-radius:10px; overflow:hidden }
.params > summary {
  cursor:pointer; display:flex; gap:8px; align-items:center; list-style:none; margin:0;
  padding:11px 15px; color:var(--vp-c-brand-1); border-radius:0;
}
.params > summary::-webkit-details-marker { display:none }
.params > summary::after {
  content:''; margin-left:auto; width:7px; height:7px; transform:rotate(45deg);
  border:solid currentColor; border-width:0 1.5px 1.5px 0;
}
.params[open] > summary::after { transform:rotate(225deg) }
.params[open] > summary, .params > summary:hover { background:var(--vp-c-bg-soft) }
.editor { padding:12px 15px 14px; background:var(--vp-c-bg-soft) }
.toolbar { justify-content:space-between; margin-bottom:16px }
.toolbar .switch { background:var(--vp-c-default-soft) }
.editor small { display:block; color:var(--vp-c-text-2); font-size:12px; line-height:1.5; margin-top:14px }
textarea {
  width:100%; border:1px solid var(--vp-c-divider); border-radius:8px;
  padding:12px; font:13px/1.6 var(--vp-font-family-mono); background:var(--vp-c-bg); resize:vertical;
}
.languages { gap:2px; margin:12px 0 8px }
pre { padding:14px; margin:0; overflow:auto; border-radius:8px; background:var(--vp-code-block-bg); line-height:1.65 }
pre code { color:var(--vp-c-text-1); padding:0; background:none; white-space:pre; font-size:13px }
.copy { margin-top:6px; color:var(--vp-c-brand-1) }
.invalid { font-size:14px; color:var(--vp-c-danger-1) }
:is(button,summary,textarea):focus-visible { outline:2px solid var(--vp-c-brand-1); outline-offset:-2px }
</style>
