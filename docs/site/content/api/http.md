# HTTP

The default service address is `http://localhost:8400`. Send JSON POST requests with `Content-Type: application/json`.

| Method and path | Authentication | Response |
| --- | --- | --- |
| `GET /api/health` | Public | Result of `system.ping` |
| `POST /api/token` | Optional service key | `token`, `permissions`, and expiration information |
| `GET /api/status` | Bearer token | Service and plugin status |
| `GET /api/describe` | Bearer token | Catalog visible to the token |
| `POST /api/execute` | Bearer token | Command result, with an optional `X-Hal-Provider` header |

## Execute a command

```http
POST /api/execute
Authorization: Bearer <token>
Content-Type: application/json

{"method":"system.describe","params":{}}
```

The HTTP response body contains the result directly, such as the catalog object. An error body includes `error` and `message`. For interface commands, `X-Hal-Provider` identifies the provider that handled the command.

```json
{"error":"unauthorized","message":"Missing Bearer token"}
```

Check the HTTP status before interpreting the JSON. Missing or rejected tokens return `401`. Insufficient permissions return `403`. Use a separate [WebSocket channel](/api/websocket) for events.

[Token request example](/getting-started/first-command) · [Error codes (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v__HAL_VERSION__/docs/spec/error-codes.md)
