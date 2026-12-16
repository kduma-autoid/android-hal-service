/** Injected at build time (tsup `define`) and in vitest; equals this package's `version`. */
declare const __HAL_PACKAGE_VERSION__: string;

export const PACKAGE_VERSION: string = __HAL_PACKAGE_VERSION__;
