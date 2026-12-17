import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
import { readFileSync } from 'node:fs'

const root = new URL('../../../', import.meta.url)
const catalog = JSON.parse(readFileSync(new URL('generated/hal/catalog.json', root)))
const browser = await chromium.launch({ executablePath: process.env.CHROME_BIN || '/usr/bin/google-chrome', args: ['--no-sandbox'] })
try {
  const page = await browser.newPage()
  const errors = []
  page.on('pageerror', e => errors.push(e.message))
  await page.goto(new URL('client/test.html', root).href)
  await page.evaluate(() => renderPlugins({plugins:[{name:'Fixture',groups:[{
    methods:[{name:'light.flash',description:'Flash',examples:[{title:'Flash',input:{color:'blue',onMs:1,offMs:2}}]}]
  }]}]}))
  const editor = page.locator('.method-card textarea').first()
  await page.getByLabel('input.onMs').fill('20')
  assert.equal(JSON.parse(await editor.inputValue()).onMs,20)
  await editor.fill('{')
  assert.equal(await editor.evaluate(el => el.checkValidity()), false)
  await page.getByLabel('Examples').selectOption({index:1})
  assert.equal(await editor.evaluate(el => el.checkValidity()), true)
  await editor.fill('{"color":"green","onMs":1,"offMs":2}')
  assert.equal(await page.getByLabel('input.color').inputValue(),'green')
  await page.evaluate(() => {
    const host = document.createElement('div')
    host.id = 'timing-editor'
    const raw = document.createElement('textarea')
    raw.setAttribute('aria-label', 'Timing JSON')
    document.body.append(host, raw)
    const form = window.HalForms.attach(host, raw, 'light.multiFlash', {externalExamples: true})
    form.reset(1)
  })
  const timings = page.locator('#timing-editor')
  const json = page.getByLabel('Timing JSON')
  assert.equal(await timings.getByLabel('Examples').count(), 0)
  assert.equal(await timings.getByLabel('input variant').count(), 0)
  await timings.getByRole('button', {name: 'Remove item 1'}).click()
  await timings.getByRole('button', {name: 'Add item'}).click()
  await timings.getByLabel('input.colors[1]').selectOption('blue')
  assert.deepEqual(JSON.parse(await json.inputValue()).colors, ['green', 'blue'])
  await timings.getByLabel('input.onMs').fill('-1')
  const error = await json.evaluate(el => el.validationMessage)
  assert.match(error, /onMs/)
  assert.doesNotMatch(error, /steps/)
  const failures = await page.evaluate(contracts => {
    const failures = []
    for (const c of contracts) for (const m of c.methods ?? []) {
      const host = document.createElement('div')
      const raw = document.createElement('textarea')
      const form = window.HalForms.attach(host,raw,m.name)
      for (const [i,example] of m.examples.entries()) {
        form.reset(i)
        if (!raw.checkValidity()) failures.push([m.name,example.title,raw.validationMessage])
      }
      form.destroy()
    }
    return failures
  },catalog.contracts)
  assert.deepEqual(failures,[])
  assert.deepEqual(errors,[])
} finally {
  await browser.close()
}
