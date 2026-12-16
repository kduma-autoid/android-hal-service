import { Capacitor } from '@capacitor/core';
import {
  createCapacitorHalClient,
  isOfflineStatus,
  methodForProvider,
  type AuthState,
  type CommandMeta,
  type ConnectionState,
  type DescribeResponse,
  type HalClient,
  type InterfaceDescriptor,
  type StatusResponse,
} from '@kduma-autoid/hal-client-capacitor';
import './style.css';

/**
 * Demo of the HAL SDK in a Capacitor app (plan section 17): connection and authorization state, token request,
 * plugins and providers with the active implementation, any JSON command with provider pinning, an event
 * monitor, and live refresh when a provider is installed or removed (`system.plugins.changed`).
 *
 * Android uses the native bridge (embedded DemoAlphaPlugin runs in this app, other plugins through the
 * HAL Service); web uses HTTP/WebSocket against a HAL Service.
 */

const platform = Capacitor.getPlatform();
const isAndroid = platform === 'android';
const SETTINGS_KEY = 'hal-capacitor-demo';

interface Settings {
  clientId: string;
  permissions: string;
  baseUrl: string;
  serviceKey: string;
}

const settings: Settings = {
  clientId: 'hal-capacitor-demo',
  permissions: 'demo',
  baseUrl: 'http://localhost:8400',
  serviceKey: '',
  ...(JSON.parse(localStorage.getItem(SETTINGS_KEY) ?? '{}') as Partial<Settings>),
};

let client: HalClient | undefined;
let connection: ConnectionState = 'disconnected';
let auth: AuthState = 'unauthenticated';
let status: StatusResponse | undefined;
let describe: DescribeResponse | undefined;
let lastError = '';
const offs: (() => void | Promise<void>)[] = [];
const eventLog: { text: string; changed: boolean }[] = [];
let executeOutput = '';

const $ = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
/** Like `$`, but the element may not exist yet (shell not built). */
const maybe = <T extends HTMLElement>(id: string) => document.getElementById(id) as T | null;
const esc = (s: unknown) =>
  String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);
const json = (v: unknown) => JSON.stringify(v, null, 2);
const errText = (e: unknown) => (e instanceof Error ? `${e.name}${'code' in e ? ` (${String((e as { code: unknown }).code)})` : ''}: ${e.message}` : String(e));

function badge(text: string, kind: 'ok' | 'warn' | 'bad' | '' = '') {
  return `<span class="badge ${kind}">${esc(text)}</span>`;
}

// ---------------------------------------------------------------- client lifecycle

function disposeClient() {
  for (const off of offs.splice(0)) void Promise.resolve(off()).catch(() => undefined);
  client?.dispose();
  client = undefined;
  connection = 'disconnected';
  auth = 'unauthenticated';
}

function createClient() {
  disposeClient();
  localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
  lastError = '';
  try {
    client = createCapacitorHalClient({
      clientId: settings.clientId,
      requestedPermissions: settings.permissions.split(',').map((p) => p.trim()).filter(Boolean),
      ...(settings.serviceKey ? { serviceKey: settings.serviceKey } : {}),
      // Web only; the native bridge ignores them.
      baseUrl: settings.baseUrl,
    });
    connection = client.connectionState;
    auth = client.authState;
    offs.push(client.onConnectionStateChange((e) => { connection = e.state; render(); }));
    offs.push(client.onAuthStateChange((s) => { auth = s; render(); }));
  } catch (e) {
    lastError = errText(e);
  }
  render();
  // The native bridge answers describe/status from this app's own plugins without HAL and without a token
  // (`mode: 'offline'`), so the tables fill at once; a token adds HAL's plugins. The web needs a token.
  if (client && isAndroid) void guarded(refreshCatalog);
}

async function guarded(action: () => Promise<void>) {
  lastError = '';
  try {
    await action();
  } catch (e) {
    lastError = errText(e);
  }
  render();
}

// ---------------------------------------------------------------- actions

const connect = () => guarded(async () => void (await client!.connect()));
const disconnect = () => guarded(async () => client!.disconnect());
const requestToken = () =>
  guarded(async () => {
    await client!.requestToken();
    await refreshCatalog();
  });

async function refreshCatalog() {
  [status, describe] = await Promise.all([client!.getStatus(), client!.getDescribe()]);
}

const execute = () =>
  guarded(async () => {
    const method = methodForProvider($<HTMLInputElement>('method').value.trim(), $<HTMLSelectElement>('provider').value || undefined);
    const raw = $<HTMLTextAreaElement>('params').value.trim();
    const params = raw === '' ? undefined : JSON.parse(raw);
    let meta: CommandMeta = {};
    executeOutput = '';
    const result = await client!.execute(method, params, { onMeta: (m) => (meta = m) });
    executeOutput = json({ method, meta, result });
  });

async function subscribe() {
  const pattern = $<HTMLInputElement>('pattern').value.trim() || '*';
  await guarded(async () => {
    const off = await client!.on(pattern, (name, data, meta) => {
      const changed = name === 'system.plugins.changed' || name === 'system.interfaces.changed';
      eventLog.unshift({ text: `${new Date().toLocaleTimeString()} ${name}${meta?.source ? ` @${meta.source}` : ''} ${JSON.stringify(data)}`, changed });
      eventLog.length = Math.min(eventLog.length, 200);
      // A provider appeared/disappeared or the active implementation changed: show it right away.
      if (changed && auth === 'authenticated') void refreshCatalog().then(render, () => undefined);
      render();
    });
    offs.push(off);
    eventLog.unshift({ text: `subscribed to ${pattern}`, changed: false });
  });
}

// ---------------------------------------------------------------- views

function connectionKind(): 'ok' | 'warn' | 'bad' | '' {
  return connection === 'connected' ? 'ok' : connection === 'unavailable' ? 'bad' : connection === 'disconnected' ? '' : 'warn';
}

function pluginRows(): string {
  // Offline (no HAL or no token) the status lists only this app's own plugins, under `local`.
  const own = status && isOfflineStatus(status) ? status.local.plugins : [];
  const plugins = status?.plugins ?? {};
  const ownRows = own.map(
    (p) => `<tr><td>${esc(p.pluginId)}</td><td>app_embedded</td><td>${esc(p.sourceId ?? '')}</td><td>${p.available ? '' : badge('unavailable', 'warn')}</td></tr>`,
  );
  const rows = Object.entries(plugins).map(([id, p]) => {
    const impl = (p as { implementation?: { source?: string; sourceId?: string; buildVersionName?: string } }).implementation;
    return `<tr><td>${esc(id)}</td><td>${esc(impl?.source ?? (p as { source?: string }).source ?? '')}</td><td>${esc(impl?.sourceId ?? '')}</td><td>${esc(impl?.buildVersionName ?? '')}</td></tr>`;
  });
  const all = [...ownRows, ...rows];
  return all.length ? all.join('') : '<tr><td colspan="4" class="muted">Request a token to load plugins</td></tr>';
}

function interfaceRows(): string {
  const rows = (describe?.interfaces ?? []).flatMap((i) =>
    i.providers.map(
      (p) => `<tr><td>${esc(i.interfaceId)}</td><td>${esc(p.pluginId)}</td><td>${esc(p.source)}</td><td>${p.isDefault ? badge('default', 'ok') : ''}${p.enabled ? '' : badge('disabled', 'warn')}</td></tr>`,
    ),
  );
  return rows.length ? rows.join('') : '<tr><td colspan="4" class="muted">No interfaces</td></tr>';
}

function providerOptions(): string {
  const method = (maybe<HTMLInputElement>('method')?.value ?? 'demo.echo').trim();
  const iface: InterfaceDescriptor | undefined = (describe?.interfaces ?? []).find((i) => method.startsWith(`${i.interfaceId}.`));
  const providers = iface?.providers ?? [];
  const selected = maybe<HTMLSelectElement>('provider')?.value ?? '';
  return ['<option value="">(default provider)</option>', ...providers.map((p) => `<option value="${esc(p.pluginId)}"${p.pluginId === selected ? ' selected' : ''}>${esc(p.pluginId)}${p.isDefault ? ' *' : ''}</option>`)].join('');
}

function render() {
  const keep = {
    method: maybe<HTMLInputElement>('method')?.value ?? 'demo.echo',
    params: maybe<HTMLTextAreaElement>('params')?.value ?? '{"text":"Hello"}',
    pattern: maybe<HTMLInputElement>('pattern')?.value ?? '*',
  };
  const active = document.activeElement?.id;
  const app = $('app');
  // The form fields stay in the DOM while typing: only the dynamic parts are replaced.
  if (!app.firstElementChild) buildShell(app, keep);
  $('state').innerHTML = `${badge(platform, isAndroid ? 'ok' : '')} connection ${badge(connection, connectionKind())} auth ${badge(auth, auth === 'authenticated' ? 'ok' : auth === 'unauthenticated' ? '' : 'warn')}`;
  $('error').innerHTML = lastError ? `<pre>${esc(lastError)}</pre>` : '';
  $('plugins').innerHTML = pluginRows();
  $('providers').innerHTML = interfaceRows();
  $('provider').innerHTML = providerOptions();
  $('result').textContent = executeOutput;
  $('events').innerHTML = eventLog.map((e) => `<div class="${e.changed ? 'changed' : ''}">${esc(e.text)}</div>`).join('');
  if (active && document.getElementById(active) instanceof HTMLElement) document.getElementById(active)!.focus();
}

function buildShell(app: HTMLElement, keep: { method: string; params: string; pattern: string }) {
  app.innerHTML = `
    <h1>HAL Capacitor demo</h1>
    <section>
      <h2>Connection and authorization</h2>
      <div id="state"></div>
      <div class="row">
        <label>Client id<input id="clientId" value="${esc(settings.clientId)}" /></label>
        <label>Permissions (comma separated)<input id="permissions" value="${esc(settings.permissions)}" /></label>
      </div>
      <div class="row" ${isAndroid ? 'hidden' : ''}>
        <label>HAL Service URL (web)<input id="baseUrl" value="${esc(settings.baseUrl)}" /></label>
        <label>Service key (optional)<input id="serviceKey" type="password" value="${esc(settings.serviceKey)}" /></label>
      </div>
      <div class="row">
        <button id="create">Apply settings</button>
        <button id="connect">Connect</button>
        <button id="disconnect">Disconnect</button>
        <button id="token" class="primary">Request token</button>
        <button id="refresh">Refresh plugins</button>
      </div>
      <div id="error"></div>
      <p class="muted">${isAndroid ? 'Native bridge: the embedded <code>demo.alpha</code> runs in this app and needs no token; other plugins go through the HAL Service.' : 'Web: HTTP for commands and the token, WebSocket for events.'}</p>
    </section>
    <section>
      <h2>Plugins (active implementation)</h2>
      <table><thead><tr><th>Plugin</th><th>Source</th><th>Source id</th><th>Build</th></tr></thead><tbody id="plugins"></tbody></table>
    </section>
    <section>
      <h2>Interfaces and providers</h2>
      <table><thead><tr><th>Interface</th><th>Provider</th><th>Source</th><th></th></tr></thead><tbody id="providers"></tbody></table>
    </section>
    <section>
      <h2>Execute a command</h2>
      <div class="row">
        <label>Method<input id="method" value="${esc(keep.method)}" /></label>
        <label>Provider<select id="provider"></select></label>
      </div>
      <textarea id="params" spellcheck="false">${esc(keep.params)}</textarea>
      <div class="row"><button id="execute" class="primary">Execute</button></div>
      <pre id="result"></pre>
    </section>
    <section>
      <h2>Event monitor</h2>
      <div class="row">
        <label>Pattern<input id="pattern" value="${esc(keep.pattern)}" /></label>
        <button id="subscribe">Subscribe</button>
        <button id="clear">Clear</button>
      </div>
      <p class="muted">Install or remove a provider app: <code>system.plugins.changed</code> lines are highlighted and the tables above refresh.</p>
      <div id="events" class="log"></div>
    </section>`;
  const readSettings = () => {
    settings.clientId = $<HTMLInputElement>('clientId').value.trim() || settings.clientId;
    settings.permissions = $<HTMLInputElement>('permissions').value;
    settings.baseUrl = $<HTMLInputElement>('baseUrl').value.trim();
    settings.serviceKey = $<HTMLInputElement>('serviceKey').value;
  };
  $('create').onclick = () => { readSettings(); createClient(); };
  $('connect').onclick = () => void connect();
  $('disconnect').onclick = () => void disconnect();
  $('token').onclick = () => void requestToken();
  $('refresh').onclick = () => void guarded(refreshCatalog);
  $('execute').onclick = () => void execute();
  $('subscribe').onclick = () => void subscribe();
  $('clear').onclick = () => { eventLog.length = 0; render(); };
  $('method').oninput = () => { $('provider').innerHTML = providerOptions(); };
}

createClient();
