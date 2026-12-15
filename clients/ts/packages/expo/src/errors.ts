import { HalError } from '@kduma-autoid/hal-client-common';

/** The current platform has no HAL transport (only Android and web do). */
export class HalNotSupportedError extends HalError {
  readonly platform: string;

  constructor(platform: string) {
    super(
      'not_supported',
      `HAL is not available on '${platform}': @kduma-autoid/hal-client-expo supports Android (native bridge) and web (HTTP/WebSocket).`,
    );
    this.name = 'HalNotSupportedError';
    this.platform = platform;
  }
}

/** The Expo module is missing from the binary (Expo Go, or a build made before the package was added). */
export class HalNativeModuleMissingError extends HalError {
  constructor(cause?: unknown) {
    super(
      'native_module_missing',
      "The 'HalClient' native module is not part of this app. HAL needs a development build or a production APK " +
        '(it does not run in Expo Go): add the config plugin to app.json and run `npx expo prebuild` / `npx expo run:android`.',
    );
    this.name = 'HalNativeModuleMissingError';
    this.cause = cause;
  }

  readonly cause?: unknown;
}
