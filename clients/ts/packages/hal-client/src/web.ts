import { HttpCommandTransport } from '@kduma-autoid/hal-client-transport-http';
import type { IHttpAdapter } from '@kduma-autoid/hal-client-transport-http';
import { WsConnection, WsSession, WsEventTransport } from '@kduma-autoid/hal-client-transport-ws';
import type { IWebSocketAdapterFactory } from '@kduma-autoid/hal-client-transport-ws';
import { createHttpHalClient } from './http.js';
import { createWsHalClient } from './ws.js';
import { HalClient } from './hal-client.js';
import type { HalClientOptions } from './hal-client-options.js';
import { resolveBaseUrl } from './hal-client-options.js';

/** Low-level seams of {@link createWebHalClient}, mainly for tests. */
export interface WebHalClientOverrides {
  /** HTTP adapter for token requests and commands. Default: `fetch`. */
  httpAdapter?: IHttpAdapter;
  /** WebSocket adapter factory for mixed and WebSocket-only clients. Default: the global `WebSocket`. */
  wsAdapterFactory?: IWebSocketAdapterFactory;
}

/**
 * Select a web transport. HTTP-only has no subscriptions. WebSocket-only requires connect()
 * before requestToken(), just like createWsHalClient. The default uses HTTP for token requests
 * and commands and a WebSocket for events. In that mixed mode:
 *
 * - The socket is opened lazily on the first `client.on(...)` subscription or by an explicit
 *   `client.connect()`; WebSocket trouble never blocks HTTP commands.
 * - One token serves both channels: `TokenManager` owns the policy and pushes the token to the HTTP
 *   transport and to the WebSocket session (which authenticates the socket, also after reconnects).
 *   A rejection on either channel is handled once by the same renewal logic.
 * - `client.connectionState` / `onConnectionStateChange` describe the event channel.
 */
export function createWebHalClient(options: HalClientOptions, overrides?: WebHalClientOverrides): HalClient {
  switch (options.webTransport) {
    case 'http':
      return createHttpHalClient(options, overrides?.httpAdapter);
    case 'ws':
      return createWsHalClient(options, overrides?.wsAdapterFactory);
    case undefined:
    case 'http+ws':
      break;
    default:
      throw new TypeError('webTransport must be "http", "ws" or "http+ws"');
  }

  const http = new HttpCommandTransport({
    baseUrl: resolveBaseUrl(options),
    httpAdapter: overrides?.httpAdapter,
    timeout: options.timeout,
    tokenRequestTimeout: options.tokenRequestTimeout,
    logger: options.logger,
  });
  const connection = new WsConnection({
    url: resolveBaseUrl(options, 'ws') + '/ws',
    wsAdapterFactory: overrides?.wsAdapterFactory,
    autoReconnect: options.autoReconnect,
    maxReconnectAttempts: options.maxReconnectAttempts,
    maxReconnectDelay: options.maxReconnectDelay,
    heartbeatInterval: options.heartbeatInterval,
    heartbeatTimeout: options.heartbeatTimeout,
    requestTimeout: options.timeout,
    logger: options.logger,
  });
  const session = new WsSession(connection, options.logger, { autoConnect: true });
  const events = new WsEventTransport(session, options.logger);
  return new HalClient(options)
    .useConnection(connection)
    .useAuthTransport(http)
    .useCommandTransport(http)
    .useEventTransport(events);
}

export { HalClient } from './hal-client.js';
export type { HalClientOptions } from './hal-client-options.js';
