<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue';
import { useHalClient } from '../composables/useHalClient';
import { usePluginAvailability } from '../composables/usePluginAvailability';
import { useToast } from '../composables/useToast';
import { usePageLifetime } from '../composables/usePageLifetime';
import {
  SunmiScreenClient,
  PLUGIN_ID as SCREEN_PLUGIN_ID,
  type ScreensChangedEvent,
} from '@kduma-autoid/hal-client-plugin-sunmi-screen';
import {
  SunmiNfcClient,
  PLUGIN_ID as NFC_PLUGIN_ID,
  type NfcModule,
} from '@kduma-autoid/hal-client-plugin-sunmi-nfc';

const { client, isConnected } = useHalClient();
const toast = useToast();
const { plugins: pluginStatuses, loading: pluginLoading } = usePluginAvailability([
  { pluginId: SCREEN_PLUGIN_ID, capabilities: ['sunmi.screen'] },
  { pluginId: NFC_PLUGIN_ID, capabilities: ['sunmi.nfc'] },
]);

// Each card depends on its own plugin: an L3 has NFC but no customer screens.
const screenAvailable = computed(() => pluginStatuses.value[0]?.available ?? null);
const nfcAvailable = computed(() => pluginStatuses.value[1]?.available ?? null);
const screenReady = computed(() => isConnected.value && screenAvailable.value === true);
const nfcReady = computed(() => isConnected.value && nfcAvailable.value === true);
const noneAvailable = computed(
  () => screenAvailable.value === false && nfcAvailable.value === false,
);

const screen = computed(() =>
  client.value ? new SunmiScreenClient(client.value) : null,
);
const nfc = computed(() =>
  client.value ? new SunmiNfcClient(client.value) : null,
);

const screens = ref<Record<string, string>>({});
const loading = ref(false);
const nfcModule = ref('');
const nfcAlpha = ref(100);
const brightnessValues = ref<Record<string, number>>({});

async function exec(fn: () => Promise<unknown>) {
  try {
    await fn();
    toast.success('Success');
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
  }
}

async function refreshScreens() {
  if (!screen.value) return;
  loading.value = true;
  try {
    const res = await screen.value.getDeviceInfo();
    if (res?.info) {
      const data: Record<string, string> = {};
      for (const [k, v] of Object.entries(res.info)) {
        data[k] = String(v);
      }
      screens.value = data;
      for (const sn of Object.keys(data)) {
        if (!(sn in brightnessValues.value)) {
          brightnessValues.value[sn] = 80;
        }
      }
    }
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
  } finally {
    loading.value = false;
  }
}

function setScreenSwitch(sn: string, enabled: boolean) {
  exec(() => screen.value!.setScreenSwitch(sn, enabled));
}

function setTouchSwitch(sn: string, enabled: boolean) {
  exec(() => screen.value!.setTouchSwitch(sn, enabled));
}

function setBrightness(sn: string) {
  const val = brightnessValues.value[sn] ?? 80;
  exec(() => screen.value!.setBrightness(sn, val));
}

function setNfcModule() {
  exec(() => nfc.value!.switchModule(nfcModule.value || undefined));
}

function setNfcWatermark() {
  exec(() => nfc.value!.setWatermarkAlpha(nfcAlpha.value));
}

const screenEntries = computed(() => Object.entries(screens.value));

// Events: sunmi.screen.screensChanged (parameter acks/changes) and sunmi.nfc.modulesChanged.
interface ScreenEventEntry extends ScreensChangedEvent {
  at: string;
  id: number;
}
const MAX_SCREEN_EVENTS = 50;
const screenEvents = ref<ScreenEventEntry[]>([]);
const nfcModules = ref<NfcModule[] | null>(null);
const nfcModulesAt = ref<string | null>(null);
let eventSeq = 0;

const page = usePageLifetime();
const screenEventsSlot = page.slot();
const nfcModulesSlot = page.slot();

function now() {
  return new Date().toLocaleTimeString();
}

function subscribeScreenEvents() {
  const s = screen.value;
  if (!s) return;
  screenEventsSlot
    .replace(() =>
      s.onScreensChanged((e) => {
        screenEvents.value = [
          { ...e, at: now(), id: ++eventSeq },
          ...screenEvents.value,
        ].slice(0, MAX_SCREEN_EVENTS);
      }),
    )
    .catch(() => { /* no event transport (HTTP) */ });
}

function applyNfcModules(modules: NfcModule[]) {
  nfcModules.value = modules;
  nfcModulesAt.value = now();
  const selected = modules.find((m) => m.selected);
  if (selected) nfcModule.value = selected.type === 'host' ? '' : selected.sn;
  // All modules report the same global watermark; show it on the slider.
  const alpha = selected?.watermarkAlpha ?? modules[0]?.watermarkAlpha;
  if (typeof alpha === 'number') nfcAlpha.value = alpha;
}

/**
 * Reads the module list straight away. Older HAL services have no getModules (they
 * answer unsupported_method), and the list arrives with the first modulesChanged instead.
 */
async function loadNfcModules() {
  const n = nfc.value;
  if (!n) return;
  try {
    applyNfcModules((await n.getModules()).modules);
  } catch {
    /* not reported yet, or an older HAL service: wait for modulesChanged */
  }
}

function subscribeNfcEvents() {
  const n = nfc.value;
  if (!n) return;
  nfcModulesSlot
    .replace(() => n.onModulesChanged((e) => applyNfcModules(e.modules)))
    .catch(() => { /* no event transport (HTTP) */ });
}

function clearScreenEvents() {
  screenEvents.value = [];
}

const NFC_TYPE_LABELS: Record<string, string> = {
  host: 'Built-in',
  ext: 'External (legacy)',
  accessory: 'NFC reader',
  subScreen: 'Customer screen',
  unknown: 'Unknown',
};

/**
 * Options for switchModule. "" (no sn) selects the built-in reader. Until the first
 * modulesChanged event the module list is unknown, so fall back to the detected screens.
 */
const nfcModuleOptions = computed(() => {
  const modules = nfcModules.value;
  if (!modules || modules.length === 0) {
    return [
      { value: '', label: 'Built-in' },
      ...screenEntries.value.map(([sn, model]) => ({ value: sn, label: `${model} (${sn})` })),
    ];
  }
  const options = modules
    .filter((m) => m.type !== 'host')
    .map((m) => {
      const model = m.type === 'subScreen' ? screens.value[m.sn] : undefined;
      // Older HAL services send only `sn`.
      if (!m.type) return { value: m.sn, label: m.sn };
      const kind = NFC_TYPE_LABELS[m.type] ?? m.type;
      return { value: m.sn, label: `${kind}${model ? ` ${model}` : ''} (${m.sn})` };
    });
  const host = modules.find((m) => m.type === 'host');
  return [{ value: '', label: host ? `Built-in (${host.sn})` : 'Built-in' }, ...options];
});

function formatEventValue(e: ScreensChangedEvent) {
  return e.str ? `${e.value} "${e.str}"` : String(e.value);
}

function onScreenReady(ready: boolean) {
  if (ready) {
    refreshScreens();
    subscribeScreenEvents();
  } else {
    screens.value = {};
    void screenEventsSlot.clear();
  }
}

function onNfcReady(ready: boolean) {
  if (ready) {
    subscribeNfcEvents();
    loadNfcModules();
  } else {
    nfcModules.value = null;
    nfcModulesAt.value = null;
    void nfcModulesSlot.clear();
  }
}

onMounted(() => {
  if (screenReady.value) onScreenReady(true);
  if (nfcReady.value) onNfcReady(true);
});

watch(screenReady, onScreenReady);
watch(nfcReady, onNfcReady);
</script>

<template>
  <h2>Screens & NFC</h2>

  <div v-if="!isConnected" class="banner banner-info">
    Not connected.
    <router-link to="/settings">Go to Settings</router-link>
    to configure and connect.
  </div>
  <div v-else-if="pluginLoading" class="banner banner-info">
    Checking plugin availability...
  </div>
  <div v-else-if="noneAvailable" class="banner banner-warning">
    Neither <code>{{ SCREEN_PLUGIN_ID }}</code> nor <code>{{ NFC_PLUGIN_ID }}</code> is available on
    the connected service.
    <router-link to="/">Go to Dashboard</router-link> to see available plugins.
  </div>
  <div v-else-if="screenAvailable === false" class="banner banner-info">
    This device has no customer-screen support (<code>{{ SCREEN_PLUGIN_ID }}</code> is not
    available) — only NFC is shown.
  </div>
  <div v-else-if="nfcAvailable === false" class="banner banner-info">
    <code>{{ NFC_PLUGIN_ID }}</code> is not available on the connected service — only screens are shown.
  </div>

  <!-- Screens -->
  <div v-if="screenAvailable !== false" class="card">
    <h3>Screens</h3>
    <div class="refresh-row">
      <button class="btn btn-refresh" :disabled="!screenReady || loading" @click="refreshScreens">
        {{ loading ? 'Loading...' : 'Refresh' }}
      </button>
    </div>

    <div v-if="screenEntries.length === 0" class="empty-msg">
      {{ screenReady ? 'No screens detected.' : 'Connect to load screens...' }}
    </div>

    <div v-for="[sn, model] in screenEntries" :key="sn" class="screen-card">
      <div class="screen-header">
        <strong>{{ model }}</strong>
        <code class="sn">{{ sn }}</code>
      </div>

      <div class="control-row">
        <span class="control-label">Screen</span>
        <div class="toggle-row">
          <button class="btn btn-on" :disabled="!screenReady" @click="setScreenSwitch(sn, true)">Enable</button>
          <button class="btn btn-off" :disabled="!screenReady" @click="setScreenSwitch(sn, false)">Disable</button>
        </div>
      </div>

      <div class="control-row">
        <span class="control-label">Touch</span>
        <div class="toggle-row">
          <button class="btn btn-on" :disabled="!screenReady" @click="setTouchSwitch(sn, true)">Enable</button>
          <button class="btn btn-off" :disabled="!screenReady" @click="setTouchSwitch(sn, false)">Disable</button>
        </div>
      </div>

      <div class="control-row">
        <span class="control-label">Brightness</span>
        <div class="slider-row">
          <input
            type="range"
            min="0"
            max="100"
            v-model.number="brightnessValues[sn]"
            :disabled="!screenReady"
          />
          <span class="slider-val">{{ brightnessValues[sn] ?? 80 }}</span>
          <button class="btn btn-set" :disabled="!screenReady" @click="setBrightness(sn)">Set</button>
        </div>
      </div>
    </div>
  </div>

  <!-- NFC -->
  <div v-if="nfcAvailable !== false" class="card">
    <h3>NFC</h3>

    <div class="nfc-row">
      <label class="control-label">NFC module</label>
      <select v-model="nfcModule" :disabled="!nfcReady">
        <option v-for="o in nfcModuleOptions" :key="o.value" :value="o.value">
          {{ o.label }}
        </option>
      </select>
      <button class="btn btn-set" :disabled="!nfcReady" @click="setNfcModule">Set</button>
    </div>

    <div class="nfc-row">
      <label class="control-label">Watermark</label>
      <div class="slider-row">
        <input
          type="range"
          min="0"
          max="100"
          v-model.number="nfcAlpha"
          :disabled="!nfcReady"
        />
        <span class="slider-val">{{ nfcAlpha }}</span>
        <button class="btn btn-set" :disabled="!nfcReady" @click="setNfcWatermark">Set</button>
      </div>
    </div>

    <div class="sub-heading">
      Modules <span class="muted">(getModules / modulesChanged<template v-if="nfcModulesAt">, {{ nfcModulesAt }}</template>)</span>
      <button class="btn btn-refresh btn-small" :disabled="!nfcReady" @click="loadNfcModules">Refresh</button>
    </div>
    <div v-if="nfcModules === null" class="empty-msg">
      Module list not available yet. Older HAL services send it only with modulesChanged
      (switch the NFC module to get one).
    </div>
    <div v-else-if="nfcModules.length === 0" class="empty-msg">Event reported no modules.</div>
    <table v-else class="ev-table">
      <thead>
        <tr><th>SN</th><th>type</th><th>selected</th><th>watermark</th></tr>
      </thead>
      <tbody>
        <tr v-for="m in nfcModules" :key="m.sn" :class="{ selected: m.selected }">
          <td><code>{{ m.sn }}</code></td>
          <td><span class="pill">{{ m.type ?? '—' }}</span></td>
          <td>{{ m.selected === undefined ? '—' : m.selected ? 'yes' : 'no' }}</td>
          <td class="mono">{{ m.watermarkAlpha ?? '—' }}</td>
        </tr>
      </tbody>
    </table>
  </div>

  <!-- Screen events -->
  <div v-if="screenAvailable !== false" class="card">
    <h3>Screen events</h3>
    <div class="refresh-row ev-head">
      <span class="muted">sunmi.screen.screensChanged — acks of set calls and changes made by the Sunmi service</span>
      <button class="btn btn-refresh" :disabled="screenEvents.length === 0" @click="clearScreenEvents">Clear</button>
    </div>
    <div v-if="screenEvents.length === 0" class="empty-msg">
      No events yet. Toggle screen/touch or set brightness above.
    </div>
    <table v-else class="ev-table">
      <thead>
        <tr><th>time</th><th>SN</th><th>type</th><th>key</th><th>parameter</th><th>value</th></tr>
      </thead>
      <tbody>
        <tr v-for="e in screenEvents" :key="e.id">
          <td class="mono">{{ e.at }}</td>
          <td><code>{{ e.sn }}</code></td>
          <td><span class="pill">{{ e.type }}</span></td>
          <td class="mono">{{ e.key }}</td>
          <td><strong>{{ e.parameter }}</strong></td>
          <td class="mono">{{ formatEventValue(e) }}</td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style scoped>
h2 { margin-top: 0; }
h3 { margin: 0 0 12px; font-size: 14px; color: #444; text-transform: uppercase; letter-spacing: 1px; }

.card {
  border: 1px solid #ddd;
  border-radius: 8px;
  padding: 16px;
  margin-bottom: 16px;
  background: #fff;
}

.refresh-row {
  margin-bottom: 12px;
}

.empty-msg {
  color: #888;
  font-style: italic;
  font-size: 14px;
}

.screen-card {
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 14px;
  margin-bottom: 10px;
  background: #f9fafb;
}
.screen-card:last-child {
  margin-bottom: 0;
}

.screen-header {
  margin-bottom: 10px;
}
.screen-header strong {
  font-size: 15px;
}
.sn {
  display: block;
  font-size: 11px;
  color: #888;
  margin-top: 2px;
}

.control-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.control-row:last-child {
  margin-bottom: 0;
}

.control-label {
  width: 80px;
  font-size: 12px;
  color: #888;
  flex-shrink: 0;
}

.toggle-row {
  display: flex;
  gap: 6px;
  flex: 1;
}
.toggle-row .btn {
  flex: 1;
}

.slider-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
}
.slider-row input[type="range"] {
  flex: 1;
  accent-color: #1e88e5;
}
.slider-val {
  font-family: monospace;
  font-size: 14px;
  width: 32px;
  text-align: right;
}

.nfc-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.nfc-row:last-child {
  margin-bottom: 0;
}
.nfc-row select {
  flex: 1;
  padding: 6px 8px;
  border: 1px solid #ccc;
  border-radius: 6px;
  font-size: 13px;
}

.btn {
  padding: 6px 14px;
  border: none;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  color: #fff;
}
.btn-on { background: #22c55e; }
.btn-on:hover { background: #16a34a; }
.btn-off { background: #ef4444; }
.btn-off:hover { background: #dc2626; }
.btn-set { background: #1e88e5; }
.btn-set:hover { background: #1976d2; }
.btn-refresh { background: #6366f1; }
.btn-refresh:hover { background: #4f46e5; }

.banner {
  padding: 12px 16px;
  border-radius: 6px;
  font-size: 14px;
  margin-bottom: 16px;
}
.banner a { color: #0066cc; }
.banner code { font-size: 12px; background: rgba(0,0,0,0.06); padding: 1px 4px; border-radius: 3px; }
.banner-info {
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e40af;
}
.banner-warning {
  background: #fffbeb;
  border: 1px solid #fde68a;
  color: #92400e;
}

.btn-small {
  padding: 2px 10px;
  font-size: 11px;
  margin-left: 8px;
}
.sub-heading {
  margin: 16px 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: #444;
}
.muted {
  color: #888;
  font-size: 12px;
  font-weight: normal;
}
.ev-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.ev-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.ev-table th {
  text-align: left;
  font-size: 11px;
  color: #888;
  font-weight: 600;
  padding: 4px 6px;
  border-bottom: 1px solid #e5e7eb;
}
.ev-table td {
  padding: 5px 6px;
  border-bottom: 1px solid #f1f1f1;
}
.ev-table tr.selected td {
  background: #ecfdf5;
}
.ev-table code {
  font-size: 11px;
}
.mono {
  font-family: monospace;
}
.pill {
  display: inline-block;
  padding: 1px 6px;
  border-radius: 10px;
  background: #eef2ff;
  color: #3730a3;
  font-size: 11px;
  font-family: monospace;
}

.btn:disabled,
select:disabled,
input:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
</style>
