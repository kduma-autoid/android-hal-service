import { Text, View } from 'react-native';
import type { DescribeResponse } from '@kduma-autoid/hal-client-expo';
import { Badge, Button, Mono, Row, Section, styles } from './ui';

export interface Pin {
  interfaceId: string;
  pluginId: string;
}

/** Plugins, interfaces and their providers; the active implementation is the interface's default provider. */
export function Catalog(props: {
  describe: DescribeResponse | null;
  error: string | null;
  pin: Pin | null;
  onPin: (pin: Pin | null) => void;
  onRefresh: () => void;
}) {
  const { describe, error, pin, onPin, onRefresh } = props;
  return (
    <Section title="Plugins and providers">
      <Row>
        <Button label="Refresh" onPress={onRefresh} />
        {pin && <Button label={`Unpin ${pin.pluginId}`} tone="danger" onPress={() => onPin(null)} />}
      </Row>
      {error && <Badge tone="bad" text={error} />}
      {!describe && !error && <Text style={styles.muted}>Not loaded yet. Request a token, or press Refresh.</Text>}
      {describe?.interfaces?.map((iface) => (
        <View key={iface.interfaceId} style={{ gap: 4 }}>
          <Mono>{iface.interfaceId} v{iface.version}</Mono>
          {iface.providers.map((p) => {
            const pinned = pin?.interfaceId === iface.interfaceId && pin.pluginId === p.pluginId;
            return (
              <Row key={p.pluginId}>
                <Mono>  {p.pluginId}</Mono>
                <Badge text={p.source} />
                {p.isDefault && <Badge tone="ok" text="active" />}
                {!p.enabled && <Badge tone="warn" text="disabled" />}
                <Button
                  label={pinned ? 'Pinned' : 'Use for next call'}
                  disabled={pinned || !p.enabled}
                  onPress={() => onPin({ interfaceId: iface.interfaceId, pluginId: p.pluginId })}
                />
              </Row>
            );
          })}
        </View>
      ))}
      {describe && (
        <View style={{ gap: 2 }}>
          <Text style={styles.label}>Plugins</Text>
          {describe.plugins.map((p) => (
            <Mono key={p.pluginId}>{p.pluginId} v{p.version} - {p.name}</Mono>
          ))}
        </View>
      )}
    </Section>
  );
}
