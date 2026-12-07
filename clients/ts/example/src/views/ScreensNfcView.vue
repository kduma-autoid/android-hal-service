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
  type NfcModules,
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

/** Current state per screen SN, from getSettings and kept up to date by screensChanged. */
interface ScreenState {
  screenEnabled: boolean | null;
  touchEnabled: boolean | null;
  brightness: number;
}
const screenStates = ref<Record<string, ScreenState>>({});

function stateOf(sn: string): ScreenState {
  if (!screenStates.value[sn]) {
    screenStates.value[sn] = { screenEnabled: null, touchEnabled: null, brightness: 80 };
  }
  return screenStates.value[sn];
}

async function exec(fn: () => Promise<unknown>): Promise<boolean> {
  try {
    await fn();
    return true;
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
    return false;
  }
}

/** Older HAL services have no getSettings: the switches then show "unknown" until an event arrives. */
async function loadScreenSettings() {
  if (!screen.value) return;
  try {
    const res = await screen.value.getSettings();
    for (const [sn, st] of Object.entries(res.settings ?? {})) {
      const state = stateOf(sn);
      state.screenEnabled = st.screenEnabled;
      state.touchEnabled = st.touchEnabled;
      if (typeof st.brightness === 'number') state.brightness = st.brightness;
    }
  } catch {
    /* older HAL service */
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
        stateOf(k);
      }
      screens.value = data;
    }
    await loadScreenSettings();
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
  } finally {
    loading.value = false;
  }
}

/** Applies a screen's own report (ack of a set call or a change the Sunmi service made). */
function applyScreenEvent(e: ScreensChangedEvent) {
  if (e.type !== 'option') return;
  const state = stateOf(e.sn);
  if (e.parameter === 'brightness') state.brightness = e.value;
  else if (e.parameter === 'screenSwitch') state.screenEnabled = e.value !== 0;
  else if (e.parameter === 'touchSwitch') state.touchEnabled = e.value !== 0;
}

// On failure the switch goes back. The checkbox is reset by hand: restoring the previous value
// leaves the bound :checked unchanged, so Vue would not touch the toggled DOM element.
async function setScreenSwitch(sn: string, input: HTMLInputElement) {
  const state = stateOf(sn);
  const previous = state.screenEnabled;
  state.screenEnabled = input.checked;
  if (!(await exec(() => screen.value!.setScreenSwitch(sn, input.checked)))) {
    state.screenEnabled = previous;
    input.checked = previous === true;
  }
}

async function setTouchSwitch(sn: string, input: HTMLInputElement) {
  const state = stateOf(sn);
  const previous = state.touchEnabled;
  state.touchEnabled = input.checked;
  if (!(await exec(() => screen.value!.setTouchSwitch(sn, input.checked)))) {
    state.touchEnabled = previous;
    input.checked = previous === true;
  }
}

function setBrightness(sn: string) {
  exec(() => screen.value!.setBrightness(sn, stateOf(sn).brightness));
}

function switchLabel(value: boolean | null) {
  return value === null ? 'unknown' : value ? 'on' : 'off';
}

function setNfcModule() {
  exec(() => nfc.value!.switchModule(nfcModule.value || undefined));
}

async function setNfcWatermark() {
  // On failure (e.g. unavailable while switching modules) re-read the real value.
  if (!(await exec(() => nfc.value!.setWatermarkAlpha(nfcAlpha.value)))) loadNfcModules();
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
        applyScreenEvent(e);
        screenEvents.value = [
          { ...e, at: now(), id: ++eventSeq },
          ...screenEvents.value,
        ].slice(0, MAX_SCREEN_EVENTS);
      }),
    )
    .catch(() => { /* no event transport (HTTP) */ });
}

function applyNfcModules(snapshot: NfcModules) {
  const modules = snapshot.modules;
  nfcModules.value = modules;
  nfcModulesAt.value = now();
  const selected = modules.find((m) => m.selected);
  if (selected) nfcModule.value = selected.type === 'host' ? '' : selected.sn;
  // One value shared by every module with a watermark.
  if (typeof snapshot.watermarkAlpha === 'number') nfcAlpha.value = snapshot.watermarkAlpha;
}

/** The active module has no watermark: a new value is saved and applied after switching. */
const activeModuleWithoutWatermark = computed(
  () => nfcModules.value?.find((m) => m.selected)?.hasWatermark === false,
);

/**
 * Reads the module list straight away. Older HAL services have no getModules (they
 * answer unsupported_method), and the list arrives with the first modulesChanged instead.
 */
async function loadNfcModules() {
  const n = nfc.value;
  if (!n) return;
  try {
    applyNfcModules(await n.getModules());
  } catch {
    /* not reported yet, or an older HAL service: wait for modulesChanged */
  }
}

function subscribeNfcEvents() {
  const n = nfc.value;
  if (!n) return;
  nfcModulesSlot
    .replace(() => n.onModulesChanged((e) => applyNfcModules(e)))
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
        <label class="switch" :class="{ unknown: stateOf(sn).screenEnabled === null }">
          <input
            type="checkbox"
            :checked="stateOf(sn).screenEnabled === true"
            :disabled="!screenReady"
            @change="setScreenSwitch(sn, $event.target as HTMLInputElement)"
          />
          <span class="track"><span class="thumb" /></span>
          <span class="switch-label">{{ switchLabel(stateOf(sn).screenEnabled) }}</span>
        </label>
      </div>

      <div class="control-row">
        <span class="control-label">Touch</span>
        <label class="switch" :class="{ unknown: stateOf(sn).touchEnabled === null }">
          <input
            type="checkbox"
            :checked="stateOf(sn).touchEnabled === true"
            :disabled="!screenReady"
            @change="setTouchSwitch(sn, $event.target as HTMLInputElement)"
          />
          <span class="track"><span class="thumb" /></span>
          <span class="switch-label">{{ switchLabel(stateOf(sn).touchEnabled) }}</span>
        </label>
      </div>

      <div class="control-row">
        <span class="control-label">Brightness</span>
        <div class="slider-row">
          <input
            type="range"
            min="0"
            max="100"
            v-model.number="stateOf(sn).brightness"
            :disabled="!screenReady"
            @change="setBrightness(sn)"
          />
          <span class="slider-val">{{ stateOf(sn).brightness }}</span>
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
          @change="setNfcWatermark"
        />
        <span class="slider-val">{{ nfcAlpha }}</span>
      </div>
    </div>
    <div v-if="activeModuleWithoutWatermark" class="hint">
      The active module has no watermark. A new value is saved and shown after switching to a
      module that has one.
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
          <td>{{ m.hasWatermark === undefined ? '—' : m.hasWatermark ? 'yes' : 'no' }}</td>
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

.switch {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  user-select: none;
}
.switch input {
  position: absolute;
  opacity: 0;
  width: 0;
  height: 0;
}
.switch .track {
  position: relative;
  width: 40px;
  height: 22px;
  border-radius: 11px;
  background: #cbd5e1;
  transition: background 0.15s;
}
.switch .thumb {
  position: absolute;
  top: 3px;
  left: 3px;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.2);
  transition: transform 0.15s;
}
.switch input:checked + .track {
  background: #22c55e;
}
.switch input:checked + .track .thumb {
  transform: translateX(18px);
}
.switch input:focus-visible + .track {
  outline: 2px solid #1e88e5;
  outline-offset: 2px;
}
.switch input:disabled + .track {
  opacity: 0.45;
  cursor: not-allowed;
}
.switch.unknown .track {
  background: repeating-linear-gradient(45deg, #e2e8f0, #e2e8f0 4px, #cbd5e1 4px, #cbd5e1 8px);
}
.switch-label {
  font-size: 12px;
  color: #666;
  min-width: 52px;
}
.hint {
  font-size: 12px;
  color: #92400e;
  margin: -4px 0 10px 90px;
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
