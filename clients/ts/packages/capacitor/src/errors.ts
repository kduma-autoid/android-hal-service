import { HalError } from '@kduma-autoid/hal-client-common';

/**
 * The current platform has no HAL transport (only Android and web do). Same class name and code as in
 * `@kduma-autoid/hal-client-expo`, so shared app code can handle both integrations alike.
 */
export class HalNotSupportedError extends HalError {
  readonly platform: string;

  constructor(platform: string) {
    super(
      'not_supported',
      `HAL is not available on '${platform}': @kduma-autoid/hal-client-capacitor supports Android (native bridge) and web (HTTP/WebSocket).`,
    );
    this.name = 'HalNotSupportedError';
    this.platform = platform;
  }
}
