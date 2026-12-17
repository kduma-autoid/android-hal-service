import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { catalog } from './hardware-catalog.mjs'

const { interfaces, plugins } = catalog(fileURLToPath(new URL('../../../', import.meta.url)))
const plugin = id => plugins.find(p => p.id === id)
const command = (id, method) => plugin(id).operations.find(op => op.name === id + '.' + method)

test('interface definers and providers have distinct entries', () => {
  const printer = interfaces.find(i => i.id === 'printer')
  assert.equal(printer.pluginId, 'interface.printer')
  assert.equal(plugin(printer.pluginId), undefined)
  assert.ok(printer.operations.some(op => op.name === 'printer.printEscPos' && op.permission === 'printer'))
  assert.ok(printer.features.some(f => f.key === 'zpl'))
  const binding = plugin('sunmi.printerx.printer').bindings.find(b => b.id === 'printer')
  assert.ok(binding.features.includes('escpos'))
  assert.ok(!binding.features.includes('zpl'))
})

test('inherited and conditional declarations match their concrete providers', () => {
  assert.deepEqual(plugin('demo.alpha').bindings[0].features, ['uppercase'])
  assert.deepEqual(plugin('demo.beta').bindings[0].features, ['reverse'])
  assert.ok(command('sunmi.scanner.camera', 'getSymbologyOptions'))
  assert.ok(command('mlkit.scanner.camera', 'trigger'))
  assert.equal(command('mlkit.scanner.camera', 'getSymbologyOptions'), undefined)
})

test('native methods, event constants and access flags survive extraction', () => {
  assert.ok(command('sunmi.rfid', 'deviceNotFound').event)
  assert.ok(command('sunmi.nfc', 'modulesChanged').event)
  assert.equal(command('dymo.m10', 'getWeight').permission, 'dymo.m10')
  const diagnostic = command('sunmi.scanner.ss2222', 'readParam')
  assert.ok(diagnostic.superRequired && diagnostic.experimental)
  for (const item of [...interfaces, ...plugins]) {
    const names = item.operations.map(op => op.name)
    assert.equal(names.length, new Set(names).size, item.id)
    assert.ok(names.every(name => name.startsWith(item.id + '.')), item.id)
  }
})
