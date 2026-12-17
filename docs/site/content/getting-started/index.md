# Introduction

HAL Service gives Android apps access to peripherals through a shared catalog of commands and events. Each plugin integrates a device. Your app can call the plugin's methods through an SDK or use a protocol directly.

| Where your app runs | Start here |
| --- | --- |
| Browser or Node.js | [JavaScript / TypeScript](/sdks/typescript) |
| Expo or Capacitor | [Expo](/sdks/expo) or [Capacitor](/sdks/capacitor) |
| Native Android | [Kotlin](/sdks/kotlin) or [Java](/sdks/java) |
| Custom protocol client | [HTTP](/api/http), [WebSocket](/api/websocket), or [AIDL](/api/aidl) |

1. [Install HAL Service and the SDK](/getting-started/installation).
2. [Request a token and inspect the catalog](/getting-started/first-command).
3. [Receive your first scan](/getting-started/first-event).

For hardware that needs to run in your app process, see [Embedded plugins](/guides/embedded-plugins). You can inspect a connected device interactively in the [web demo](https://hal.duma.dev/).

The examples target HAL Service and SDK **__HAL_VERSION__**. [Browse documentation versions](/releases).
