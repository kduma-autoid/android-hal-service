# Intent and Broadcast

If the corresponding transports are enabled in HAL Service, an Android app can send individual commands through an Intent and receive selected events through Broadcast.

- `dev.duma.hal.REQUEST_TOKEN` requires starting the activity for a result. It accepts `clientId` and an optional `serviceKey`.
- `dev.duma.hal.EXECUTE` accepts `token`, `method`, and JSON in `params`. When the caller awaits a result, the `result` extra contains the JSON response or error. For interface commands, the `provider` extra identifies the provider.
- Broadcast uses the `dev.duma.hal.event.{eventName}` action with `event`, `data`, and an optional `source` extra. Broadcasts are public and include events selected by the operator.

[Intent specification (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/protocol-intent.md) · [Broadcast specification (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/protocol-broadcast.md)
