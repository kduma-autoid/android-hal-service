# HAL Capacitor demo

Capacitor 9 + Vite + TypeScript (vanilla) demo of the HAL SDK for **Android** and **Web**
(`@kduma-autoid/hal-client-capacitor`). `DemoAlphaPlugin` (`demo.alpha`, shared) is compiled into the app through
`capacitor.config.ts`.

Demo features (plan section 17): connection and authorization state, token request, plugins with their active
implementation, interfaces and providers, any JSON command with provider selection (`method@providerId`) and the
route taken (`local` / `provider` / `sourceId`), an event monitor, and live refresh on `system.plugins.changed`
when a provider is installed or removed.

## This is its own pnpm root

The example is **not** part of the `clients/ts` pnpm workspace (`packages/*` and `example`), so CI's
`pnpm install --frozen-lockfile` and `pnpm -r build/test` for `clients/ts` neither install Capacitor's CLI and Android
packages for it nor build it. It has its own `pnpm-workspace.yaml` and `pnpm-lock.yaml`, and consumes the SDK
package through `link:../../packages/capacitor` (the package must be built first; it brings its own dependencies from
the workspace `node_modules`).

Requires Node 24+ (Capacitor 9 CLI) and a JDK 21 / Android SDK for the Android build.

```sh
pnpm --dir clients/ts install && pnpm --dir clients/ts -r build     # the SDK packages
pnpm --dir clients/ts/examples/capacitor install                    # the example
```

## Web

```sh
pnpm --dir clients/ts/examples/capacitor dev       # or: build
```

Enter the HAL Service URL (and a service key if the service requires one), then **Request token**.

## Android

```sh
cd clients/ts/examples/capacitor
pnpm build                  # web bundle into dist/
npx cap sync android        # copies the bundle, runs the hal-capacitor-sync hook
cd android && ./gradlew :app:assembleDebug
```

`capacitor:sync:after` (package.json) runs `hal-capacitor-sync`, which patches `android/` from
`plugins.HalClient` in `capacitor.config.ts`: the Maven repositories, the app dependencies, the `<service>` for the
shared `demo.alpha`, and `HalGeneratedPlugins.kt`. The generated `android/` project is committed (Capacitor practice;
build outputs and generated assets are ignored); the HAL blocks are between `// <hal:...>` markers.

The demo runs against an unreleased SDK, so `mavenLocal: true` is set in `capacitor.config.ts`: publish the SDK
and the demo plugin library first (`./gradlew publishToMavenLocal` in the repository root). Remove the option to
resolve from `https://hal-registry.duma.dev/maven`.

With the HAL Service installed the app shows the remote plugins as well; without it, only the embedded
`demo.alpha` works (connection state `unavailable`, `demo.*` calls need no token).
