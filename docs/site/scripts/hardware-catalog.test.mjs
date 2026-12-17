import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { catalog } from './hardware-catalog.mjs'

const { interfaces, plugins } = catalog(fileURLToPath(new URL('../../../', import.meta.url)))
const plugin = id => plugins.find(p => p.id === id)
const operation = (id, method) => plugin(id).operations.find(op => op.name === id + '.' + method)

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
  assert.ok(operation('sunmi.scanner.camera', 'getSymbologyOptions'))
  assert.ok(operation('mlkit.scanner.camera', 'trigger'))
  assert.equal(operation('mlkit.scanner.camera', 'getSymbologyOptions'), undefined)
})

test('native methods, event constants and access flags survive extraction', () => {
  assert.ok(operation('sunmi.rfid', 'deviceNotFound').event)
  assert.ok(operation('sunmi.nfc', 'modulesChanged').event)
  assert.equal(operation('dymo.m10', 'getWeight').permission, 'dymo.m10')
  const diagnostic = operation('sunmi.scanner.ss2222', 'readParam')
  assert.ok(diagnostic.superRequired && diagnostic.experimental)
  for (const item of [...interfaces, ...plugins]) {
    const names = item.operations.map(op => op.name)
    assert.equal(names.length, new Set(names).size, item.id)
    assert.ok(names.every(name => name.startsWith(item.id + '.')), item.id)
  }
})

test('the public catalog omits demo contracts, providers and Sunmi stubs', () => {
  assert.ok(!interfaces.some(i => i.id === 'demo'))
  for (const id of ['demo.alpha', 'demo.beta', 'sunmi.scanner', 'sunmi.printer']) {
    assert.equal(plugin(id), undefined)
  }
})

test('each command or event has example JSON and its own permission', () => {
  for (const item of [...interfaces, ...plugins]) {
    for (const op of item.operations) {
      const fields = op.event ? ['exampleEvent'] : ['exampleParameters', 'exampleOutput']
      for (const key of fields) assert.notEqual(JSON.stringify(op[key]), undefined, op.name + '.' + key)
      assert.ok(op.permission, op.name)
    }
  }
  assert.deepEqual(operation('sunmi.printerx.drawer', 'isOpen').exampleParameters, { printerId: '' })
  assert.deepEqual(operation('sunmi.printerx.drawer', 'open').exampleOutput, { resultCode: 0, message: '' })
  const scale = interfaces.find(i => i.id === 'scale')
  const reading = scale.operations.find(op => op.name === 'scale.getInfo').exampleOutput.reading
  assert.equal(reading.stable, true)
  assert.deepEqual(reading, scale.operations.find(op => op.name === 'scale.onWeight').exampleEvent)
  assert.deepEqual(operation('sunmi.nfc', 'getModules').exampleOutput,
    operation('sunmi.nfc', 'modulesChanged').exampleEvent)
})

test('group names survive inline, function and local list declarations', () => {
  assert.equal(operation('sunmi.printerx.printer', 'query.getStatus').group, 'Query API')
  assert.equal(operation('sunmi.tms.device', 'device_info.getSerialNo').group, 'Device Info')
  assert.equal(operation('sunmi.tms.device', 'runtime.gpsLocationChanged').group, 'Runtime')
  assert.equal(operation('mlkit.scanner.camera', 'getSymbologies').group, 'Configuration')
})

test('scanner examples use the defaults of the actual decoder', () => {
  for (const scanner of plugins.filter(p => p.bindings.some(b => b.id === 'barcodeScanner'))) {
    for (const key of ['Symbologies', 'SymbologyOptions']) {
      const get = operation(scanner.id, 'get' + key)
      if (get) assert.deepEqual(get.exampleOutput, operation(scanner.id, 'set' + key).exampleParameters)
    }
  }
  const options = id => operation(id, 'getSymbologyOptions').exampleOutput
  assert.equal(options('sunmi.scanner.camera').QR_CODE.inverse, 'auto')
  assert.equal(options('sunmi.scanner.ss2222').UPC_A.preamble, 'system')
  assert.equal(options('newland.scanner.cem200').EAN13.convertToIssn, true)
  assert.equal(operation('mlkit.scanner.camera', 'getSymbologies').exampleOutput.ITF, false)
  assert.equal(operation('sunmi.scanner.legacycamera', 'getSymbologies').exampleOutput.CODE11, false)
})
