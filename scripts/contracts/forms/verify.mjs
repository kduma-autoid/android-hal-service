import Ajv from 'ajv/dist/2020.js'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'

const root = new URL('../../../generated/hal/', import.meta.url)
const read = path => JSON.parse(readFileSync(new URL(path, root)))
const {contracts} = read('catalog.json')
const ajv = new Ajv({strict: false, allErrors: true, formats: {base64: true}})
const checked = new Set()
let examples = 0
let negatives = 0

function verify(op, kind, field) {
  const file = op.name + '.' + kind + '.json'
  assert(!checked.has(file), 'Duplicate schema ' + file)
  checked.add(file)
  const schema = read('schemas/' + file)
  const valid = ajv.compile(schema)
  assert(op.examples.length > 0, 'Missing examples for ' + file)
  for (const example of op.examples) {
    const value = example[field]
    assert(valid(value), file + ' / ' + example.title + ': ' + ajv.errorsText(valid.errors))
    examples++
    if (kind !== 'input') continue
    assert(!valid([]), file + ' accepts a non-object')
    negatives++
    for (const key of schema.required ?? []) {
      const copy = {...value}
      delete copy[key]
      assert(!valid(copy), file + ' accepts missing ' + key)
      negatives++
    }
  }
}

for (const contract of contracts) {
  for (const method of contract.methods) {
    verify(method, 'input', 'input')
    if (method.outputs) verify(method, 'output', 'output')
    else assert(method.examples.every(e => e.output == null), 'Undeclared result for ' + method.name)
  }
  for (const event of contract.events ?? []) verify(event, 'event', 'payload')
}
assert.deepEqual([...checked].sort(), readdirSync(new URL('schemas/', root)).sort())
console.log({schemas: checked.size, examples, negatives})
