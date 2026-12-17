// Read declarations only. The docs build never initializes an Android service or a scanner.
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import kotlin from '@ast-grep/lang-kotlin'
import { parse, registerDynamicLanguage } from '@ast-grep/napi'

registerDynamicLanguage({ kotlin })
const nodes = (root, kind) => root.findAll({ rule: { kind } })
const child = (node, kind) => node.children().find(c => c.kind() === kind)
const calls = (root, ...names) => nodes(root, 'call_expression').filter(c => names.includes(c.child(0).text()))

// Keep positional and named arguments distinct, including nested calls such as listOf(...).
function args(call) {
  const list = child(child(call, 'call_suffix') ?? call, 'value_arguments')
  const result = {}
  for (const arg of list.children().filter(c => c.kind() === 'value_argument')) {
    const key = child(arg, '=') ? arg.child(0).text() : Object.keys(result).length
    result[key] = arg.children().at(-1)
  }
  return result
}

function properties(root) {
  const values = {}
  for (const prop of nodes(root, 'property_declaration')) {
    if (!child(prop, '=')) continue
    const name = child(prop, 'variable_declaration')?.child(0).text()
    if (name && child(prop, 'modifiers')) {
      values[name] = prop.children().at(-1)
    }
  }
  return values
}

// Only accept literal metadata, concatenation and references to known constants.
// An unfamiliar expression must fail the build instead of producing a plausible API name.
function literal(node, vars, depth = 0) {
  if (!node || depth > 10) throw Error('Missing or recursive descriptor value')
  const raw = node.text()
  const read = n => literal(n, vars, depth + 1)
  switch (node.kind()) {
    case 'navigation_expression':
    case 'simple_identifier':
      if (vars[raw]) return read(vars[raw])
      break
    case 'long_literal':
    case 'integer_literal': return Number(raw.replaceAll('_', '').replace(/L$/, ''))
    case 'boolean_literal': return raw === 'true'
    case 'additive_expression': return node.children().filter(c => c.isNamed()).map(read).join('')
    case 'string_literal':
      return JSON.parse(raw).replace(/\$(\w+)/g, (_, name) => read(vars[name]))
    case 'call_expression':
      if (['listOf', 'emptyList'].includes(node.child(0).text())) return Object.values(args(node)).map(read)
  }
  throw Error(`Unsupported Kotlin expression: ${raw}`)
}

function operations(root, vars, pluginId, options) {
  const read = node => literal(node, vars)
  const entries = []
  for (const call of calls(root, 'MethodDescriptor', 'EventDescriptor', 'method', 'm')) {
    const type = call.child(0).text()
    const a = args(call)
    // Kotlin helpers in scale, MSR and scanner plugins prefix a relative method name.
    const helper = type === 'method' || type === 'm'
    if (!helper && a[0]?.text().endsWith('.$name"')) continue // helper body
    const name = read(a.name ?? a[0])
    if (options === false && /^(get|set)SymbologyOptions$/.test(name)) continue
    const diagnostic = helper && (a.diagnostic ?? a[4])?.text() === 'true'
    entries.push({
      name: helper ? pluginId + '.' + name : name,
      description: read(a.description ?? a[1]),
      permission: helper ? pluginId : read(a.requiredPermission ?? a[2]),
      event: type === 'EventDescriptor',
      experimental: diagnostic || a.experimental?.text() === 'true',
      superRequired: diagnostic || a.superRequired?.text() === 'true',
    })
  }
  return entries
}

function descriptor(root, vars, path, options) {
  const read = node => literal(node, vars)
  const [plugin] = calls(root, 'PluginDescriptor', 'PluginDescriptor.withFlatLists')
  const info = args(plugin)
  const pluginId = read(info.pluginId)
  const contracts = calls(root, 'InterfaceContract')
  if (contracts.length > 1) throw Error('Multiple contracts in one class')
  const contract = contracts[0] && args(contracts[0])
  const data = contract ?? info
  return {
    id: contract ? read(contract.interfaceId) : pluginId,
    pluginId, path, isInterface: !!contract,
    title: read(info.name).replace(/^\[Interface\] /, ''),
    description: data.description ? read(data.description) : '',
    experimental: data.experimental?.text() === 'true',
    operations: operations(root, vars, pluginId, options),
    features: calls(root, 'InterfaceFeature').map(call => {
      const a = args(call)
      return { key: read(a.key ?? a[0]), description: read(a.description ?? a[1]) }
    }),
    bindings: calls(root, 'InterfaceBinding').map(call => {
      const a = args(call)
      return {
        id: read(a.interfaceId ?? a[0]),
        priority: a.priority ? read(a.priority) : 0,
        features: a.features ? read(a.features) : [],
      }
    }),
  }
}

export function catalog(source) {
  const classes = new Map()
  const constants = {}
  const settings = new Map()
  for (const file of readdirSync(join(source, 'plugins'), { recursive: true })) {
    const path = 'plugins/' + file.replaceAll('\\', '/')
    if (!path.includes('/src/main/') || !path.endsWith('.kt')) continue
    const text = readFileSync(join(source, path), 'utf8')
    if (!/const val EVENT_|PluginDescriptor|override val pluginId|DecoderSettings\(|BaseDemoPlugin/.test(text)) continue
    const root = parse('kotlin', text).root()
    for (const obj of nodes(root, 'object_declaration')) {
      const decoder = nodes(obj, 'constructor_invocation').find(c => c.child(0).text() === 'DecoderSettings')
      if (decoder) settings.set(child(obj, 'type_identifier').text(), !!args(decoder).options)
    }
    for (const node of nodes(root, 'class_declaration')) {
      const name = child(node, 'type_identifier')?.text()
      // Some events live in a separate broadcast receiver.
      for (const [key, value] of Object.entries(properties(node))) {
        if (key.startsWith('EVENT_')) constants[name + '.' + key] = value
      }
      if (!/override val pluginId|fun getDescriptor\(|: BaseDemoPlugin\(/.test(node.text())) continue
      if (classes.has(name)) throw Error('Ambiguous plugin class ' + name)
      classes.set(name, { node, path })
    }
  }

  const items = []
  for (const [name, { node, path }] of classes) {
    if (child(node, 'modifiers')?.text().includes('abstract')) continue
    try {
      const parent = nodes(node, 'constructor_invocation').find(c => classes.has(c.child(0).text()))
      const base = parent && classes.get(parent.child(0).text()).node
      const vars = { ...constants, ...(base && properties(base)), ...properties(node) }
      if (parent) Object.assign(vars, args(parent))
      const options = settings.get(vars.decoderSettings?.text())
      if (vars.decoderSettings && options == null) throw Error('Unknown camera decoder settings')
      items.push({ ...descriptor(base ?? node, vars, path, options), className: name })
    } catch (error) {
      throw new Error(`Check hardware descriptor for ${name} in ${path}: ${error.message}`, { cause: error })
    }
  }
  // A new built-in using an unsupported declaration style must not disappear silently.
  const service = join(source, 'service/hal-service/src/main/java/dev/duma/android/hal/service/service/HalService.kt')
  const registrations = calls(parse('kotlin', readFileSync(service, 'utf8')).root(), 'tryRegisterPlugin')
  if (!registrations.length) throw Error('Missing built-in plugin registrations')
  for (const call of registrations) {
    const name = literal(args(call)[0], {}).split('.').at(-1)
    if (!items.some(item => item.className === name)) throw Error('Missing descriptor for ' + name)
  }
  items.sort((a, b) => a.id.localeCompare(b.id, 'en'))
  const interfaces = items.filter(item => item.isInterface)
  const plugins = items.filter(item => !item.isInterface)
  if (!interfaces.length || !plugins.length || new Set(items.map(i => i.id)).size !== items.length) {
    throw Error('Missing or duplicate hardware declarations')
  }
  for (const item of items) {
    if (!/^[a-zA-Z0-9_.-]+$/.test(item.id)) throw Error('Invalid hardware ID ' + item.id)
    if (!item.operations.length && !item.bindings.length) throw Error('Empty descriptor for ' + item.id)
  }
  for (const plugin of plugins) {
    for (const binding of plugin.bindings) {
      const contract = interfaces.find(i => i.id === binding.id)
      if (!contract || binding.features.some(key => !contract.features.some(f => f.key === key))) {
        throw Error(`Unknown interface or feature in ${plugin.id} → ${binding.id}`)
      }
    }
  }
  return { interfaces, plugins }
}
