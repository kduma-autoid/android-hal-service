import type { ReactNode } from 'react';
import { Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import type { TextInputProps } from 'react-native';

export function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <View style={styles.section}>
      <Text style={styles.title}>{title}</Text>
      {children}
    </View>
  );
}

export function Button({ label, onPress, disabled, tone }: { label: string; onPress: () => void; disabled?: boolean; tone?: 'danger' }) {
  return (
    <Pressable
      accessibilityRole="button"
      onPress={onPress}
      disabled={disabled}
      style={({ pressed }) => [
        styles.button,
        tone === 'danger' && styles.danger,
        disabled && styles.disabled,
        pressed && !disabled && styles.pressed,
      ]}
    >
      <Text style={styles.buttonText}>{label}</Text>
    </Pressable>
  );
}

export function Field(props: TextInputProps & { label: string }) {
  const { label, style, ...rest } = props;
  return (
    <View style={styles.field}>
      <Text style={styles.label}>{label}</Text>
      <TextInput autoCapitalize="none" autoCorrect={false} placeholderTextColor="#888" style={[styles.input, style]} {...rest} />
    </View>
  );
}

export function Badge({ text, tone }: { text: string; tone?: 'ok' | 'warn' | 'bad' | 'muted' }) {
  return (
    <View style={[styles.badge, tone === 'ok' && styles.ok, tone === 'warn' && styles.warn, tone === 'bad' && styles.bad]}>
      <Text style={styles.badgeText}>{text}</Text>
    </View>
  );
}

export const Row = ({ children }: { children: ReactNode }) => <View style={styles.row}>{children}</View>;

export const Mono = ({ children }: { children: ReactNode }) => <Text selectable style={styles.mono}>{children}</Text>;

export const styles = StyleSheet.create({
  section: { backgroundColor: '#fff', borderRadius: 8, padding: 12, marginBottom: 12, gap: 8, borderWidth: 1, borderColor: '#ddd' },
  title: { fontSize: 16, fontWeight: '700', color: '#111' },
  row: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, alignItems: 'center' },
  button: { backgroundColor: '#1f6feb', paddingHorizontal: 12, paddingVertical: 8, borderRadius: 6 },
  danger: { backgroundColor: '#c0392b' },
  disabled: { backgroundColor: '#9aa5b1' },
  pressed: { opacity: 0.75 },
  buttonText: { color: '#fff', fontWeight: '600' },
  field: { gap: 2 },
  label: { fontSize: 12, color: '#555' },
  input: { borderWidth: 1, borderColor: '#bbb', borderRadius: 6, paddingHorizontal: 8, paddingVertical: 6, color: '#111', backgroundColor: '#fff' },
  badge: { backgroundColor: '#6b7280', paddingHorizontal: 8, paddingVertical: 2, borderRadius: 10 },
  ok: { backgroundColor: '#1a7f37' },
  warn: { backgroundColor: '#b7791f' },
  bad: { backgroundColor: '#c0392b' },
  badgeText: { color: '#fff', fontSize: 12, fontWeight: '600' },
  mono: { fontFamily: 'monospace', fontSize: 12, color: '#111' },
  muted: { color: '#666', fontSize: 12 },
});
