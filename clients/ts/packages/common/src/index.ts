// Types
export type {
  TokenRequest,
  TokenResult,
  AuthState,
  AuthStateHandler,
  HalErrorCode,
  HalErrorResponse,
  HalEvent,
  EventMeta,
  EventHandler,
  EventSubscription,
  ExecuteRequest,
  ExecuteResponse,
  CommandMeta,
  AbortSignalLike,
  ExecuteOptions,
  DescribeOptions,
  DescribeResponse,
  PluginDescriptor,
  DescriptorGroup,
  MethodDescriptor,
  EventDescriptor,
  InterfaceDescriptor,
  InterfaceFeature,
  InterfaceProvider,
  CatalogConflict,
  CatalogRemoteError,
  StatusResponse,
  PluginStatus,
  TransportStatus,
  LocalStatus,
  LocalPluginStatus,
  OfflineStatusResponse,
  HealthResponse,
  LightColor,
  FlashStep,
  LightOptions,
  LightCapabilities,
  MultiFlash,
  PrinterFeature,
  PrinterImageStyle,
  PrinterCapabilities,
  ScanResult,
  MagneticCardReaderFeature,
  MagneticCardReaderCapabilities,
  MagneticCardTracks,
  MagneticCardWrite,
  MagneticCardSwipeOptions,
  MagneticCardReaderInfo,
  ScaleUnit,
  ScaleStatus,
  ScaleReading,
  ScaleStatusChange,
  ScaleInfo,
} from './types/index.js';

export {
  HalError,
  HalTransportError,
  HalTimeoutError,
  HalConnectionError,
  isHalErrorResponse,
  createHalError,
  isAuthError,
  TOKEN_DENIAL_CODES,
  allMethods,
  allEvents,
  isInterfaceDefinerOnly,
  PROVIDER_SELECTOR,
  methodForProvider,
  isOfflineStatus,
} from './types/index.js';

export { LIGHT_COLORS } from './types/index.js';
export { PRINTER_FEATURES } from './types/index.js';
export { MAGNETIC_CARD_READER_FEATURES } from './types/index.js';

// Interfaces
export type {
  ITokenAware,
  ConnectionState,
  DisconnectReason,
  ConnectionStateEvent,
  ConnectionStateHandler,
  IConnectable,
  IExecutor,
  IAuthTransport,
  ICommandTransport,
  IEventTransport,
  IEventSubscriber,
  IHalClient,
  ITokenStore,
  ILogger,
} from './interfaces/index.js';

// Implementations
export { InMemoryTokenStore } from './in-memory-token-store.js';
export { EventSubscriberAdapter } from './event-subscriber-adapter.js';

// Utils
export { matchPattern, matchSubscription, Deferred } from './utils/index.js';
