# Reconnection

Track the transport connection and token validity separately. A connected client may have a revoked token, and the web client can execute HTTP commands while its event socket reconnects.

## TypeScript and web

The WebSocket SDK reconnects by default, with increasing delays of up to 30 seconds. Once the socket is back, the SDK restores authentication and active subscriptions. Use `onConnectionStateChange` to observe the connection and `onAuthStateChange` to observe the token. Call the functions they return when you finish listening.

`heartbeatInterval` defaults to 10 seconds and `heartbeatTimeout` to five seconds. Configure retries with `autoReconnect`, `maxReconnectAttempts`, and `maxReconnectDelay`.

## Android and custom clients

The Android SDK attempts to bind to the service again, open a new session, and restore its state. An app with embedded plugins can continue to serve available local routes. With a direct WebSocket connection, each new socket starts a new session. Send `authenticate` again before subscribing.

A timeout or disconnect can happen after the hardware receives a command. Before retrying an operation such as printing, check whether the device already acted on it. Events emitted while disconnected may be missed. Fetch the current state or catalog after reconnecting.
