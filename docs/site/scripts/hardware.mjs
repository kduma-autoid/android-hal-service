import { contractDetails } from './operation.mjs'
import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { catalog } from './hardware-catalog.mjs'

const site = fileURLToPath(new URL('..', import.meta.url))
const source = resolve(process.env.HAL_SOURCE || join(site, '../..'))
const { interfaces, plugins } = catalog(source)
const version = process.env.DOCS_VERSION || readFileSync(join(source, 'gradle.properties'), 'utf8')
  .match(/^projectVersion=(.+)$/m)[1]
const manifest = join(source, 'generated/hal/catalog.json')
const models = existsSync(manifest) ? JSON.parse(readFileSync(manifest, 'utf8')).models ?? {} : {}
const output = join(site, 'content/hardware')
const sunmi = { name: 'Sunmi', url: '/hardware/plugins/sunmi/', items: [], sections: [] }
const other = { name: 'Other plugins', url: '/hardware/plugins/other/', items: [], sections: [] }
const groups = [sunmi, other]
const sectionNames = {
  printerx: 'PrinterX', sunmiperipher: 'Sunmi Peripheral', sunmiscannersdk: 'Sunmi Scanner SDK', tms: 'TMS',
}
const slug = id => id.replaceAll('.', '-').replace(/([a-z])([A-Z])/g, '$1-$2').toLowerCase()
const code = value => '`' + value + '`'
const link = item => '[' + code(item.id) + '](' + item.url + ')'
const escape = text => text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('|', '&#124;')
  .replaceAll('{', '&#123;').replaceAll('}', '&#125;').replaceAll('[', '&#91;').replaceAll(']', '&#93;')
const label = item => item.title.replace(/^Sunmi: /, '').replace(/^TMS \((.+)\)$/, '$1')
const nav = item => ({ text: escape(label(item)), link: item.url })

for (const item of interfaces) item.url = '/hardware/interfaces/' + slug(item.id)
// Mirror directories above the plugin module, preserving the individual page URLs.
for (const plugin of plugins) {
  const group = plugin.path.startsWith('plugins/sunmi/') ? sunmi : other
  plugin.url = group.url + slug(plugin.id.replace(/^sunmi\./, ''))
  const [folder, subfolder] = plugin.path.split('/src/main/')[0].split('/').slice(2)
  if (group === other || !subfolder) {
    group.items.push(plugin)
    continue
  }
  const url = group.url + folder + '/'
  let section = group.sections.find(section => section.url === url)
  if (!section) {
    section = { name: sectionNames[folder] ?? folder, url, items: [] }
    group.sections.push(section)
  }
  section.items.push(plugin)
}
sunmi.sections.sort((a, b) => a.name.localeCompare(b.name, 'en'))
for (const group of [...groups, ...sunmi.sections]) {
  group.items.sort((a, b) => label(a).localeCompare(label(b), 'en'))
}

function write(url, ...parts) {
  const file = join(output, url.slice('/hardware/'.length) + (url.endsWith('/') ? 'index.md' : '.md'))
  if (existsSync(file)) throw Error('Duplicate hardware page ' + url)
  mkdirSync(dirname(file), { recursive: true })
  writeFileSync(file, parts.filter(Boolean).join('\n\n') + '\n')
}

function cards(items) {
  const rows = items.map(item =>
    '- [**' + escape(label(item)) + '** ' + code(item.id) + '](' + item.url + ')')
  return '<div class="hal-catalog">\n\n' + rows.join('\n') + '\n\n</div>'
}

function example(label, payload) {
  return ['<div>', '**' + label + '**', '```json\n' + JSON.stringify(payload, null, 2) + '\n```', '</div>'].join('\n\n')
}

function operation(item, op) {
  const flags = [op.experimental || item.experimental ? 'Experimental' : '', op.superRequired && 'Super required']
  const badges = flags.filter(Boolean).map(flag => '<small>' + flag + '</small>').join(' ')
  const samples = op.event
    ? [example('Event payload', op.exampleEvent)]
    : [example('Parameters', op.exampleParameters), example('Response', op.exampleOutput)]
  const summary = op.event ? 'Example event' : 'JSON examples'
  const open = item.operations.length <= 3 ? ' open' : ''
  return [
    '<div class="hal-operation">',
    '#### ' + code(op.name) + ' {#api-' + op.name.toLowerCase().replaceAll('.', '-') + '}',
    escape(op.description),
    '<div class="hal-access">Permission <code>' + escape(op.permission) + '</code> ' + badges + '</div>',
    ...(op.examples ? contractDetails(item, op, models, escape, code) : [
    '<details' + open + '><summary>' + summary + '</summary>',
    '<div class="hal-samples">', ...samples, '</div>', '</details>']), '</div>',
  ].join('\n\n')
}

function api(item, event) {
  const entries = item.operations.filter(op => op.event === event)
  if (!entries.length) return ''
  const title = event ? 'Events' : 'Commands'
  const sections = ['## ' + title]
  for (const [name, ops] of Object.entries(Object.groupBy(entries, op => op.group ?? ''))) {
    if (name) sections.push('### ' + escape(name) + ' {#' + title.toLowerCase() + '-' + slug(name).replaceAll(' ', '-') + '}')
    sections.push(...ops.map(op => operation(item, op)))
  }
  return sections.join('\n\n')
}

function detail(item, breadcrumb, relationships) {
  const guide = join(site, 'hardware', item.id + '.md')
  const features = item.features.map(f => '- ' + code(f.key) + ' — ' + escape(f.description))
  write(item.url,
    '---\noutline: [2, 3]\n---',
    '<div class="hal-trail">\n\n[Hardware](/hardware/) / ' + breadcrumb + '\n\n</div>',
    '# ' + escape(item.title), 'ID ' + code(item.id),
    escape(item.description),
    item.experimental && '::: warning Experimental\nCheck the build and experimental access on the device before using this plugin.\n:::',
    ...relationships,
    existsSync(guide) && readFileSync(guide, 'utf8').trim(),
    features.length && '## Optional features\n\n' + features.join('\n'),
    api(item, false), api(item, true),
    '[Kotlin source · v' + version + '](https://github.com/kduma-autoid/android-hal-service/blob/v' +
      version + '/' + item.path + ') · [Provider selection](/guides/provider-selection)')
}

// Only generated Markdown lives here. Remove stale pages when switching release tags.
const marker = join(output, '.generated')
if (existsSync(output) && !existsSync(marker)) throw Error('Refusing to replace non-generated ' + output)
rmSync(output, { recursive: true, force: true })
mkdirSync(output, { recursive: true })
writeFileSync(marker, 'Edit the examples in docs/site/hardware instead.\n')
write('/hardware/', '# Hardware',
  'Start with an interface to support several devices with the same code. Choose a plugin for commands specific to a device or vendor.',
  '## Interfaces', cards(interfaces),
  '[Browse all interfaces](/hardware/interfaces/)',
  '## Plugins',
  cards(groups.map(groupCard)),
  '[Browse all plugins](/hardware/plugins/)',
  '## Check your device',
  'This catalog covers the source for HAL Service ' + version + '. A device exposes a subset depending on its hardware, build, installed plugins and your token. Check the live catalog with the client from [First command](/getting-started/first-command).',
  '```ts\nconst { interfaces, plugins } = await client.getDescribe();\nconsole.log(interfaces?.map(i => i.interfaceId));\nconsole.log(plugins.map(p => p.pluginId));\n```')

write('/hardware/interfaces/', '# Interfaces',
  'Each interface defines the commands, events and permissions shared by its providers. HAL routes a call to the default provider unless you [select one explicitly](/guides/provider-selection).',
  ...interfaces.map(i => '## [' + i.title + '](' + i.url + ')\n\n' + code(i.id) + ' · ' + escape(i.description)),
  '[Browse plugins](/hardware/plugins/)')
for (const item of interfaces) {
  const providers = plugins.flatMap(plugin => plugin.bindings.filter(b => b.id === item.id)
    .map(b => ({ ...b, plugin }))).sort((a, b) => b.priority - a.priority)
  const rows = providers.map(p => {
    const flags = [p.plugin.experimental && 'Experimental', ...p.features.map(code)].filter(Boolean)
    return '- ' + link(p.plugin) + ' <span>Priority ' + p.priority + '</span>' +
      (flags.length ? '  \n  ' + flags.join(' · ') : '')
  })
  detail(item, '[Interfaces](/hardware/interfaces/)', [
    'Registered by ' + code(item.pluginId) + '.',
    '## Providers',
    rows.length ? '<div class="hal-providers">\n\n' + rows.join('\n') + '\n\n</div>'
      : 'No providers are declared in this release.',
    'Check ' + code('isDefault') + ' in ' + code('system.describe') + ' on the device. The user can override the priority order.',
  ])
}

function groupCard(group) {
  const count = group.items.length + (group.sections ?? []).reduce((n, section) => n + section.items.length, 0)
  return { title: group.name, id: count + ' plugins', url: group.url }
}

function groupContents(group) {
  const sections = group.sections?.map(groupCard) ?? []
  return cards([...sections, ...group.items])
}

write('/hardware/plugins/', '# Plugins',
  'A plugin can implement an [interface](/hardware/interfaces/), expose native commands and events, or both. Plugins that only register a contract are listed with that interface.',
  ...groups.map(g => '## [' + g.name + '](' + g.url + ')\n\n' + groupContents(g)))
function pluginPages(group, parents) {
  const title = group === sunmi ? 'Sunmi plugins' : group.name
  write(group.url, '# ' + title, parents + ' · [Interfaces](/hardware/interfaces/)', groupContents(group))
  const breadcrumb = parents + ' / [' + group.name + '](' + group.url + ')'
  for (const section of group.sections ?? []) pluginPages(section, breadcrumb)
  for (const plugin of group.items) {
    const bindings = plugin.bindings.map(b => {
      const item = interfaces.find(i => i.id === b.id)
      return 'Implements ' + link(item) + ' with priority ' + b.priority + '.' +
        (b.features.length ? ' Optional features include ' + b.features.map(code).join(', ') + '.' : '')
    })
    detail(plugin, breadcrumb, [
      ...bindings,
      plugin.operations.length ? 'Use the native names below directly, without a provider suffix.'
        : 'Use the commands and events of the linked interface. This plugin has no native commands or events.',
    ])
  }
}

for (const group of groups) pluginPages(group, '[Plugins](/hardware/plugins/)')

function groupNav(group) {
  return {
    text: group.name, link: group.url, collapsed: true,
    items: [...(group.sections ?? []).map(groupNav), ...group.items.map(nav)],
  }
}

const sidebar = {
  text: 'Hardware', link: '/hardware/', collapsed: true,
  items: [
    { text: 'Interfaces', link: '/hardware/interfaces/', collapsed: true, items: interfaces.map(nav) },
    { text: 'Plugins', link: '/hardware/plugins/', collapsed: true, items: groups.map(groupNav) },
  ],
}
mkdirSync(join(site, '.generated'), { recursive: true })
writeFileSync(join(site, '.generated/hardware.json'), JSON.stringify({ version, sidebar, hasContracts: existsSync(manifest) }))
console.log('Hardware ' + version + ': ' + interfaces.length + ' interfaces, ' + plugins.length + ' plugins')

// Keep previously shared documentation links working, including archive paths.
for (const [old, target] of Object.entries({
  printers: 'interfaces/printer#printer-printescpos',
  'barcode-scanners': 'interfaces/barcode-scanner',
  scales: 'interfaces/scale',
  nfc: 'plugins/sunmi/nfc',
  'other-devices': 'plugins/',
})) {
  write('/hardware/' + old,
    '---\nsearch: false\nhead:\n  - - meta\n    - http-equiv: refresh\n      content: "0; url=./' + target + '"\n---',
    '[Open the hardware reference](/hardware/' + target + ')')
}
