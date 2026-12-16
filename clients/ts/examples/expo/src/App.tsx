import { StatusBar } from 'expo-status-bar';
import { useState } from 'react';
import { Platform, SafeAreaView, ScrollView, Text, View } from 'react-native';
import { Catalog } from './Catalog';
import type { Pin } from './Catalog';
import { Console } from './Console';
import { EventMonitor } from './EventMonitor';
import { DEFAULT_SETTINGS } from './hal';
import type { HalSettings } from './hal';
import { useCatalog } from './useCatalog';
import { useHalClient } from './useHalClient';
import { Badge, Button, Field, Mono, Row, Section, styles } from './ui';

const connectionTone = { connected: 'ok', connecting: 'warn', reconnecting: 'warn', disconnected: 'muted', unavailable: 'bad' } as const;
const authTone = { authenticated: 'ok', refreshing: 'warn', unauthenticated: 'muted', expired: 'bad', denied: 'bad' } as const;

export default function App() {
  const [draft, setDraft] = useState<HalSettings>(DEFAULT_SETTINGS);
  const [settings, setSettings] = useState<HalSettings>(DEFAULT_SETTINGS);
  const [pin, setPin] = useState<Pin | null>(null);
  const [errors, setErrors] = useState<string[]>([]);

  const hal = useHalClient(settings, (text) => setErrors((old) => [text, ...old].slice(0, 5)));
  // The native bridge answers describe from this app's own plugins without a token; HTTP needs one.
  const catalog = useCatalog(hal.client, hal.auth === 'authenticated', hal.connection, Platform.OS === 'android');

  const mode = Platform.OS === 'web' ? 'Web (HTTP + WebSocket)' : 'Android (native bridge)';

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: '#f3f4f6' }}>
      <ScrollView contentContainerStyle={{ padding: 12, paddingTop: Platform.OS === 'android' ? 36 : 12 }}>
        <Text style={{ fontSize: 20, fontWeight: '800', marginBottom: 8 }}>HAL Expo example</Text>

        <Section title="Settings">
          <Text style={styles.muted}>Platform: {mode}</Text>
          {Platform.OS === 'web' && (
            <Field label="HAL Service URL" value={draft.baseUrl} onChangeText={(baseUrl) => setDraft({ ...draft, baseUrl })} />
          )}
          <Field label="Permissions for the token (comma separated)" value={draft.permissions} onChangeText={(permissions) => setDraft({ ...draft, permissions })} />
          <Row>
            <Button label="Apply (new client)" onPress={() => setSettings(draft)} />
          </Row>
        </Section>

        {hal.error && (
          <Section title="HAL unavailable">
            <Badge tone="bad" text={hal.error} />
          </Section>
        )}

        <Section title="Connection and authorization">
          <Row>
            <Text>Link</Text>
            <Badge tone={connectionTone[hal.connection]} text={hal.connection} />
            <Text>Auth</Text>
            <Badge tone={authTone[hal.auth]} text={hal.auth} />
          </Row>
          <Row>
            <Button label="Connect" onPress={hal.connect} disabled={!hal.client} />
            <Button label="Disconnect" onPress={hal.disconnect} disabled={!hal.client} tone="danger" />
            <Button label="Request token" onPress={hal.requestToken} disabled={!hal.client} />
          </Row>
          {hal.token && (
            <View>
              <Mono>permissions: {hal.token.permissions.join(', ') || '-'}</Mono>
              <Mono>expires: {hal.token.expiresAt ? new Date(hal.token.expiresAt).toLocaleString() : 'never'}</Mono>
            </View>
          )}
          {errors.map((e, i) => (
            <Badge key={`${i}-${e}`} tone="bad" text={e} />
          ))}
        </Section>

        <Catalog describe={catalog.describe} error={catalog.error} pin={pin} onPin={setPin} onRefresh={() => void catalog.refresh()} />
        <Console client={hal.client} pin={pin} />
        <EventMonitor client={hal.client} />

        <Section title="Provider change log">
          {catalog.log.length === 0 && <Text style={styles.muted}>Install or remove a provider app to see changes here.</Text>}
          {catalog.log.map((l) => (
            <Mono key={l.id}>{l.time} {l.text}</Mono>
          ))}
        </Section>
      </ScrollView>
      <StatusBar style="auto" />
    </SafeAreaView>
  );
}
