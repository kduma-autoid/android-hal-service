// Read declarations only. The docs build never initializes an Android service or a scanner.
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import { args, calls, child, literal, nodes, parseKotlin, properties } from './kotlin.mjs'
import { scannerExamples } from './scanner-examples.mjs'

// A group can use an inline list, a local buildList variable, or a call to a
// function such as buildDeviceInfoMethods() in the same class.
function operationGroups(root, vars) {
  const groups = new Map()
  for (const group of calls(root, 'DescriptorGroup')) {
    const a = args(group)
    if (!a.name && !a[0]) continue
    const name = literal(a.name ?? a[0], vars)
    for (const list of [a.methods ?? a[1], a.events ?? a[2]].filter(Boolean)) {
      let body = list
      if (list.kind() === 'simple_identifier') {
        body = nodes(root, 'property_declaration').find(p =>
          child(p, 'variable_declaration')?.child(0).text() === list.text())
      } else if (!['listOf', 'emptyList'].includes(list.child(0).text())) {
        body = nodes(root, 'function_declaration').find(f =>
          child(f, 'simple_identifier')?.text() === list.child(0).text())
      }
      if (!body) throw Error('Unresolved group ' + name)
      for (const call of calls(body, 'MethodDescriptor', 'EventDescriptor', 'method', 'm')) {
        groups.set(call.range().start.index, name)
      }
    }
  }
  return groups
}

function operations(root, vars, pluginId, examples) {
  const groups = operationGroups(root, vars)
  const read = node => literal(node, vars)
  const entries = []
  for (const call of calls(root, 'MethodDescriptor', 'EventDescriptor', 'method', 'm')) {
    const type = call.child(0).text()
    const a = args(call)
    // Kotlin helpers in scale, MSR and scanner plugins prefix a relative method name.
    const helper = type === 'method' || type === 'm'
    if (!helper && a[0]?.text().endsWith('.$name"')) continue // helper body
    const name = read(a.name ?? a[0])
    if (examples.options === null && /^(get|set)SymbologyOptions$/.test(name)) continue
    const diagnostic = helper && (a.diagnostic ?? a[4])?.text() === 'true'
    const event = type === 'EventDescriptor'
    const json = node => {
      if (!node) throw Error('Missing example for ' + name)
      if (Object.hasOwn(examples, node.text())) return examples[node.text()]
      try {
        return JSON.parse(read(node))
      } catch (error) {
        throw Error('Invalid example for ' + name + ' in ' + node.text(), { cause: error })
      }
    }
    entries.push({
      group: groups.get(call.range().start.index),
      ...(event ? { exampleEvent: json(a.exampleEvent ?? a[4]) } : helper ? {
        exampleParameters: a.params || a[2] ? json(a.params ?? a[2]) : {},
        exampleOutput: a.output || a[3] ? json(a.output ?? a[3]) : {},
      } : {
        exampleParameters: json(a.exampleParameters ?? a[5]),
        exampleOutput: json(a.exampleOutput ?? a[6]),
      }),
      name: helper ? pluginId + '.' + name : name,
      description: read(a.description ?? a[1]),
      permission: helper ? pluginId : read(a.requiredPermission ?? a[2]),
      event,
      experimental: diagnostic || a.experimental?.text() === 'true',
      superRequired: diagnostic || a.superRequired?.text() === 'true',
    })
  }
  return entries
}

function descriptor(root, vars, path, examples) {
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
    operations: operations(root, vars, pluginId, examples),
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

// During migration only unconverted classes need the historical Kotlin reader.
function fromContract(contract, path, className) {
  const operations = [...contract.methods, ...(contract.events ?? [])].map(op => ({
    ...op, permission: op.requiredPermission, event: !!op.payload,
    ...(op.payload ? { exampleEvent: op.examples[0].payload } :
      { exampleParameters: op.examples[0].input, exampleOutput: op.examples[0].output ?? {} }),
  }))
  return {
    path, className, operations, id: contract.id, title: contract.name, description: contract.description,
    experimental: !!contract.experimental, isInterface: !!contract.isInterface,
    pluginId: contract.isInterface ? 'interface.' + contract.id : contract.id,
    features: Object.entries(contract.features ?? {}).map(([key, description]) => ({ key, description })),
    bindings: (contract.bindings ?? []).map(b => ({ id: b.interfaceId, priority: b.priority, features: b.features ?? [] })),
  }
}

export function catalog(source) {
  const manifest = join(source, 'generated/hal/catalog.json')
  const generated = existsSync(manifest) ? JSON.parse(readFileSync(manifest, 'utf8')).contracts : []
  const migrated = new Map([
    ['SunmiScannerPlugin', 'sunmi.scanner'],
    ['SunmiTmsSystemPlugin', 'sunmi.tms.system'],
    ['SunmiTmsSoftwarePlugin', 'sunmi.tms.software'],
    ['SunmiTmsNetworkPlugin', 'sunmi.tms.network'],
    ['SunmiTmsKioskPlugin', 'sunmi.tms.kiosk'],
    ['SunmiTmsDevicePlugin', 'sunmi.tms.device'],
    ['SunmiSubScreenPlugin', 'sunmi.screen'],
    ['SunmiRfidPlugin', 'sunmi.rfid'],
    ['SunmiCardPlugin', 'sunmi.card'],
    ['SunmiDockerPlugin', 'sunmi.docker'],
    ['SunmiPrinterXPrinterPlugin', 'sunmi.printerx.printer'],
    ['SunmiPrinterXLcdPlugin', 'sunmi.printerx.lcd'],
    ['SunmiPrinterXManagerPlugin', 'sunmi.printerx.manager'],
    ['SunmiSs2222ScannerPlugin', 'sunmi.scanner.ss2222'],
    ['SunmiLegacyCameraScannerPlugin', 'sunmi.scanner.legacycamera'],
    ['SunmiInnerScannerPlugin', 'sunmi.scanner.inner'],
    ['SunmiExternalScannerPlugin', 'sunmi.scanner.external'],
    ['NewlandCem200ScannerPlugin', 'newland.scanner.cem200'],
    ['DemoBetaPlugin', 'demo.beta'],
    ['DemoAlphaPlugin', 'demo.alpha'],
    ['DemoInterface', 'demo'],
    ['Msr605xPlugin', 'msr605x'],
    ['DymoM10Plugin', 'dymo.m10'],
    ['MagneticCardReaderInterface', 'magneticCardReader'],
    ['PrinterInterface', 'printer'],
    ['ScaleInterface', 'scale'],
    ['SunmiNfcPlugin', 'sunmi.nfc'],
    ['BarcodeScannerInterface', 'barcodeScanner'],
    ['MlKitCameraScannerPlugin', 'mlkit.scanner.camera'],
    ['ZxingCppCameraScannerPlugin', 'zxingcpp.scanner.camera'],
    ['SunmiCameraScannerPlugin', 'sunmi.scanner.camera'],
    ['LightInterface', 'light'],
    ['SunmiTmsLedPlugin', 'sunmi.tms.led'],
    ['SunmiStatusLightPlugin', 'sunmi.statuslight'],
    ['SunmiPrinterXDrawerPlugin', 'sunmi.printerx.drawer'],
  ])
  const classes = new Map()
  const constants = {}
  const settings = new Map()
  for (const file of readdirSync(join(source, 'plugins'), { recursive: true })) {
    const path = 'plugins/' + file.replaceAll('\\', '/')
    if (!path.includes('/src/main/') || !path.endsWith('.kt')) continue
    const text = readFileSync(join(source, path), 'utf8')
    if (!/const val EVENT_|PluginDescriptor|override val pluginId|DecoderSettings\(|factorySymbologies|Ss2222SymbologyOptions|BaseDemoPlugin/.test(text)) continue
    const root = parseKotlin(text)
    for (const obj of nodes(root, 'object_declaration')) {
      const decoder = nodes(obj, 'constructor_invocation').find(c => c.child(0).text() === 'DecoderSettings')
      const name = child(obj, 'type_identifier')?.text()
      if (decoder || ['Cem200Settings', 'Ss2222Parameters', 'Ss2222SymbologyOptions'].includes(name)) {
        settings.set(name, { root, values: decoder ? args(decoder) : properties(obj) })
      }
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
    const contract = generated.find(c => c.id === migrated.get(name))
    if (contract) {
      items.push(fromContract(contract, path, name))
      continue
    }
    try {
      const parent = nodes(node, 'constructor_invocation').find(c => classes.has(c.child(0).text()))
      const base = parent && classes.get(parent.child(0).text()).node
      const vars = { ...constants, ...(base && properties(base)), ...properties(node) }
      if (parent) Object.assign(vars, args(parent))
      const examples = scannerExamples(base ?? node, vars, settings)
      items.push({ ...descriptor(base ?? node, vars, path, examples), className: name })
    } catch (error) {
      throw new Error(`Check hardware descriptor for ${name} in ${path}: ${error.message}`, { cause: error })
    }
  }
  // A new built-in using an unsupported declaration style must not disappear silently.
  const service = join(source, 'service/hal-service/src/main/java/dev/duma/android/hal/service/service/HalService.kt')
  const registrations = calls(parseKotlin(readFileSync(service, 'utf8')), 'tryRegisterPlugin')
  if (!registrations.length) throw Error('Missing built-in plugin registrations')
  for (const call of registrations) {
    const name = literal(args(call)[0], {}).split('.').at(-1)
    if (!items.some(item => item.className === name)) throw Error('Missing descriptor for ' + name)
  }
  // Validate all registrations first, including the demo stubs in older tags.
  const published = items.filter(i => !i.path.includes('/plugin-generic-demo-lib/') && !/^\[demo\]/i.test(i.title))
  published.sort((a, b) => a.id.localeCompare(b.id, 'en'))
  const interfaces = published.filter(item => item.isInterface)
  const plugins = published.filter(item => !item.isInterface)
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
