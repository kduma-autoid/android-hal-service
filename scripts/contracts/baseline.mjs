// The reference inventory is deliberately independent of the new descriptor model.
import { catalog } from '../../docs/site/scripts/hardware-catalog.mjs'
import { fileURLToPath } from 'node:url'
import { readFileSync, writeFileSync } from 'node:fs'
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
if (process.argv.includes('--write')) writeFileSync(snapshot, inventory)
else deepStrictEqual(inventory.trimEnd().split('\n'), readFileSync(snapshot, 'utf8').trimEnd().split('\n'))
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
