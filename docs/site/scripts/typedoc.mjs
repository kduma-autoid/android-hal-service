import { execFileSync } from 'node:child_process'
import { mkdir, readFile, readdir, writeFile } from 'node:fs/promises'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { Application } from 'typedoc'

const site = fileURLToPath(new URL('..', import.meta.url))
const source = resolve(process.env.HAL_SOURCE || join(site, '../..'))
const tsRoot = join(source, 'clients/ts')
const packageRoot = join(tsRoot, 'packages')
const version = process.env.DOCS_VERSION || 'local'
const revision = execFileSync('git', ['rev-parse', 'HEAD'], { cwd: source, encoding: 'utf8' }).trim()
const scratch = join(site, '.generated')
const output = join(scratch, 'typescript')
const base = process.env.DOCS_BASE || '/docs/'

const paths = {}
const entryPoints = {}
for (const dir of (await readdir(packageRoot, { withFileTypes: true })).filter((dir) => dir.isDirectory())) {
  const pkg = join(packageRoot, dir.name)
  const manifest = JSON.parse(await readFile(join(pkg, 'package.json'), 'utf8'))
  if (manifest.private) continue
  for (const [subpath, options] of Object.entries(manifest.exports || {})) {
    const entry = options?.import?.default
    if (typeof entry !== 'string' || !entry.startsWith('./dist/')) continue
    const name = manifest.name + (subpath === '.' ? '' : subpath.slice(1))
    const file = join(pkg, entry.replace('./dist/', 'src/').replace(/\.(?:m?js)$/, '.ts'))
    if (subpath === './hardware/*') {
      const hardwareDir = join(pkg, 'src/hardware')
      const files = await readdir(hardwareDir)
      for (const filename of files.filter(f => f.endsWith('.ts')).sort()) {
        const id = filename.slice(0, -3)
        const path = join(hardwareDir, filename)
        const specifier = manifest.name + '/hardware/' + id
        paths[specifier] = [path]
        entryPoints[specifier] = path
      }
    } else {
      paths[name] = [file]
      entryPoints[name] = file
    }
  }
}
if (!entryPoints['@kduma-autoid/hal-client/web']) throw new Error('Missing public web client entry point')

const baseConfig = JSON.parse(await readFile(join(tsRoot, 'tsconfig.base.json'), 'utf8'))
await mkdir(scratch, { recursive: true })
const tsconfig = join(scratch, 'tsconfig.typedoc.json')
await writeFile(tsconfig, JSON.stringify({
  compilerOptions: {
    ...baseConfig.compilerOptions,
    lib: ['ES2022', 'DOM'],
    paths,
    types: ['node'],
    typeRoots: [join(site, 'node_modules/@types')],
  },
  files: Object.values(entryPoints),
}))

const app = await Application.bootstrap({
  tsconfig,
  entryPoints: Object.values(entryPoints),
  name: `HAL Service TypeScript · ${version}`,
  alwaysCreateEntryPointModule: true,
  excludeInternal: true,
  excludePrivate: true,
  excludeExternals: true,
  gitRevision: revision,
  sourceLinkTemplate: 'https://github.com/kduma-autoid/android-hal-service/blob/{gitRevision}/{path}#L{line}',
  basePath: source,
  displayBasePath: packageRoot,
  navigationLinks: { 'HAL documentation': base + 'api/' },
  hostedBaseUrl: `https://hal.duma.dev${base}reference/typescript/`,
  readme: 'none',
})
const project = await app.convert()
if (!project || app.logger.hasErrors()) process.exit(1)
await app.generateDocs(project, output)
if (app.logger.hasErrors()) process.exit(1)
