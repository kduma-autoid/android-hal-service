import { WebPlugin } from '@capacitor/core';
import type { PluginListenerHandle } from '@capacitor/core';
import type { NativeEventName, NativeEventPayloads } from '@kduma-autoid/hal-client-transport-native';
import type { HalClientPlugin } from './definitions.js';

export const WEB_UNAVAILABLE_MESSAGE =
  'The HalClient Capacitor plugin has no web implementation. Use createCapacitorHalClient(): ' +
  'on web it returns the HTTP/WebSocket client (createWebHalClient) instead of the native bridge.';

/**
 * Capacitor requires every plugin to have a web implementation. There is nothing to bridge on web
 * (the browser talks to the HAL Service over HTTP/WebSocket), so every method rejects with a clear
 * `UNAVAILABLE` error pointing at the factory.
 */
export class HalClientWeb extends WebPlugin implements HalClientPlugin {
  private fail(): Promise<never> {
    return Promise.reject(this.unavailable(WEB_UNAVAILABLE_MESSAGE));
  }

  closeAll(): Promise<void> {
    return this.fail();
  }
  createClient(): Promise<{ clientId: string }> {
    return this.fail();
  }
  closeClient(): Promise<void> {
    return this.fail();
  }
  connect(): Promise<void> {
    return this.fail();
  }
  disconnect(): Promise<void> {
    return this.fail();
  }
  getConnectionState(): ReturnType<HalClientPlugin['getConnectionState']> {
    return this.fail();
  }
  requestToken(): ReturnType<HalClientPlugin['requestToken']> {
    return this.fail();
  }
  setToken(): Promise<void> {
    return this.fail();
  }
  execute(): ReturnType<HalClientPlugin['execute']> {
    return this.fail();
  }
  cancel(): Promise<void> {
    return this.fail();
  }
  subscribe(): Promise<void> {
    return this.fail();
  }
  unsubscribe(): Promise<void> {
    return this.fail();
  }
  authRequirement(): ReturnType<HalClientPlugin['authRequirement']> {
    return this.fail();
  }

  override addListener<E extends NativeEventName>(
    _eventName: E,
    _listener: (payload: NativeEventPayloads[E]) => void,
  ): Promise<PluginListenerHandle> {
    return this.fail();
  }
}
