export { runSync, main, parseArgs, USAGE } from './sync/run.js';
export type { SyncOptions, SyncOutcome } from './sync/run.js';
export { patchAndroidProject, MARKER_DEPENDENCIES, MARKER_PROVIDER, MARKER_REPOSITORIES } from './sync/patch-android.js';
export type { SyncResult } from './sync/patch-android.js';
export { loadCapacitorConfig, loadWithCapacitorCli, SyncError } from './sync/load-config.js';
export type { CapacitorCliLoader, LoadedCapacitorConfig } from './sync/load-config.js';
