import { useEffect, useRef, useState } from 'react';
import type { HalClient } from '@kduma-autoid/hal-client-expo';
import { Button, Field, Mono, Row, Section } from './ui';

interface Entry {
  id: number;
  time: string;
  text: string;
}

/** Subscribes to an event pattern (`name`, `prefix.*`, `*`, optionally `@source`) and lists what arrives. */
export function EventMonitor({ client }: { client: HalClient | null }) {
  const [pattern, setPattern] = useState('*');
  const [active, setActive] = useState<string | null>(null);
  const [entries, setEntries] = useState<Entry[]>([]);
  const [error, setError] = useState<string | null>(null);
  const off = useRef<(() => Promise<void>) | null>(null);
  const nextId = useRef(1);

  const stop = async () => {
    const unsubscribe = off.current;
    off.current = null;
    setActive(null);
    await unsubscribe?.();
  };

  const start = async () => {
    if (!client) return;
    await stop();
    setError(null);
    try {
      off.current = await client.on(pattern, (name, data, meta) => {
        const text = `${name}${meta?.source ? ` @${meta.source}` : ''} ${JSON.stringify(data)}`;
        setEntries((old) => [{ id: nextId.current++, time: new Date().toLocaleTimeString(), text }, ...old].slice(0, 50));
      });
      setActive(pattern);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  // The client is replaced when settings change; its subscriptions die with it.
  useEffect(() => {
    return () => {
      void stop();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [client]);

  return (
    <Section title="Event monitor">
      <Field label="Pattern" value={pattern} onChangeText={setPattern} />
      <Row>
        <Button label="Subscribe" onPress={start} disabled={!client} />
        <Button label="Unsubscribe" onPress={() => void stop()} disabled={!active} tone="danger" />
        <Button label="Clear" onPress={() => setEntries([])} />
      </Row>
      {active && <Mono>subscribed: {active}</Mono>}
      {error && <Mono>{error}</Mono>}
      {entries.map((e) => (
        <Mono key={e.id}>{e.time} {e.text}</Mono>
      ))}
    </Section>
  );
}
