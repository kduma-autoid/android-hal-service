import { existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { catalog } from './hardware-catalog.mjs'

const site = fileURLToPath(new URL('..', import.meta.url))
const source = resolve(process.env.HAL_SOURCE || join(site, '../..'))
const { interfaces, plugins } = catalog(source)
const version = process.env.DOCS_VERSION || readFileSync(join(source, 'gradle.properties'), 'utf8')
  .match(/^projectVersion=(.+)$/m)[1]
const output = join(site, 'content/hardware')
const groups = [
  { name: 'Sunmi', folder: 'sunmi', items: plugins.filter(p => p.id.startsWith('sunmi.')) },
  { name: 'Other plugins', folder: 'other', items: plugins.filter(p => !p.id.startsWith('sunmi.')) },
]
const slug = id => id.replaceAll('.', '-').replace(/([a-z])([A-Z])/g, '$1-$2').toLowerCase()
const code = value => '`' + value + '`'
const link = item => '[' + code(item.id) + '](' + item.url + ')'
const escape = text => text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('|', '&#124;')
  .replaceAll('{', '&#123;').replaceAll('}', '&#125;').replaceAll('[', '&#91;').replaceAll(']', '&#93;')
const label = item => item.title.replace(/^Sunmi: /, '')
const nav = item => ({ text: escape(label(item)), link: item.url })

for (const item of interfaces) item.url = '/hardware/interfaces/' + slug(item.id)
for (const group of groups) {
  group.url = '/hardware/plugins/' + group.folder + '/'
  group.items.sort((a, b) => label(a).localeCompare(label(b), 'en'))
  for (const item of group.items) item.url = group.url + slug(item.id.replace(/^sunmi\./, ''))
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

function api(item, event) {
  const entries = item.operations.filter(op => op.event === event)
  if (!entries.length) return ''
  const rows = entries.map(op => {
    const flags = [op.experimental && !item.experimental && 'Experimental', op.superRequired && 'Super']
    const badges = flags.filter(Boolean).map(flag => ' <small>' + flag + '</small>').join('')
    return '- ' + code(op.name) + badges + '  \n  ' + escape(op.description)
  })
  return '## ' + (event ? 'Events' : 'Commands') + '\n\n<div class="hal-operations">\n\n' +
    rows.join('\n') + '\n\n</div>'
}

function detail(item, breadcrumb, relationships) {
  const example = join(site, 'hardware', item.id + '.md')
  const permissions = [...new Set(item.operations.map(op => op.permission))]
  const identity = permissions.length === 1 && permissions[0] === item.id
    ? 'ID and permission ' + code(item.id)
    : 'ID ' + code(item.id) + (permissions.length ? ' · Permission ' + permissions.map(code).join(', ') : '')
  const features = item.features.map(f => '- ' + code(f.key) + ' — ' + escape(f.description))
  write(item.url,
    '<div class="hal-trail">\n\n[Hardware](/hardware/) / ' + breadcrumb + '\n\n</div>',
    '# ' + escape(item.title), identity,
    escape(item.description),
    item.path.includes('/plugin-generic-demo-lib/') && 'Available in development builds only.',
    item.experimental && '::: warning Experimental\nCheck the build and experimental access on the device before using this plugin.\n:::',
    ...relationships,
    existsSync(example) && readFileSync(example, 'utf8').trim(),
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
  '[Compare all interfaces](/hardware/interfaces/)',
  '## Plugins',
  cards(groups.map(g => ({ title: g.name, id: g.items.length + ' plugins', url: g.url }))),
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

write('/hardware/plugins/', '# Plugins',
  'A plugin can implement an [interface](/hardware/interfaces/), expose native commands and events, or both. Plugins that only register a contract are listed with that interface.',
  ...groups.map(g => '## [' + g.name + '](' + g.url + ')\n\n' + cards(g.items)))
for (const group of groups) {
  write(group.url, '# ' + (group.name === 'Sunmi' ? 'Sunmi plugins' : group.name),
    '[All plugins](/hardware/plugins/) · [Interfaces](/hardware/interfaces/)', cards(group.items))
  for (const plugin of group.items) {
    const bindings = plugin.bindings.map(b => {
      const item = interfaces.find(i => i.id === b.id)
      return 'Implements ' + link(item) + ' with priority ' + b.priority + '.' +
        (b.features.length ? ' Optional features include ' + b.features.map(code).join(', ') + '.' : '')
    })
    detail(plugin, '[Plugins](/hardware/plugins/) / [' + group.name + '](' + group.url + ')', [
      ...bindings,
      plugin.operations.length ? 'Use the native names below directly, without a provider suffix.'
        : 'Use the commands and events of the linked interface. This plugin has no native commands or events.',
    ])
  }
}

const sidebar = {
  text: 'Hardware', link: '/hardware/', collapsed: true,
  items: [
    { text: 'Interfaces', link: '/hardware/interfaces/', collapsed: true, items: interfaces.map(nav) },
    { text: 'Plugins', link: '/hardware/plugins/', collapsed: true, items: groups.map(g => ({
      text: g.name, link: g.url, collapsed: true, items: g.items.map(nav),
    })) },
  ],
}
mkdirSync(join(site, '.generated'), { recursive: true })
writeFileSync(join(site, '.generated/hardware.json'), JSON.stringify({ version, sidebar }))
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
