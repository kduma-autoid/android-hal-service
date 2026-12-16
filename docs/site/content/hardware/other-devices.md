# Other devices

The catalog depends on the installed plugins, active providers, and client permissions. Call `system.describe` before populating the list of features in your app.

| Category | Where to look |
| --- | --- |
| RFID | Check for `sunmi.rfid` and the events it advertises. |
| Magnetic card readers | Look for the `magneticCardReader` interface and an installed provider such as MSR605x. |
| Status lights | Check the `light` interface and the selected provider's features, such as those from `sunmi.tms.led`. |
| Displays and docks | Check for `sunmi.screen` and `sunmi.docker` on the Sunmi device. |

[Hardware integration overview (Polish)](https://github.com/kduma-autoid/android-hal-service/blob/v0.0.18/docs/spec/hardware-integration.md)
