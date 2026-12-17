import styles from './renderer.css'
import Ajv from 'ajv/dist/2020.js'

const ajv = new Ajv({strict: false, allErrors: true, formats: {base64: true}})
const pretty = value => JSON.stringify(value, null, 2)
function element(parent, tag, text = '') {
  const child = document.createElement(tag)
  child.textContent = text
  if (tag === 'button') child.type = 'button'
  parent.append(child)
  return child
}
function choose(parent, title, labels, index, select) {
  const menu = element(parent, 'select')
  menu.setAttribute('aria-label', title)
  labels.forEach(label => element(menu, 'option', label))
  menu.selectedIndex = index
  menu.onchange = () => select(menu.selectedIndex)
}
function attach(host, editor, name, options = {}) {
  const spec = HAL_FORMS[name]
  if (!spec?.schema) return
  const { schema, examples = [] } = spec
  const validate = ajv.compile(schema)
  const root = host.shadowRoot ?? host.attachShadow({ mode: 'open' })
  root.replaceChildren()
  element(root, 'style', styles)
  const toolbar = element(root, 'div')
  toolbar.className = 'toolbar'
  const body = element(root, 'div')
  body.className = 'fields'
  const message = element(root, 'output')
  message.setAttribute('aria-live', 'polite')
  let value
  function status(error) {
    message.textContent = error
    editor.setCustomValidity(error)
    options.onValidity?.(!error)
  }
  function check() {
    if (!validate(value)) {
      // Prefer errors on the edited fields over the rejected alternatives of oneOf.
      const fields = validate.errors.filter(e => e.instancePath)
      const errors = fields.length ? fields : validate.errors
      status([...new Set(errors.map(e => (e.instancePath || 'Input') + ' ' + e.message))].join(' · '))
      return
    }
    for (const [key, field] of Object.entries(schema.properties ?? {})) {
      const feature = field['x-hal-feature']
      if (feature && options.features && !options.features.includes(feature) && Object.hasOwn(value,key)
          && (field['x-hal-feature-above'] == null || value[key] > field['x-hal-feature-above'])) {
        return status(key + ' requires provider feature “' + feature + '”.')
      }
    }
    status('')
  }
  function resolve(s) {
    return s.$ref ? { ...schema.$defs[s.$ref.split('/').pop()], ...s } : s
  }
  function initial(s) {
    s = resolve(s)
    if (s.oneOf || s.anyOf) return initial((s.oneOf ?? s.anyOf)[0])
    if (s.type === 'object') return Object.fromEntries((s.required ?? []).map(key => [key,initial(s.properties[key])]))
    return s.default ?? s.enum?.[0] ?? (s.type === 'array' ? [] : s.type === 'boolean' ? false :
      s.type === 'string' ? '' : s.type === 'null' ? null : s.minimum ?? 0)
  }
  function draw(parent, s, current, change, path) {
    s = resolve(s)
    const variants = s.oneOf ?? s.anyOf
    if (variants) {
      const index = variants.findIndex(v => v.type === 'object'
        ? v.required?.every(k => Object.hasOwn(current ?? {},k)) : v.type === 'null' ? current === null : current != null)
      // The docs already offer named presets when examples cover every object variant.
      const presets = path === 'input' && options.externalExamples && variants.every(v =>
        v.required?.length && examples.some(e => v.required.every(k => Object.hasOwn(e.input, k))))
      if (!presets || index < 0) {
        choose(parent, path + ' variant', variants.map(v => v.required?.join(' + ') || v.type || v.$ref),
          index, i => change(initial(variants[i]), true))
      }
      if (index >= 0) draw(parent, variants[index], current, change, path)
    } else if (s.type === 'object' && s.properties) {
      for (const [key, field] of Object.entries(s.properties)) {
        const box = element(parent,'div')
        box.className = ['object','array'].includes(field.type) || field.$ref || field.oneOf ? 'field wide' : 'field'
        const label = element(box,'label')
        const present = Object.hasOwn(current ?? {},key)
        const required = s.required?.includes(key)
        if (!required) {
          const enabled = element(label,'input')
          enabled.type = 'checkbox'
          enabled.checked = present
          enabled.onchange = () => {
            const copy = {...current}
            if (enabled.checked) copy[key] = initial(field)
            else delete copy[key]
            change(copy,true)
          }
        }
        label.append(key + (required ? '' : ' (optional)'))
        const unit = field['x-hal-unit']
        if (unit && !key.toLowerCase().endsWith(unit.toLowerCase())) element(label,'small',unit)
        if (present || required) draw(box,field,current?.[key],(next,refresh) => {
          current = {...current,[key]:next}
          change(current,refresh)
        },path + '.' + key)
        if (field.description) element(box,'small',field.description)
      }
    } else if (s.type === 'array') {
      if (!Array.isArray(current)) current = []
      const list = element(parent, 'div')
      list.className = 'array'
      current.forEach((item,i) => {
        const row = element(list, 'div')
        row.className = 'row'
        element(row, 'span', String(i+1)).className = 'number'
        const fields = element(row, 'div')
        fields.className = 'row-fields'
        draw(fields,s.items,item,(next,refresh) => {
          current[i] = next
          change(current,refresh)
        },path+'['+i+']')
        const remove = element(row, 'button', '×')
        remove.className = 'remove'
        remove.title = 'Remove item ' + (i+1)
        remove.setAttribute('aria-label', remove.title)
        remove.onclick = () => change(current.filter((_,j) => i !== j),true)
      })
      const add = element(list, 'button', 'Add item')
      add.className = 'add'
      add.onclick = () => change([...current,initial(s.items)],true)
    } else if (s.enum) {
      const colors = s.enum.every(v => ['red','green','blue','cyan','magenta','yellow','white'].includes(v))
      const control = colors ? element(parent,'div') : parent
      if (colors) {
        control.className = 'color'
        if (s.enum.includes(current)) control.style.setProperty('--swatch',current)
      }
      choose(control,path,s.enum,s.enum.indexOf(current),i => {
        if (colors) control.style.setProperty('--swatch',s.enum[i])
        change(s.enum[i])
      })
    } else if (s.type !== 'null') {
      const input = element(parent,'input')
      input.setAttribute('aria-label',path)
      input.type = s.type === 'boolean' ? 'checkbox' : ['number','integer'].includes(s.type) ? 'number' : 'text'
      input.checked = current === true
      input.value = current ?? ''
      input.oninput = () => change(input.type === 'checkbox' ? input.checked :
        input.type === 'number' ? (input.value === '' ? undefined : input.valueAsNumber) : input.value)
    }
  }
  function render() {
    body.replaceChildren()
    draw(body,schema,value,write,'input')
  }
  function write(next, refresh = false) {
    value = next
    editor.value = pretty(value)
    editor.dispatchEvent(new Event('input',{bubbles:true}))
    if (refresh) render()
    check()
  }
  function sync() {
    if (editor.value === pretty(value)) return check()
    try { value = JSON.parse(editor.value || '{}') }
    catch { body.replaceChildren(); value = undefined; return status('Invalid JSON') }
    render()
    check()
  }
  function reset(i = 0) {
    const sample = examples[i]
    write(structuredClone(sample?.input ?? initial(schema)),true)
    options.onOutput?.(pretty(sample?.output))
  }
  if (examples.length && !options.externalExamples) choose(toolbar,'Examples',['Load example…',...examples.map(e => e.title)],0,i => {
    if (i) reset(i-1)
    toolbar.querySelector('select').selectedIndex = 0
  })
  editor.addEventListener('input',sync)
  sync()
  return { reset, sync, destroy: () => editor.removeEventListener('input',sync) }
}
globalThis.HalForms = { attach }
