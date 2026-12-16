# @kduma-autoid/hal-client-native-config

Internal, Node-only build tooling shared by `@kduma-autoid/hal-client-expo` (config plugin) and
`@kduma-autoid/hal-client-capacitor` (sync hook), so both produce identical native output. It has no
dependency on Expo or Capacitor and is not meant to be used directly by apps.

Embedded plugins are fixed at build time; nothing here loads libraries dynamically.

## Configuration

The same shape is used in Expo `app.json` plugin options and Capacitor `plugins.HalClient`:

```ts
{
  embeddedPlugins: [
    {
      artifact: 'plugin-generic-demo-lib',
      pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
      exposure: 'shared',
      pluginId: 'demo.alpha',
      label: 'Demo Alpha', // optional
      version: 1, // optional integer >= 0
    },
  ],
  mavenUrl: 'https://hal-registry.duma.dev/maven', // default
  sdkVersion: '0.0.18', // default: version of the npm package
}
```

- `artifact`: short name (`dev.duma.android.hal:<name>:<sdkVersion>`) or full `group:name:version`.
- `pluginClass`: fully qualified JVM class with a public no-arg constructor.
- `exposure`: `private` (default) or `shared`; `pluginId` is required for `shared` and unique among them.
- At most 16 shared plugins (provider slots); duplicate `pluginClass` is an error.
- Errors are `HalNativeConfigError` naming the entry (`embeddedPlugins[1].pluginClass: ...`).

### Development options

For example apps in this monorepo that must use unreleased artifacts (never publish to the real registry):

- `mavenLocal?: boolean` (default `false`): emit `mavenLocal()` before the HAL repository.
- `extraMavenRepositories?: string[]`: extra `https:` or `file:` repository URLs, emitted after the HAL repository.

Repository URLs must not embed credentials (`user:pass@`); put them in `gradle.properties` or environment variables.

## What gets generated

- Gradle: repository block (`gradleRepositoryBlock`, Kotlin and Groovy text) and dependencies
  (`gradleDependencies`): `hal-client-bridge` always, `hal-client-embedded` with any embedded plugin,
  `hal-client-provider` with any shared plugin, then each plugin artifact.
- `HalGeneratedPlugins.kt` (`generatedRegistrySource`): registers each plugin with
  `HalEmbeddedPlugins.install`; omitted (and removed) when there are no embedded plugins.
- Provider `<service>` elements for shared plugins (`providerServicesXml`, or `providerServices` for
  object-based manifest editing). The text is byte-identical to Kotlin `ProviderManifestGenerator`
  (`docs/spec/embedded-plugins.md`); `contract/provider-manifest.json` is the shared fixture.
  The structured form holds aapt2-escaped, not XML-escaped, values (the XML writer escapes them).
- `upsertBlock`: idempotent marker-delimited text patching (`// <hal:id>` / `<!-- <hal:id> -->`) for
  Gradle and manifest files.
