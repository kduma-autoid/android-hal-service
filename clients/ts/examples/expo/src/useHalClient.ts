import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthState, ConnectionState, HalClient } from '@kduma-autoid/hal-client-expo';
import { createHalClient } from './hal';
import type { HalSettings } from './hal';

export interface HalConnection {
  client: HalClient | null;
  /** Set when the client could not be created (Expo Go, unsupported platform). */
  error: string | null;
  connection: ConnectionState;
  auth: AuthState;
  token: { permissions: string[]; expiresAt?: number } | null;
  connect(): Promise<void>;
  disconnect(): void;
  requestToken(): Promise<void>;
}

const message = (e: unknown) => (e instanceof Error ? e.message : String(e));

/** Owns one HAL client for the given settings and mirrors its connection and auth state into React state. */
export function useHalClient(settings: HalSettings, onError: (text: string) => void): HalConnection {
  const [client, setClient] = useState<HalClient | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [connection, setConnection] = useState<ConnectionState>('disconnected');
  const [auth, setAuth] = useState<AuthState>('unauthenticated');
  const [token, setToken] = useState<HalConnection['token']>(null);
  const onErrorRef = useRef(onError);
  onErrorRef.current = onError;

  useEffect(() => {
    let created: HalClient | null = null;
    try {
      created = createHalClient(settings);
    } catch (e) {
      setClient(null);
      setError(message(e));
      return;
    }
    setError(null);
    setClient(created);
    setConnection(created.connectionState);
    setAuth(created.authState);
    setToken(null);
    const offConnection = created.onConnectionStateChange((event) => setConnection(event.state));
    const offAuth = created.onAuthStateChange((state) => {
      setAuth(state);
      if (state !== 'authenticated') setToken(null);
    });
    return () => {
      offConnection();
      offAuth();
      created?.dispose();
    };
    // A new client per settings change.
  }, [settings.baseUrl, settings.permissions]);

  const connect = useCallback(async () => {
    try {
      await client?.connect();
    } catch (e) {
      onErrorRef.current(`connect: ${message(e)}`);
    }
  }, [client]);

  const disconnect = useCallback(() => {
    try {
      client?.disconnect(true);
    } catch (e) {
      onErrorRef.current(`disconnect: ${message(e)}`);
    }
  }, [client]);

  const requestToken = useCallback(async () => {
    if (!client) return;
    try {
      const result = await client.requestToken();
      setToken({ permissions: result.permissions, expiresAt: result.expiresAt });
    } catch (e) {
      onErrorRef.current(`requestToken: ${message(e)}`);
    }
  }, [client]);

  return { client, error, connection, auth, token, connect, disconnect, requestToken };
}
