import { WsConnection, WsSession, WsCommandTransport, WsEventTransport } from '@kduma-autoid/hal-client-transport-ws';
import type { IWebSocketAdapterFactory } from '@kduma-autoid/hal-client-transport-ws';
import { HalClient } from './hal-client.js';
import type { HalClientOptions } from './hal-client-options.js';
import { resolveBaseUrl } from './hal-client-options.js';

export function createWsHalClient(options: HalClientOptions, wsAdapterFactory?: IWebSocketAdapterFactory): HalClient {
  const wsUrl = resolveBaseUrl(options, 'ws') + '/ws';
  const connection = new WsConnection({
    url: wsUrl,
    autoReconnect: options.autoReconnect,
    maxReconnectAttempts: options.maxReconnectAttempts,
    maxReconnectDelay: options.maxReconnectDelay,
    heartbeatInterval: options.heartbeatInterval,
    heartbeatTimeout: options.heartbeatTimeout,
    requestTimeout: options.timeout,
    wsAdapterFactory,
    logger: options.logger,
  });
  // One session authenticates the socket for both transports.
  const session = new WsSession(connection, options.logger, { tokenRequestTimeout: options.tokenRequestTimeout });
  const cmdTransport = new WsCommandTransport(session, options.logger, {
    tokenRequestTimeout: options.tokenRequestTimeout,
  });
  // Bare connection: subscriptions rely on the command transport's authentication (as before), and
  // auth failures are reported once, through the command transport.
  const evtTransport = new WsEventTransport(connection, options.logger);
  return new HalClient(options)
    .useConnection(connection)
    .useAuthTransport(cmdTransport)
    .useCommandTransport(cmdTransport)
    .useEventTransport(evtTransport);
}

export { HalClient } from './hal-client.js';
export type { HalClientOptions } from './hal-client-options.js';
