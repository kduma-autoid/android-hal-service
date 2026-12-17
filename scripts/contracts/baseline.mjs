// The reference inventory is deliberately independent of the new descriptor model.
import { catalog } from '../../docs/site/scripts/hardware-catalog.mjs'
import { fileURLToPath } from 'node:url'
import { readFileSync } from 'node:fs'
import { deepStrictEqual } from 'node:assert'

const root = fileURLToPath(new URL('../../', import.meta.url))
const snapshot = new URL('baseline.tsv', import.meta.url)
const { interfaces, plugins } = catalog(root)
const rows = []
let methods = 0, events = 0
for (const item of [...interfaces, ...plugins]) {
  const kind = item.isInterface ? 'interface' : 'plugin'
  rows.push([kind, item.id, item.id, '', !!item.experimental, false])
  for (const op of item.operations) {
    if (op.event) events++
    else methods++
    rows.push([op.event ? 'event' : 'method', item.id, op.name, op.permission,
      !!(item.experimental || op.experimental), !!op.superRequired])
  }
  for (const binding of item.bindings) {
    rows.push(['provides', item.id, binding.id, binding.priority, [...binding.features].sort().join(',') || '-'])
  }
}
const inventory = rows.map(row => row.join('\t')).sort().join('\n') + '\n'
const before = readFileSync(snapshot, 'utf8').trimEnd().split('\n')
const additions = readFileSync(new URL('additions.tsv', import.meta.url), 'utf8').trimEnd().split('\n')
const migrated = JSON.parse(readFileSync(new URL('../../generated/hal/catalog.json', import.meta.url))).contracts
const exported = new Set(migrated.flatMap(c => [...c.methods,...c.events ?? []].map(op => op.name)))
const expected = before.filter(line => /^(event|method)\t/.test(line))
const missing = expected.filter(line => !exported.has(line.split('\t')[2]))
console.log('Migration coverage', expected.length - missing.length, '/', expected.length)
console.log('Additional declarations', additions.map(line => line.split('\t')[2]))
deepStrictEqual(missing, [], 'Operations missing from the generated catalog')
deepStrictEqual(inventory.trimEnd().split('\n'), [...before,...additions].sort())
console.log({ interfaces: interfaces.length, plugins: plugins.length, methods, events,
  documentationCatalogBytes: Buffer.byteLength(JSON.stringify({ interfaces, plugins })) })

// Compare the host JVM export to the independent source inventory.
const file = process.argv.find(arg => arg.endsWith('.json'))
if (file) {
  const bytes = readFileSync(file)
  const descriptor = JSON.parse(bytes)
  const expected = plugins.find(p => p.id === descriptor.pluginId)
  const actual = descriptor.groups.flatMap(g => [...(g.methods ?? []), ...(g.events ?? [])])
  deepStrictEqual(actual.map(op => op.name).sort(), expected.operations.map(op => op.name).sort())
  for (const op of actual) {
    const ref = expected.operations.find(o => o.name === op.name)
    deepStrictEqual(op.requiredPermission, ref.permission)
    for (const key of ref.event ? ['exampleEvent'] : ['exampleParameters', 'exampleOutput']) {
      deepStrictEqual(JSON.parse(op[key]), ref[key], op.name + '.' + key)
    }
  }
  console.log({ plugin: descriptor.pluginId, descriptorBytes: bytes.length })
}
