import { useState } from 'react';
import { Text } from 'react-native';
import { methodForProvider } from '@kduma-autoid/hal-client-expo';
import type { CommandMeta, HalClient } from '@kduma-autoid/hal-client-expo';
import type { Pin } from './Catalog';
import { Button, Field, Mono, Row, Section, styles } from './ui';

/** Free-form JSON command console. `method@provider` pins a provider; the catalog's "Use for next call" does it for you. */
export function Console({ client, pin }: { client: HalClient | null; pin: Pin | null }) {
  const [method, setMethod] = useState('system.ping');
  const [params, setParams] = useState('');
  const [output, setOutput] = useState('');
  const [meta, setMeta] = useState<CommandMeta | null>(null);
  const [busy, setBusy] = useState(false);

  const effective = pin && !method.includes('@') ? methodForProvider(method, pin.pluginId) : method;

  const run = async () => {
    if (!client) return;
    let parsed: unknown;
    try {
      parsed = params.trim() === '' ? undefined : JSON.parse(params);
    } catch (e) {
      setOutput(`Invalid JSON parameters: ${e instanceof Error ? e.message : String(e)}`);
      return;
    }
    setBusy(true);
    setMeta(null);
    try {
      const result = await client.execute(effective, parsed, { onMeta: setMeta });
      setOutput(JSON.stringify(result ?? null, null, 2));
    } catch (e) {
      const code = (e as { code?: string }).code;
      setOutput(`${code ? `[${code}] ` : ''}${e instanceof Error ? e.message : String(e)}`);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Section title="Command console">
      <Field label="Method (optionally method@provider)" value={method} onChangeText={setMethod} />
      <Field
        label="Parameters (JSON, optional)"
        value={params}
        onChangeText={setParams}
        multiline
        placeholder='{"text": "hello"}'
        style={{ minHeight: 60, fontFamily: 'monospace' }}
      />
      <Text style={styles.muted}>Sends: {effective}</Text>
      <Row>
        <Button label={busy ? 'Running...' : 'Execute'} onPress={run} disabled={!client || busy} />
      </Row>
      {meta && <Mono>provider={meta.provider ?? '-'} source={meta.sourceId ?? '-'} local={String(meta.local ?? '-')}</Mono>}
      {output !== '' && <Mono>{output}</Mono>}
    </Section>
  );
}
