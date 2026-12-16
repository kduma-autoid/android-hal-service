export { HalNativeConfigError } from './errors.js';
export {
  DEFAULT_MAVEN_URL,
  MAX_SHARED_PLUGINS,
  parseHalNativeConfig,
  type EmbeddedExposure,
  type EmbeddedPluginConfig,
  type HalNativeConfig,
} from './config.js';
export { HAL_GROUP, gradleDependencies, gradleRepositoryBlock, resolveArtifact } from './gradle.js';
export {
  GENERATED_REGISTRY_CLASS,
  GENERATED_REGISTRY_RELATIVE_PATH,
  generatedRegistrySource,
} from './registry.js';
export {
  ACTION_HARDWARE_PLUGIN,
  SLOT_PACKAGE,
  SOURCE_APP_EMBEDDED,
  escapeAapt2,
  escapeXml,
  providerServices,
  providerServicesFromPlugins,
  providerServicesXml,
  providerServicesXmlFromPlugins,
  sharedPluginDeclarations,
  type ProviderMetaData,
  type ProviderPluginDeclaration,
  type ProviderService,
} from './provider.js';
export { upsertBlock, type BlockAnchor, type CommentStyle, type UpsertBlockOptions } from './patch.js';
export { GENERATED_HEADER_PREFIX, removeFileIfExists, syncGeneratedRegistryFile, updateTextFile, writeFileIfChanged } from './files.js';
