import { args, calls, child, literal, nodes } from './kotlin.mjs'

// Scanner plugins construct their JSON examples from the Kotlin factory settings.
// Read only the public defaults, without running device or USB code.
function mapValues(map, decode) {
  return Object.fromEntries(Object.values(args(map)).map(pair => {
    if (pair.child(1).text() !== 'to') throw Error('Expected a Kotlin map entry')
    const key = literal(pair.child(0), {})
    return [key, decode(pair.child(2), key)]
  }))
}

function options({ root, values }) {
  const decode = call => {
    const a = args(call)
    const fn = call.child(0).text()
    const read = node => literal(node, values)
    if (fn === 'Option') {
      const index = a.factory ? read(a.factory) : 0
      return a[1] ? read(a[1])[index] : index === 1
    }
    if (fn === 'ScannerOption.choice') return read(a.factory ?? a[2])
    if (fn === 'ScannerOption.switch' || fn === 'switch') return a.factory ? read(a.factory) : false
    // Local factories such as inverse(), preamble() and transmitCheckDigit().
    const helper = nodes(root, 'function_declaration').find(f => child(f, 'simple_identifier')?.text() === fn)
    const [factory] = helper ? calls(helper, 'ScannerOption.choice', 'ScannerOption.switch') : []
    if (!factory) throw Error('Unknown scanner option ' + fn)
    return decode(factory)
  }
  return mapValues(values.options ?? values.all, group => mapValues(group, decode))
}

function switches(keys, condition) {
  const [set] = calls(condition, 'setOf')
  const names = Object.values(args(set)).map(node => literal(node, {}))
  const excluded = condition.text().includes('!in')
  return mapValues(keys, (_, key) => names.includes(key) !== excluded)
}

export function scannerExamples(root, vars, settings) {
  if (vars.decoderSettings) {
    const decoder = settings.get(vars.decoderSettings.text())
    const getter = nodes(root, 'getter').find(n => n.text().includes('JsonPrimitive(exampleDecoderVersion)'))
    return {
      exampleDevice: JSON.parse(literal(child(getter, 'function_body').children().at(-1), vars)),
      symbologies: mapValues(decoder.values.symbologies, call => literal(args(call)[3], {})),
      options: decoder.values.options ? options(decoder) : null,
    }
  }
  if (vars.SYMBOLOGY_EXTRAS) {
    return { symbologiesExample: switches(vars.SYMBOLOGY_EXTRAS, vars.DEFAULT_SYMBOLOGIES) }
  }
  if (root.text().includes('Ss2222Parameters.factorySymbologies')) {
    const { values } = settings.get('Ss2222Parameters')
    return {
      'Ss2222Parameters.factorySymbologies.toString()': switches(values.symbologies, values.factorySymbologies),
      'Ss2222SymbologyOptions.factory.toString()': options(settings.get('Ss2222SymbologyOptions')),
    }
  }
  if (root.text().includes('Cem200Settings.factorySymbologies')) {
    const cem = settings.get('Cem200Settings')
    return {
      'Cem200Settings.factorySymbologies.toString()': mapValues(cem.values.symbologies,
        pair => literal(child(pair, 'infix_expression').child(2), {})),
      'Cem200Settings.factoryOptions.toString()': options(cem),
    }
  }
  return {}
}
