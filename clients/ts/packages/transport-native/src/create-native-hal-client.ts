import { HalClient } from '@kduma-autoid/hal-client';
import type { HalClientOptions } from '@kduma-autoid/hal-client';
import type { NativeHalBridge } from './native-hal-bridge.js';
import { NativeSession } from './native-session.js';
import { NativeAuthTransport } from './native-auth-transport.js';
import { NativeCommandTransport } from './native-command-transport.js';
import { NativeEventTransport } from './native-event-transport.js';
import { NativeConnection } from './native-connection.js';

/**
 * Builds a {@link HalClient} on top of a native bridge: one native session per call, one JS
 * `TokenManager` (renewal policy stays in JS; the native side only gets the token pushed down).
 * Only the options that make sense without a network (`clientId`, `serviceKey`, `requestedPermissions`,
 * `tokenStore`, `logger`, `onTokenExpired`, `autoRequestToken`, `timeout`, `tokenRequestTimeout`) are used; URL/WebSocket options are ignored.
 *
 * `timeout` and `tokenRequestTimeout` are forwarded to the bridge (`commandTimeoutMs`, `tokenTimeoutMs`) and also arm
 * JS guard timers (value + 5 s grace) that reject with `HalTimeoutError` and never retry.
 *
 * `client.dispose()` removes the bridge listeners and closes the native session.
 */
export function createNativeHalClient(bridge: NativeHalBridge, options: HalClientOptions): HalClient {
  const session = new NativeSession(bridge, {
    clientId: options.clientId,
    logger: options.logger,
    commandTimeoutMs: options.timeout,
    tokenTimeoutMs: options.tokenRequestTimeout,
  });
  const auth = new NativeAuthTransport(session);
  const commands = new NativeCommandTransport(session, options.logger);
  const events = new NativeEventTransport(session, options.logger);
  const connection = new NativeConnection(session, options.logger);
  return new HalClient(options)
    .useConnection(connection)
    .useAuthTransport(auth)
    .useCommandTransport(commands)
    .useEventTransport(events);
}
