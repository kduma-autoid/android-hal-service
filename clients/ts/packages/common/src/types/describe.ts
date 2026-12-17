export interface DescribeOptions {
  /** Full contracts by default. Summary omits examples, errors and field definitions. */
  mode?: 'summary' | 'full';
  withSuper?: boolean;
  withExperimental?: boolean;
}

export interface DescribeResponse {
  schemaVersion?: 1;
  detail?: 'summary' | 'full';
  plugins: PluginDescriptor[];
  /** Registered interfaces (server-side interface layer). */
  interfaces?: InterfaceDescriptor[];
  /**
   * Set by SDK clients that serve the shared catalog (the native bridge of Expo / Capacitor with embedded
   * plugins): `online` is HAL's catalog merged with the app's own plugins, `offline` is the app's own
   * plugins alone (HAL not installed, no token, rejected token, or disconnected for good). Absent when HAL
   * answered directly (web, or an app without embedded plugins).
   */
  mode?: 'online' | 'offline';
  /** Interfaces whose contract differs between HAL and an embedded plugin; not advertised in `interfaces`. */
  conflicts?: CatalogConflict[];
  /** Why HAL could not be queried (`mode: 'offline'` only); absent when it was not asked. */
  remoteError?: CatalogRemoteError;
}

/** An interface whose HAL contract and embedded contract are incompatible (see {@link DescribeResponse.conflicts}). */
export interface CatalogConflict {
  interfaceId: string;
  /** `contract_version_mismatch` or `contract_method_set_mismatch`. */
  reason: string;
  remoteVersion?: number;
  localVersion?: number;
  message: string;
}

/** The HAL error behind an offline answer: `code` is the error code of the failed HAL call, e.g. `hal_not_installed`, `unauthorized`. */
export interface CatalogRemoteError {
  code: string;
  message: string;
}

/**
 * Separator introducing the provider selector in a method name — `light.on@sunmi.tms.led` pins one
 * provider of an interface for a single call. Mirrors the `event@source` subscription syntax, so
 * commands and events target a provider the same way.
 */
export const PROVIDER_SELECTOR = '@';

/**
 * Builds the method name for a call, appending the `@providerId` selector when a specific interface
 * provider is pinned. Returns the bare method name when `providerId` is absent, which routes to the
 * interface's default provider.
 */
export function methodForProvider(method: string, providerId?: string | null): string {
  return providerId ? `${method}${PROVIDER_SELECTOR}${providerId}` : method;
}

export interface InterfaceFeature {
  key: string;
  description: string;
  methods: string[];
}

export interface InterfaceProvider {
  pluginId: string;
  source: string;
  priority: number;
  isDefault: boolean;
  /** False when the user has disabled this provider for the interface (still listed, not routable). */
  enabled: boolean;
  /** The provider plugin is experimental; only listed at all when it is visible to this caller. */
  experimental?: boolean;
  /** True when the experimental provider is actually usable — user-enabled, or granted by the token. */
  experimentalActive?: boolean;
  features: string[];
}

export interface InterfaceDescriptor {
  kind: 'interface';
  interfaceId: string;
  version: number;
  /** Short summary (1–2 sentences) of what the interface is for. Absent when the definer sets none, or on older servers. */
  description?: string;
  /** The whole interface is experimental — every method and event of it requires experimental access. */
  experimental?: boolean;
  /** True when that experimental access is actually held (token) or granted (user setting). */
  experimentalActive?: boolean;
  features: InterfaceFeature[];
  methods: MethodDescriptor[];
  events: EventDescriptor[];
  providers: InterfaceProvider[];
}

export interface PluginDescriptor {
  models?: Record<string, OperationShape>;
  pluginId: string;
  name: string;
  /** Short summary (1–2 sentences) of what the plugin does and which hardware it needs. Absent when the plugin sets none, or on older servers. */
  description?: string;
  version: number;
  experimental?: boolean;
  experimentalActive?: boolean;
  capabilities: string[];
  groups: DescriptorGroup[];
  /**
   * Interface ids this plugin provides (implements), limited to those in DescribeResponse.interfaces for
   * this caller — a provider's other bindings are not revealed to a token that cannot see them.
   */
  providesInterfaces?: string[];
  /**
   * Interface ids whose registered contract this plugin holds. A contract the service refused (another
   * definer came first, or an external plugin tried to redefine a built-in interface) is not listed,
   * even though the plugin's own descriptor claims it; nor is one this caller cannot see. Cross-reference
   * DescribeResponse.interfaces.
   */
  definesInterfaces?: string[];
  /** True when this app's own embedded copy is the plugin's (active) implementation. Shared catalog only. */
  local?: boolean;
}

export interface DescriptorGroup {
  name?: string | null;
  methods: MethodDescriptor[];
  events: EventDescriptor[];
}

export interface OperationShape {
  /** Omitted for objects. */
  type?: 'OBJECT' | 'STRING' | 'INTEGER' | 'NUMBER' | 'BOOLEAN' | 'MAP' | 'ARRAY' | 'ANY';
  model?: string;
  fields?: Array<{
    name: string;
    description: string;
    shape: OperationShape;
    required?: boolean;
    defaultValue?: unknown;
    feature?: string;
    featureAbove?: number;
  }>;
  items?: OperationShape;
  oneOf?: OperationShape[];
  nullable?: boolean;
  open?: boolean;
  allowedValues?: unknown[];
  minimum?: number;
  maximum?: number;
  minLength?: number;
  maxLength?: number;
  minItems?: number;
  maxItems?: number;
  pattern?: string;
  format?: string;
  unit?: string;
}

export interface MethodDescriptor {
  name: string;
  description: string;
  requiredPermission: string;
  superRequired?: boolean;
  experimental?: boolean;
  experimentalActive?: boolean;
  inputs?: OperationShape;
  outputs?: OperationShape;
  errors?: Array<{ code: string; type: string; description: string }>;
  examples?: Array<{ title: string; input: Record<string, unknown>; output?: unknown }>;
}

export interface EventDescriptor {
  name: string;
  description: string;
  requiredPermission: string;
  experimental?: boolean;
  experimentalActive?: boolean;
  payload?: OperationShape;
  examples?: Array<{ title: string; payload: unknown }>;
}

export function allMethods(plugin: PluginDescriptor): MethodDescriptor[] {
  return plugin.groups.flatMap(g => g.methods);
}

export function allEvents(plugin: PluginDescriptor): EventDescriptor[] {
  return plugin.groups.flatMap(g => g.events);
}

/**
 * A plugin that only registers interface contracts (e.g. `interface.scale`): no methods or events of
 * its own and no interface it provides. Plugin lists can hide these — `interfaces` describes them.
 */
export function isInterfaceDefinerOnly(plugin: PluginDescriptor): boolean {
  return (
    (plugin.definesInterfaces?.length ?? 0) > 0 &&
    (plugin.providesInterfaces?.length ?? 0) === 0 &&
    allMethods(plugin).length === 0 &&
    allEvents(plugin).length === 0
  );
}
