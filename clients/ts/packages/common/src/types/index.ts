export type { TokenRequest, TokenResult, AuthState, AuthStateHandler } from './token.js';
export type { HalErrorCode, HalErrorResponse } from './error.js';
export {
  HalError,
  HalTransportError,
  HalTimeoutError,
  HalConnectionError,
  isHalErrorResponse,
  createHalError,
  isAuthError,
  TOKEN_DENIAL_CODES,
} from './error.js';
export type { HalEvent, EventMeta, EventHandler, EventSubscription } from './event.js';
export type { ExecuteRequest, ExecuteResponse, CommandMeta, AbortSignalLike, ExecuteOptions } from './command.js';
export type {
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
} from './describe.js';
export { allMethods, allEvents, isInterfaceDefinerOnly, PROVIDER_SELECTOR, methodForProvider } from './describe.js';
export type {
  StatusResponse,
  PluginStatus,
  TransportStatus,
  LocalStatus,
  LocalPluginStatus,
  OfflineStatusResponse,
} from './status.js';
export { isOfflineStatus } from './status.js';
export type { HealthResponse } from './health.js';
export type {
  LightColor,
  FlashStep,
  LightOptions,
  LightCapabilities,
  MultiFlash,
} from './light.js';
export { LIGHT_COLORS } from './light.js';
export type { PrinterFeature, PrinterImageStyle, PrinterCapabilities } from './printer.js';
export { PRINTER_FEATURES } from './printer.js';
export type { ScanResult } from './barcode-scanner.js';
export type {
  MagneticCardReaderFeature,
  MagneticCardReaderCapabilities,
  MagneticCardTracks,
  MagneticCardWrite,
  MagneticCardSwipeOptions,
  MagneticCardReaderInfo,
} from './magnetic-card.js';
export { MAGNETIC_CARD_READER_FEATURES } from './magnetic-card.js';
export type { ScaleUnit, ScaleStatus, ScaleReading, ScaleStatusChange, ScaleInfo } from './scale.js';
