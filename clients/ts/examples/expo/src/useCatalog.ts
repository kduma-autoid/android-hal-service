import { useCallback, useEffect, useRef, useState } from 'react';
import type { DescribeResponse, HalClient } from '@kduma-autoid/hal-client-expo';

export interface LogLine {
  id: number;
  time: string;
  text: string;
}

/** The set of facts the provider-change log compares between two snapshots. */
export function catalogFacts(describe: DescribeResponse | null): Map<string, string> {
  const facts = new Map<string, string>();
  for (const plugin of describe?.plugins ?? []) {
    facts.set(`plugin ${plugin.pluginId}`, `v${plugin.version}`);
  }
  for (const iface of describe?.interfaces ?? []) {
    for (const p of iface.providers) {
      const state = [p.isDefault ? 'ACTIVE' : 'standby', p.enabled ? 'enabled' : 'disabled', p.source].join(', ');
      facts.set(`${iface.interfaceId} <- ${p.pluginId}`, state);
    }
  }
  return facts;
}

/** Human readable differences between two snapshots (installing/removing a provider, switching the default). */
export function diffCatalog(before: DescribeResponse | null, after: DescribeResponse | null): string[] {
  const a = catalogFacts(before);
  const b = catalogFacts(after);
  const out: string[] = [];
  for (const [key, value] of b) {
    if (!a.has(key)) out.push(`+ ${key} (${value})`);
    else if (a.get(key) !== value) out.push(`~ ${key}: ${a.get(key)} -> ${value}`);
  }
  for (const key of a.keys()) if (!b.has(key)) out.push(`- ${key}`);
  return out;
}

const stamp = () => new Date().toLocaleTimeString();

/**
 * Loads `system.describe` (plugins, interfaces, providers incl. the active one) and keeps it fresh: it is
 * reloaded when authorization or the link changes, and whenever HAL announces `system.plugins.changed` /
 * `system.interfaces.changed` (those need a token, so nothing here ever triggers the permission dialog).
 *
 * With `withoutToken` (the Android native bridge) the catalog loads at once, without waiting for authorization:
 * the bridge answers `system.describe` from this app's own plugins when HAL is missing or no token is held
 * (`mode: 'offline'`), and merges HAL's answer in once a token is held. Over HTTP/WebSocket describe needs a
 * token, so there it loads only once authorized. Every difference between two snapshots goes to the change log,
 * which is how installing or removing a provider app shows up while the demo runs.
 */
export function useCatalog(client: HalClient | null, authenticated: boolean, link: string, withoutToken = false) {
  const [describe, setDescribe] = useState<DescribeResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [log, setLog] = useState<LogLine[]>([]);
  const last = useRef<DescribeResponse | null>(null);
  const nextId = useRef(1);

  const add = useCallback((text: string) => {
    setLog((old) => [{ id: nextId.current++, time: stamp(), text }, ...old].slice(0, 100));
  }, []);

  const refresh = useCallback(async () => {
    if (!client) return;
    try {
      const next = await client.getDescribe();
      const changes = diffCatalog(last.current, next);
      if (last.current === null) add(`catalog loaded: ${next.plugins.length} plugins, ${next.interfaces?.length ?? 0} interfaces`);
      else changes.forEach(add);
      last.current = next;
      setDescribe(next);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  }, [client, add]);

  // A different client starts from a blank catalog.
  useEffect(() => {
    last.current = null;
    setDescribe(null);
    setError(null);
  }, [client]);

  // Reload when authorization or the link changes; the native bridge needs no token for the local catalog.
  useEffect(() => {
    if (authenticated || withoutToken) void refresh();
  }, [refresh, authenticated, withoutToken, link]);

  // Provider changes announced by HAL.
  useEffect(() => {
    if (!client || !authenticated) return;
    let off: (() => Promise<void>) | null = null;
    let cancelled = false;
    client
      .on('system.*', (name) => {
        if (name === 'system.plugins.changed' || name === 'system.interfaces.changed') {
          add(`event ${name}`);
          void refresh();
        }
      })
      .then((unsubscribe) => {
        if (cancelled) void unsubscribe();
        else off = unsubscribe;
      })
      .catch((e) => add(`subscribe system.*: ${e instanceof Error ? e.message : String(e)}`));
    return () => {
      cancelled = true;
      void off?.();
    };
  }, [client, authenticated, link, refresh, add]);

  return { describe, error, log, refresh, add };
}
