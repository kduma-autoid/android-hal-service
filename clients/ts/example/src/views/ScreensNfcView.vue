<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, watch } from 'vue';
import type { HalClient } from '@kduma-autoid/hal-client';
import { useHalClient } from '../composables/useHalClient';
import { usePluginAvailability } from '../composables/usePluginAvailability';
import { useToast } from '../composables/useToast';
import { usePageLifetime } from '../composables/usePageLifetime';
import {
  SunmiScreenClient,
  PLUGIN_ID as SCREEN_PLUGIN_ID,
  type Screen,
  type Screens,
} from '@kduma-autoid/hal-client-plugin-sunmi-screen';
import {
  SunmiNfcClient,
  PLUGIN_ID as NFC_PLUGIN_ID,
  type NfcModule,
  type NfcModules,
  type NfcAntennaLocation,
  type NfcAntennaLocationsSnapshot,
  type NfcAntennaModule,
  type NfcSnapshotAsyncRequest,
  type NfcSnapshotAsyncState,
  isCurrentNfcSnapshotRequest,
  shouldApplyNfcGetterResult,
} from '@kduma-autoid/hal-client-plugin-sunmi-nfc';

type NfcDemoClient = Pick<HalClient, 'getDescribe' | 'onConnectionStateChange'> &
  Pick<HalClient, 'execute' | 'on'>;

const { client, isConnected, connect } = useHalClient();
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

/** Connected screens, from getScreens and kept up to date by screensChanged. */
const screens = ref<Screen[]>([]);
const screensAt = ref<string | null>(null);
const loading = ref(false);
const nfcAlpha = ref(100);

async function exec(fn: () => Promise<unknown>): Promise<boolean> {
  try {
    await fn();
    return true;
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
    return false;
  }
}

/** Slider positions while dragging, until screensChanged brings the saved value. */
const brightnessDraft = ref<Record<string, number>>({});

function brightnessOf(s: Screen) {
  return brightnessDraft.value[s.sn] ?? s.settings.brightness ?? 100;
}

function applyScreens(snapshot: Screens) {
  screens.value = snapshot.screens;
  brightnessDraft.value = {};
  screensAt.value = now();
}

async function refreshScreens() {
  if (!screen.value) return;
  loading.value = true;
  try {
    applyScreens(await screen.value.getScreens());
  } catch (e) {
    toast.error(e instanceof Error ? e.message : String(e));
  } finally {
    loading.value = false;
  }
}

// screensChanged brings the new state. On failure the control goes back by hand: the bound
// value did not change, so Vue would not touch the changed DOM element.
async function setScreenEnabled(s: Screen, input: HTMLInputElement) {
  if (!(await exec(() => screen.value!.setScreenEnabled(s.sn, input.checked)))) {
    input.checked = s.settings.screenEnabled === true;
  }
}

async function setTouchEnabled(s: Screen, input: HTMLInputElement) {
  if (!(await exec(() => screen.value!.setTouchEnabled(s.sn, input.checked)))) {
    input.checked = s.settings.touchEnabled === true;
  }
}

async function setBrightness(s: Screen) {
  if (!(await exec(() => screen.value!.setBrightness(s.sn, brightnessOf(s))))) {
    delete brightnessDraft.value[s.sn];
  }
}

async function renameScreen(s: Screen) {
  const nickname = window.prompt(`Name of ${s.model ?? s.sn}`, s.nickname ?? '');
  if (nickname === null || nickname.trim() === '' || nickname === s.nickname) return;
  await exec(() => screen.value!.setNickname(s.sn, nickname.trim()));
}

function switchLabel(value: boolean | null) {
  return value === null ? 'unknown' : value ? 'on' : 'off';
}

/** SN being switched to, until modulesChanged reports the new selection. */
const nfcSwitchingTo = ref<string | null>(null);

async function switchNfcModule(row: NfcModule) {
  if (!nfcReady.value || row.selected || nfcSwitchingTo.value !== null) return;
  nfcSwitchingTo.value = row.sn;
  // The built-in reader is selected without an sn (HAL uses the device serial).
  const ok = await exec(() => nfc.value!.switchModule(row.type === 'host' ? undefined : row.sn));
  if (!ok) {
    nfcSwitchingTo.value = null;
    loadNfcModules();
    return;
  }
  // Don't stay stuck if no modulesChanged comes (e.g. no event transport).
  setTimeout(() => {
    if (nfcSwitchingTo.value === row.sn) nfcSwitchingTo.value = null;
  }, 10_000);
}

async function setNfcWatermark() {
  // On failure (e.g. unavailable while switching modules) re-read the real value.
  if (!(await exec(() => nfc.value!.setWatermarkAlpha(nfcAlpha.value)))) loadNfcModules();
}

const nfcModules = ref<NfcModule[] | null>(null);
const nfcModulesAt = ref<string | null>(null);

const page = usePageLifetime();
const screensSlot = page.slot();
const nfcModulesSlot = page.slot();

function now() {
  return new Date().toLocaleTimeString();
}

function subscribeScreenEvents() {
  const s = screen.value;
  if (!s) return;
  screensSlot
    .replace(() => s.onScreensChanged((e) => applyScreens(e)))
    .catch(() => { /* no event transport (HTTP) */ });
}

function applyNfcModules(snapshot: NfcModules) {
  const modules = snapshot.modules;
  nfcModules.value = modules;
  nfcModulesAt.value = now();
  // Other changes (e.g. the watermark) also send modulesChanged: wait for the new selection.
  const target = nfcSwitchingTo.value;
  if (target !== null && modules.some((m) => m.selected && (m.sn === target || (target === '' && m.type === 'host')))) {
    nfcSwitchingTo.value = null;
  }
  // One value shared by every module with a watermark.
  if (typeof snapshot.watermarkAlpha === 'number') nfcAlpha.value = snapshot.watermarkAlpha;
}

/** The active module has no watermark. */
const activeModuleWithoutWatermark = computed(
  () => nfcModules.value?.find((m) => m.selected)?.hasWatermark === false,
);

async function loadNfcModules() {
  const n = nfc.value;
  if (!n) return;
  try {
    applyNfcModules(await n.getModules());
  } catch {
    /* not reported by the Sunmi service yet: modulesChanged brings it */
  }
}

function subscribeNfcEvents() {
  const n = nfc.value;
  if (!n) return;
  nfcModulesSlot
    .replace(() => n.onModulesChanged((e) => applyNfcModules(e)))
    .catch(() => { /* no event transport (HTTP) */ });
}

const NFC_TYPE_LABELS: Record<string, string> = {
  host: 'Built-in',
  ext: 'External (legacy)',
  accessory: 'NFC reader',
  subScreen: 'Customer screen',
  unknown: 'Unknown',
};

function nfcLabel(m: NfcModule) {
  const kind = NFC_TYPE_LABELS[m.type ?? 'unknown'] ?? m.type;
  if (m.type !== 'subScreen') return kind;
  const s = screens.value.find((x) => x.sn === m.sn);
  return s ? `${kind} ${s.nickname ?? s.model ?? ''}`.trim() : kind;
}

// Antenna locations (getAntennaLocations / antennaLocationsChanged).
const antennaSnapshot = ref<NfcAntennaLocationsSnapshot | null>(null);
const antennaApiAvailable = ref<boolean | null>(null);
const antennaEventAvailable = ref(false);
const antennaLoading = ref(false);
const antennaError = ref<string | null>(null);
const antennaDataStale = ref(false);

let nfcGeneration = 0;
let antennaEventRevision = 0;
let unsubscribeAntenna: (() => Promise<void>) | null = null;
let removeConnectionStateListener: (() => void) | null = null;

const antennaModules = computed(() => antennaSnapshot.value?.modules ?? []);

function getLocationLabel(module: NfcAntennaModule): string {
  if (module.location) {
    return module.location.estimated ? 'Estimated natural-coordinate interpretation' : 'Device coordinates';
  }
  switch (module.locationUnavailableReason) {
    case 'external_location_unknown': return 'External reader position unknown';
    case 'reader_identity_unknown': return 'Reader identity unknown';
    case 'missing_location': return 'No location reported';
    case 'invalid_location': return 'Invalid location reported';
    case 'settings_unreadable': return 'Device settings unreadable';
    case 'display_unavailable': return 'Display unavailable';
    case 'unsupported_display_metrics': return 'Display metrics unsupported';
    default: return 'Location unavailable';
  }
}

function locationRectStyle(location: NfcAntennaLocation): Record<string, string> {
  return {
    left: `${(location.rect.x / location.displayWidthPx) * 100}%`,
    top: `${(location.rect.y / location.displayHeightPx) * 100}%`,
    width: `${(location.rect.width / location.displayWidthPx) * 100}%`,
    height: `${(location.rect.height / location.displayHeightPx) * 100}%`,
  };
}

function currentNfcState(): NfcSnapshotAsyncState {
  return {
    generation: nfcGeneration,
    eventRevision: antennaEventRevision,
    client: client.value,
    ready: isConnected.value && nfcReady.value,
    stale: antennaDataStale.value,
  };
}

async function teardownAntennaSubscription(): Promise<void> {
  if (!unsubscribeAntenna) return;
  const unsubscribe = unsubscribeAntenna;
  unsubscribeAntenna = null;
  try {
    await unsubscribe();
  } catch {
    // The socket may already be gone; local teardown is still complete.
  }
}

function stopConnectionStateListener(): void {
  removeConnectionStateListener?.();
  removeConnectionStateListener = null;
}

function watchConnectionState(c: NfcDemoClient, generation: number): void {
  stopConnectionStateListener();
  try {
    removeConnectionStateListener = c.onConnectionStateChange((event) => {
      if (generation !== nfcGeneration) return;
      if (event.state === 'reconnecting' || event.state === 'disconnected') {
        nfcGeneration++;
        antennaDataStale.value = true;
        antennaLoading.value = false;
        antennaError.value = 'Connection lost; NFC location data is stale.';
        void teardownAntennaSubscription();
      }
    });
  } catch {
    // HTTP clients do not expose connection state.
  }
}

async function refreshAntennaApi(c: NfcDemoClient, generation: number): Promise<boolean> {
  const describe = await c.getDescribe();
  if (generation !== nfcGeneration || client.value !== c || antennaDataStale.value) return false;
  const plugin = describe.plugins.find((candidate) => candidate.pluginId === NFC_PLUGIN_ID);
  const methods = plugin?.groups.flatMap((group) => group.methods) ?? [];
  const events = plugin?.groups.flatMap((group) => group.events) ?? [];
  antennaApiAvailable.value = methods.some((method) => method.name === 'sunmi.nfc.getAntennaLocations');
  antennaEventAvailable.value = events.some((event) => event.name === 'sunmi.nfc.antennaLocationsChanged');
  return antennaApiAvailable.value;
}

async function syncAntennaLocations(): Promise<void> {
  const generation = ++nfcGeneration;
  const c = client.value as unknown as NfcDemoClient | null;
  stopConnectionStateListener();
  if (c) watchConnectionState(c, generation);
  await teardownAntennaSubscription();
  if (generation !== nfcGeneration || client.value !== c || !nfcReady.value) return;

  antennaSnapshot.value = null;
  antennaApiAvailable.value = null;
  antennaEventAvailable.value = false;
  antennaError.value = null;
  antennaDataStale.value = false;
  antennaEventRevision = 0;

  if (!c || !nfcReady.value) return;
  antennaLoading.value = true;
  try {
    if (!await refreshAntennaApi(c, generation)) return;
    const operationRequest: NfcSnapshotAsyncRequest = {
      generation,
      eventRevision: antennaEventRevision,
      client: c,
    };
    if (!isCurrentNfcSnapshotRequest(operationRequest, currentNfcState())) return;
    const facade = new SunmiNfcClient(c);

    // Subscribe before querying so a callback cannot be missed during startup.
    if (antennaEventAvailable.value) {
      const unsubscribe = await facade.onAntennaLocationsChanged((snapshot) => {
        if (generation !== nfcGeneration || client.value !== c || antennaDataStale.value) return;
        antennaEventRevision++;
        antennaSnapshot.value = snapshot;
      });
      if (generation !== nfcGeneration || client.value !== c || antennaDataStale.value) {
        try {
          await unsubscribe();
        } catch {
          // The late handle belongs to a dead/replaced connection.
        }
        return;
      }
      unsubscribeAntenna = unsubscribe;
    }

    const request: NfcSnapshotAsyncRequest = {
      generation,
      eventRevision: antennaEventRevision,
      client: c,
    };
    const snapshot = await facade.getAntennaLocations();
    if (shouldApplyNfcGetterResult(request, currentNfcState())) {
      antennaSnapshot.value = snapshot;
    }
  } catch (e) {
    if (generation === nfcGeneration && client.value === c && !antennaDataStale.value) {
      antennaError.value = e instanceof Error ? e.message : String(e);
    }
  } finally {
    if (generation === nfcGeneration) antennaLoading.value = false;
  }
}

async function reconnectForFreshNfcData(): Promise<void> {
  antennaDataStale.value = true;
  await connect();
}

function resetAntennaState() {
  nfcGeneration++;
  stopConnectionStateListener();
  void teardownAntennaSubscription();
  antennaSnapshot.value = null;
  antennaApiAvailable.value = null;
  antennaError.value = null;
  antennaDataStale.value = false;
  antennaLoading.value = false;
}

function onScreenReady(ready: boolean) {
  if (ready) {
    refreshScreens();
    subscribeScreenEvents();
  } else {
    screens.value = [];
    screensAt.value = null;
    void screensSlot.clear();
  }
}

function onNfcReady(ready: boolean) {
  if (ready) {
    subscribeNfcEvents();
    loadNfcModules();
    void syncAntennaLocations();
  } else {
    resetAntennaState();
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
// A new client (reconnect) needs a fresh antenna subscription.
watch(client, () => {
  if (nfcReady.value) void syncAntennaLocations();
});

onUnmounted(() => {
  resetAntennaState();
});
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

    <div class="sub-heading">
      Customer screens <span class="muted">(getScreens / screensChanged<template v-if="screensAt">, {{ screensAt }}</template>)</span>
      <button class="btn btn-refresh btn-small" :disabled="!screenReady || loading" @click="refreshScreens">
        {{ loading ? 'Loading...' : 'Refresh' }}
      </button>
    </div>

    <div v-if="screens.length === 0" class="empty-msg">
      {{ screenReady ? 'No screens connected.' : 'Connect to load screens...' }}
    </div>
    <table v-else class="ev-table screen-table">
      <thead>
        <tr><th>screen</th><th>SN</th><th>display</th><th>touch</th><th>brightness</th></tr>
      </thead>
      <tbody>
        <tr v-for="s in screens" :key="s.sn">
          <td>
            <div>
              {{ s.nickname ?? s.model ?? '—' }}
              <button class="btn-link" :disabled="!screenReady" title="Rename" @click="renameScreen(s)">✎</button>
            </div>
            <div class="muted small">
              {{ s.model }}<template v-if="s.display.sizeInch">, {{ s.display.sizeInch }}″</template><template v-if="s.display.widthPx">, {{ s.display.widthPx }}×{{ s.display.heightPx }}</template><template v-if="s.hasNfc">, NFC</template>
            </div>
          </td>
          <td><code>{{ s.sn }}</code></td>
          <td>
            <label class="switch" :class="{ unknown: s.settings.screenEnabled === null }">
              <input
                type="checkbox"
                :checked="s.settings.screenEnabled === true"
                :disabled="!screenReady"
                @change="setScreenEnabled(s, $event.target as HTMLInputElement)"
              />
              <span class="track"><span class="thumb" /></span>
              <span class="switch-label">{{ switchLabel(s.settings.screenEnabled) }}</span>
            </label>
          </td>
          <td>
            <label class="switch" :class="{ unknown: s.settings.touchEnabled === null }">
              <input
                type="checkbox"
                :checked="s.settings.touchEnabled === true"
                :disabled="!screenReady"
                @change="setTouchEnabled(s, $event.target as HTMLInputElement)"
              />
              <span class="track"><span class="thumb" /></span>
              <span class="switch-label">{{ switchLabel(s.settings.touchEnabled) }}</span>
            </label>
          </td>
          <td class="brightness-cell">
            <div class="slider-row">
              <input
                type="range"
                min="1"
                max="100"
                :value="brightnessOf(s)"
                :disabled="!screenReady"
                @input="brightnessDraft[s.sn] = Number(($event.target as HTMLInputElement).value)"
                @change="setBrightness(s)"
              />
              <span class="slider-val">{{ brightnessOf(s) }}</span>
            </div>
          </td>
        </tr>
      </tbody>
    </table>
  </div>

  <!-- NFC -->
  <div v-if="nfcAvailable !== false" class="card">
    <h3>NFC</h3>

    <div class="sub-heading">
      Modules <span class="muted">(getModules / modulesChanged<template v-if="nfcModulesAt">, {{ nfcModulesAt }}</template>)</span>
      <button class="btn btn-refresh btn-small" :disabled="!nfcReady" @click="loadNfcModules">Refresh</button>
    </div>
    <div v-if="nfcModules === null" class="empty-msg">Waiting for the module list...</div>
    <div v-else-if="nfcModules.length === 0" class="empty-msg">No NFC modules.</div>
    <table v-else class="ev-table nfc-table">
      <thead>
        <tr><th></th><th>module</th><th>SN</th><th>watermark</th></tr>
      </thead>
      <tbody>
        <tr
          v-for="m in nfcModules"
          :key="m.sn"
          :class="{ selected: m.selected, clickable: nfcReady && !m.selected && nfcSwitchingTo === null }"
          @click="switchNfcModule(m)"
        >
          <td>
            <input
              type="radio"
              name="nfc-module"
              :checked="m.selected === true"
              :disabled="!nfcReady || nfcSwitchingTo !== null"
              @click.prevent
            />
          </td>
          <td>
            {{ nfcLabel(m) }}
            <span v-if="nfcSwitchingTo === m.sn" class="muted">switching…</span>
          </td>
          <td><code>{{ m.sn }}</code></td>
          <td>{{ m.hasWatermark ? 'yes' : 'no' }}</td>
        </tr>
      </tbody>
    </table>

    <div v-if="!activeModuleWithoutWatermark" class="nfc-row">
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

    <div class="sub-heading">
      Antenna locations <span class="muted">(getAntennaLocations / antennaLocationsChanged)</span>
    </div>
    <div v-if="nfcReady && antennaDataStale" class="banner banner-warning">
      NFC location data is stale because the WebSocket connection was lost.
      <button class="btn btn-refresh" @click="reconnectForFreshNfcData">Reconnect</button>
    </div>
    <div v-if="nfcReady && antennaApiAvailable === false" class="empty-msg">
      This HAL service predates the antenna-location API.
    </div>
    <div v-if="nfcReady && antennaError" class="banner banner-warning">{{ antennaError }}</div>
    <div v-if="antennaLoading" class="empty-msg">Loading antenna locations...</div>
    <div v-else-if="antennaSnapshot?.state === 'initializing'" class="empty-msg">
      Waiting for the NFC SDK to report its module list...
    </div>
    <div v-else-if="antennaSnapshot?.state === 'unavailable'" class="empty-msg">
      NFC location data is unavailable.
    </div>
    <div v-if="antennaModules.length" class="antenna-list">
      <div v-for="module in antennaModules" :key="module.sn" class="antenna-card">
        <div class="antenna-header">
          <strong>{{ module.sn }}</strong>
          <span v-if="module.selected" class="active-pill">ACTIVE</span>
          <code class="antenna-sn">SDK type {{ module.sdkType }} · {{ module.reader }}</code>
        </div>
        <template v-if="module.location">
          <div
            class="device-preview"
            :style="{ aspectRatio: `${module.location.displayWidthPx} / ${module.location.displayHeightPx}` }"
          >
            <div class="device-preview-label">
              Device display {{ module.location.displayWidthPx }}×{{ module.location.displayHeightPx }} px
            </div>
            <div class="antenna-rect" :style="locationRectStyle(module.location)">
              NFC antenna
            </div>
          </div>
          <div class="preview-note">
            {{ getLocationLabel(module) }} · rotation {{ module.location.rotationDegrees }}° · display {{ module.location.displayId }}
          </div>
          <code class="rect-values">
            rect: x={{ module.location.rect.x }}, y={{ module.location.rect.y }},
            width={{ module.location.rect.width }}, height={{ module.location.rect.height }} px
          </code>
        </template>
        <div v-else class="unknown-location">
          {{ getLocationLabel(module) }}
        </div>
      </div>
    </div>
    <div v-else-if="antennaSnapshot?.state === 'ready'" class="empty-msg">
      The SDK reported no NFC modules.
    </div>
    <div v-if="antennaModules.length" class="preview-note">
      Preview is scaled from full-device pixels; it is not the remote browser’s screen and does not use browser DPR.
    </div>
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


.empty-msg {
  color: #888;
  font-style: italic;
  font-size: 14px;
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
.nfc-table tr.clickable { cursor: pointer; }
.nfc-table tr.clickable:hover td { background: rgba(30, 136, 229, 0.06); }
.nfc-table { margin-bottom: 1rem; }
.screen-table .brightness-cell { width: 35%; }
.small { font-size: 12px; }
.btn-link { border: none; background: none; cursor: pointer; color: #1e88e5; padding: 0 4px; }
.btn-link:disabled { color: #bbb; cursor: default; }
.nfc-table td:first-child { width: 1.5rem; }
.ev-table tr.selected td {
  background: #ecfdf5;
}
.ev-table code {
  font-size: 11px;
}

.btn:disabled,
select:disabled,
input:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
.preview-note { color: #777; font-size: 12px; }
.antenna-list { display: grid; gap: 10px; margin-top: 8px; }
.antenna-card { border: 1px solid #e5e7eb; border-radius: 8px; padding: 12px; background: #f9fafb; }
.antenna-header { margin-bottom: 4px; }
.antenna-sn { display: block; font-size: 11px; color: #888; margin-top: 2px; }
.active-pill {
  display: inline-block; margin-left: 8px; padding: 2px 6px; border-radius: 999px;
  background: #dcfce7; color: #166534; font-size: 10px; font-weight: 700; vertical-align: 2px;
}
.device-preview {
  position: relative; width: 100%; overflow: hidden; margin-top: 10px;
  border: 2px solid #64748b; border-radius: 6px; background: linear-gradient(135deg, #f8fafc, #e2e8f0);
}
.device-preview-label { padding: 6px; color: #64748b; font-size: 10px; font-family: monospace; }
.antenna-rect {
  position: absolute; display: flex; align-items: center; justify-content: center;
  min-width: 28px; min-height: 22px; box-sizing: border-box; border: 2px solid #1e88e5;
  border-radius: 4px; background: rgba(30, 136, 229, 0.22); color: #0f4c81; font-size: 10px; text-align: center;
}
.unknown-location { margin-top: 10px; padding: 10px; border-radius: 5px; background: #fff7ed; color: #9a3412; font-size: 13px; }
.rect-values { display: block; margin-top: 4px; color: #475569; font-size: 11px; }
.banner .btn { margin-left: 8px; }
</style>
