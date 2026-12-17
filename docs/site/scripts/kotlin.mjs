import kotlin from '@ast-grep/lang-kotlin'
import { parse, registerDynamicLanguage } from '@ast-grep/napi'

registerDynamicLanguage({ kotlin })
export const nodes = (root, kind) => root.findAll({ rule: { kind } })
export const child = (node, kind) => node.children().find(c => c.kind() === kind)
export const calls = (root, ...names) => nodes(root, 'call_expression').filter(c => names.includes(c.child(0).text()))

// Keep positional and named arguments distinct, including nested calls such as listOf(...).
export function args(call) {
  const list = child(child(call, 'call_suffix') ?? call, 'value_arguments')
  const result = {}
  for (const arg of list.children().filter(c => c.kind() === 'value_argument')) {
    const key = child(arg, '=') ? arg.child(0).text() : Object.keys(result).length
    result[key] = arg.children().at(-1)
  }
  return result
}

export function properties(root) {
  const values = {}
  for (const prop of nodes(root, 'property_declaration')) {
    if (!child(prop, '=')) continue
    const name = child(prop, 'variable_declaration')?.child(0).text()
    if (name && !prop.ancestors().some(n => n.kind() === 'function_declaration')) {
      values[name] = prop.children().at(-1)
    }
  }
  return values
}

// Only accept literal metadata, concatenation and references to known constants.
// An unfamiliar expression must fail the build instead of producing a plausible API name.
export function literal(node, vars, depth = 0) {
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
      return (raw.startsWith('"""') ? raw.slice(3, -3) : JSON.parse(raw))
        .replace(/\$\{JsonPrimitive\((\w+)\)\}/g, (_, key) => JSON.stringify(read(vars[key])))
        .replace(/\$(\w+)/g, (_, name) => read(vars[name]))
    case 'call_expression':
      if (['listOf', 'emptyList'].includes(node.child(0).text())) return Object.values(args(node)).map(read)
  }
  throw Error(`Unsupported Kotlin expression: ${raw}`)
}

export const parseKotlin = source => parse('kotlin', source).root()
