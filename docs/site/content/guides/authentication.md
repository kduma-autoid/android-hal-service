# Authentication

A session token grants access to HAL Service. Embedded plugins run locally with the Android app's permissions and do not require a HAL token.

## User consent

Set a stable `clientId`, request the permissions you need, and call `requestToken()`. The device may show a consent dialog. If HAL returns a denial or a timeout, show that status and let the operator retry the request.

In the raw protocols, `requestedPermissions` is a nonempty array of nonempty strings. If you omit it, the operator or service key determines which permissions HAL can grant. Read the actual permissions from the response's `permissions` field.

## Service keys

A signed JWT passed as `serviceKey` can obtain a token without a dialog. Match its permissions and restrictions to the client. A key restricted to a package or certificate requires an Android client whose identity can be verified. A key restricted by `origins` requires a matching `Origin` header.

Send the token in `Authorization: Bearer <token>` over HTTP. In raw WebSocket and AIDL, call `authenticate` on the session. SDKs handle these steps through their transports.

## Expiration and revocation

`unauthorized` means the service rejected the token. `forbidden` means the token lacks permission for the operation. With a service key or `autoRequestToken` enabled, the SDK can renew the token and retry once if the service rejected the request before it reached the plugin. If renewal is manual, respond to the `expired` state by letting the user request a new token.

[Authentication specification (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/auth.md) · [Error codes (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/error-codes.md)
