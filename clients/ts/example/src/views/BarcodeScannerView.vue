<script setup lang="ts">
import { ref, shallowRef, computed, watch } from 'vue';
import { useHalClient } from '../composables/useHalClient';
import { usePageLifetime } from '../composables/usePageLifetime';
import { useToast } from '../composables/useToast';
import { SunmiBarcodeScannerClient } from '@kduma-autoid/hal-client-plugin-sunmi-barcode-scanner-facade';
import type { HalClient } from '@kduma-autoid/hal-client';
import type { InterfaceProvider, ScanResult } from '@kduma-autoid/hal-client-common';
import { bindBackend, enabledBackends, serialized } from '../composables/backendBinding';
import { ACTIVE_SCANNER_STATES, scannerFeatures } from '../composables/scannerFeatures';

const { client, isConnected } = useHalClient();
// Subscriptions that resolve after the page is gone are released instead of kept.
const page = usePageLifetime();
const toast = useToast();

const MAX_SCANS = 50;

interface LoggedScan extends ScanResult {
  at: Date;
}

// The facade resolves the `barcodeScanner` interface and subscribes to
// `barcodeScanner.onScan@<backend>` — the
// event source filter — so this view only ever shows barcodes from the bound scanner, even when
// several scanners (built-in / camera / external) are providing the interface at once.
const scanner = shallowRef<SunmiBarcodeScannerClient | null>(null);
const backends = ref<InterfaceProvider[]>([]);
const selectedBackend = ref<string>('');
const detecting = ref(false);
const scans = ref<LoggedScan[]>([]);
// Subscribing can fail on its own (HTTP has no event channel, and the permission gate can refuse)
// while the scanner itself resolved fine — kept apart so the view does not claim there is no backend.
const scanError = ref('');
const bindError = ref('');

const scanSubscription = page.slot();
const stateSubscription = page.slot();
const changesSubscription = page.slot();

// What our own trigger and stop did, which is all most scanners tell. A USB scanner publishes its state,
// which also covers a single scan that ended by itself; where it arrives, it wins.
const requested = ref(false);
const reported = ref<boolean | null>(null);
const scanning = computed(() => reported.value ?? requested.value);

const usable = computed(() => enabledBackends(backends.value));

function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

async function unbind() {
  await Promise.all([scanSubscription.clear(), stateSubscription.clear()]);
  scanner.value = null;
  selectedBackend.value = '';
  requested.value = false;
  reported.value = null;
}

function logScan(scan: ScanResult) {
  scans.value = [{ ...scan, at: new Date() }, ...scans.value].slice(0, MAX_SCANS);
}

// Two `system.interfaces.changed` in a row would otherwise run bind() concurrently and leave two
// onScan subscriptions, one of which nothing ever unsubscribes.
const bind = serialized((pluginId?: string) => bindOnce(pluginId));

async function bindOnce(pluginId?: string) {
  if (!page.isAlive()) return;
  const c = client.value;
  if (!c || !isConnected.value) {
    await unbind();
    backends.value = [];
    return;
  }
  detecting.value = true;
  try {
    const bound = await resolveBackend(c, pluginId);
    await subscribe(c, bound);
  } catch (e) {
    // Nothing bindable. The template tells "no provider at all" apart from "all disabled" and from
    // a failure while enabled providers exist — only the first is "no backend".
    await unbind();
    bindError.value = errorMessage(e);
  } finally {
    detecting.value = false;
  }
}

async function resolveBackend(c: HalClient, pluginId?: string): Promise<SunmiBarcodeScannerClient> {
  backends.value = await SunmiBarcodeScannerClient.listBackends(c);
  const { bound, pinFailed } = await bindBackend(
    pluginId,
    (id) => SunmiBarcodeScannerClient.forBackend(c, id),
    () => SunmiBarcodeScannerClient.create(c),
  );
  scanner.value = bound;
  selectedBackend.value = bound.backend;
  bindError.value = '';
  requested.value = false;
  if (pinFailed) toast.info(`${pinFailed} is not available — using ${bound.backend}`);
  return bound;
}

// Subscribing is a separate failure from binding: on the HTTP transport there is no event channel at
// all, and the scanner still triggers without one.
async function subscribe(c: HalClient, bound: SunmiBarcodeScannerClient) {
  scanError.value = await scanSubscription.replace(() => bound.onScan(logScan)).then(() => '', errorMessage);

  await stateSubscription.clear();
  reported.value = null;
  // USB scanners (SS2222, Newland CEM200, NS021) publish their state; the descriptor says which do.
  const stateEvent = (await scannerFeatures(c, bound.backend).catch(() => null))?.stateEvent;
  if (!stateEvent) return;
  await stateSubscription
    .replace(() =>
      c.on<{ state: string }>(stateEvent, (_name, { state }) => {
        reported.value = ACTIVE_SCANNER_STATES.includes(state);
      }),
    )
    .catch(() => {
      /* falls back to what was requested */
    });
}

watch(
  isConnected,
  async (isConn) => {
    if (!isConn) {
      await Promise.all([unbind(), changesSubscription.clear()]);
      backends.value = [];
      return;
    }
    await bind();
    const c = client.value;
    if (!c) return;
    // Hot-plug / interface reorder: re-resolve, keeping the user's pinned backend if it survives.
    await changesSubscription.replace(() =>
      SunmiBarcodeScannerClient.onChanged(c, () => {
        bind(selectedBackend.value || undefined);
      }),
    );
  },
  { immediate: true },
);

function onBackendChange(e: Event) {
  bind((e.target as HTMLSelectElement).value);
}

const isReady = computed(() => isConnected.value && scanner.value !== null);
const subscription = computed(() =>
  selectedBackend.value ? `barcodeScanner.onScan@${selectedBackend.value}` : 'barcodeScanner.onScan',
);

async function trigger() {
  try {
    await scanner.value!.trigger();
    requested.value = true;
  } catch (e) {
    toast.error(errorMessage(e));
  }
}

async function stop() {
  try {
    await scanner.value!.stop();
    requested.value = false;
  } catch (e) {
    toast.error(errorMessage(e));
  }
}

function clearScans() {
  scans.value = [];
}

function time(d: Date): string {
  return d.toLocaleTimeString(undefined, { hour12: false });
}
</script>

<template>
  <h2>Barcode Scanner</h2>

  <div v-if="!isConnected" class="banner banner-info">
    Not connected.
    <router-link to="/settings">Go to Settings</router-link>
    to configure and connect.
  </div>
  <div v-else-if="detecting && !scanner" class="banner banner-info">Resolving scanner backend...</div>
  <div v-else-if="scanner && scanError" class="banner banner-warning">
    Bound to <code>{{ selectedBackend }}</code>, but live scans are unavailable: {{ scanError }}
    Trigger still works; switch to the WebSocket transport in
    <router-link to="/settings">Settings</router-link> to receive <code>onScan</code>.
  </div>
  <div v-else-if="!scanner && usable.length" class="banner banner-warning">
    Could not bind a barcode scanner backend: {{ bindError }}
    <router-link to="/interfaces">Go to Interfaces</router-link> to inspect the registry.
  </div>
  <div v-else-if="!scanner && backends.length" class="banner banner-warning">
    Every provider of the <code>barcodeScanner</code> interface is disabled.
    <router-link to="/interfaces">Go to Interfaces</router-link> to enable one.
  </div>
  <div v-else-if="!scanner" class="banner banner-warning">
    No barcode scanner backend is available — the <code>barcodeScanner</code> interface has no
    provider on this
    service. <router-link to="/interfaces">Go to Interfaces</router-link> to inspect the registry.
  </div>
  <div v-else class="banner banner-info backend-bar">
    <span>
      Active backend:
      <select v-if="backends.length > 1" :value="selectedBackend" @change="onBackendChange">
        <option v-for="b in backends" :key="b.pluginId" :value="b.pluginId" :disabled="b.enabled === false">
          {{ b.pluginId }}{{ b.isDefault ? ' (default)' : '' }}{{ b.enabled === false ? ' (disabled)' : '' }}
        </option>
      </select>
      <code v-else>{{ selectedBackend }}</code>
    </span>
    <span class="sub">listening on <code>{{ subscription }}</code></span>
  </div>

  <div class="card">
    <h3>Scan Control</h3>
    <div class="row">
      <button class="btn btn-primary" :disabled="!isReady" @click="trigger">Trigger scan</button>
      <button class="btn" :disabled="!isReady" @click="stop">Stop</button>
      <span v-if="scanning" class="scanning">
        <span class="pulse" /> scanning…
      </span>
      <span class="hint">
        Results arrive asynchronously as <code>barcodeScanner.onScan</code> events, filtered to this backend.
      </span>
    </div>
  </div>

  <div class="card">
    <div class="card-head">
      <h3>Scans <span class="count">{{ scans.length }}</span></h3>
      <button class="btn btn-sm" :disabled="!scans.length" @click="clearScans">Clear</button>
    </div>

    <p v-if="!scans.length" class="empty">
      No barcodes yet. Trigger a scan, or use the device's hardware scan button.
    </p>
    <table v-else class="scans">
      <thead>
        <tr>
          <th class="col-time">Time</th>
          <th>Data</th>
          <th class="col-format">Format</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(scan, i) in scans" :key="`${scan.at.getTime()}-${i}`">
          <td class="col-time mono">{{ time(scan.at) }}</td>
          <td>
            <span class="mono data">{{ scan.data }}</span>
            <div v-if="scan.rawData" class="raw mono">raw: {{ scan.rawData }}</div>
          </td>
          <td class="col-format"><span class="badge">{{ scan.format || '—' }}</span></td>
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
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.card-head h3 { margin-bottom: 0; }
.count {
  font-size: 11px;
  background: #eef2ff;
  color: #4338ca;
  border-radius: 10px;
  padding: 1px 7px;
  margin-left: 6px;
}

.row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.hint { font-size: 12px; color: #aaa; }

.btn {
  padding: 6px 14px;
  border: 1px solid #ccc;
  border-radius: 6px;
  background: #fff;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.btn:hover { background: #f5f5f5; }
.btn-primary { background: #0066cc; color: #fff; border-color: #0066cc; }
.btn-primary:hover { background: #0055aa; }
.btn-sm { padding: 4px 10px; font-weight: 500; }
.btn:disabled { opacity: 0.45; cursor: not-allowed; }

.scanning { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: #16a34a; }
.pulse {
  width: 8px; height: 8px; border-radius: 50%; background: #16a34a;
  animation: pulse 1s ease-in-out infinite;
}
@keyframes pulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.25; } }

.empty { color: #9ca3af; font-size: 13px; margin: 0; }

.scans { width: 100%; border-collapse: collapse; font-size: 13px; }
.scans th {
  text-align: left;
  font-size: 11px;
  text-transform: uppercase;
  letter-spacing: 0.5px;
  color: #9ca3af;
  border-bottom: 1px solid #eee;
  padding: 6px 8px;
}
.scans td { padding: 8px; border-bottom: 1px solid #f3f4f6; vertical-align: top; }
.col-time { width: 82px; white-space: nowrap; color: #9ca3af; }
.col-format { width: 110px; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.data { word-break: break-all; }
.raw { font-size: 11px; color: #9ca3af; margin-top: 3px; word-break: break-all; }
.badge {
  font-size: 11px;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  border-radius: 4px;
  padding: 1px 6px;
  color: #475569;
}

.backend-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.backend-bar select {
  padding: 4px 8px;
  border: 1px solid #bfdbfe;
  border-radius: 6px;
  font-size: 13px;
}
.sub { font-size: 12px; }

.banner {
  padding: 12px 16px;
  border-radius: 6px;
  font-size: 14px;
  margin-bottom: 16px;
}
.banner a { color: #0066cc; }
.banner code { font-size: 12px; background: rgba(0,0,0,0.06); padding: 1px 4px; border-radius: 3px; }
.banner-info { background: #eff6ff; border: 1px solid #bfdbfe; color: #1e40af; }
.banner-warning { background: #fffbeb; border: 1px solid #fde68a; color: #92400e; }
</style>
