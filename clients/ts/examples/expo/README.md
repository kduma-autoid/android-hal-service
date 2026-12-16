# HAL Expo example

Expo SDK 58 demo app (Android + Web) for `@kduma-autoid/hal-client-expo`. It shows, on one screen: link and
authorization state, token request, plugins and providers (the active implementation per interface), a JSON
command console (including `method@provider` and "use this provider for the next call"), an event monitor and
a log of provider changes (a provider app installed or removed while the demo runs). `DemoAlphaPlugin` from
`plugin-generic-demo-lib` is embedded as the shared plugin `demo.alpha` through the config plugin options in
`app.json` (`mavenLocal: true` is a development option for unpublished SDK builds).

## Why this is not part of the `clients/ts` workspace

The example has its **own install root** (`pnpm-workspace.yaml` with `packages: []`, own `pnpm-lock.yaml`,
hoisted `node_modules`), so CI's `pnpm install --frozen-lockfile` and `pnpm -r build/test` for `clients/ts`
never install React Native / Expo for it. It consumes the SDK packages through `link:` dependencies, i.e. their
built `dist` folders; `metro.config.js` watches `clients/ts/packages` and resolves every bare import from this
app's `node_modules` only, so there is exactly one copy of `react-native` and `expo` in the bundle.

## Run

```sh
# 1. Build the SDK packages (once, and after changing them)
pnpm --dir clients/ts install
pnpm --dir clients/ts -r build

# 2. Install the example
cd clients/ts/examples/expo
pnpm install

# Web
pnpm export:web            # static export to dist/ (checks that the bundle builds)
pnpm web                   # dev server; set the HAL Service URL in the app (CORS must allow the page)

# Android (development build, not Expo Go)
pnpm prebuild:android      # generates android/ incl. HalGeneratedPlugins.kt, manifest services, Gradle entries
# publish the SDK to ~/.m2 first (the app resolves it through mavenLocal): the Gradle `publishToMavenLocal`
# task of hal-client-bridge, hal-client-embedded, hal-client-provider and plugin-generic-demo-lib (and their dependencies)
pnpm android
```

`android/` and `dist/` are generated and git-ignored.
