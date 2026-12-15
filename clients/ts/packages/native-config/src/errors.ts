/**
 * Thrown for every invalid HAL native configuration. The message always names the offending
 * location (`embeddedPlugins[2].pluginClass: ...`) so prebuild/sync output is actionable.
 */
export class HalNativeConfigError extends Error {
  /** Index of the offending `embeddedPlugins` entry, when the error is about one entry. */
  readonly index?: number;
  /** Offending field (`pluginClass`, `mavenUrl`, ...), when known. */
  readonly field?: string;

  constructor(message: string, where: { index?: number; field?: string } = {}) {
    const path =
      where.index !== undefined
        ? `embeddedPlugins[${where.index}]${where.field ? `.${where.field}` : ''}`
        : where.field ?? '';
    super(path ? `${path}: ${message}` : message);
    this.name = 'HalNativeConfigError';
    this.index = where.index;
    this.field = where.field;
  }
}
