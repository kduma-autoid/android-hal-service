# Device and permissions

Use **Settings → Device and permissions** or first-run setup. The same grant is also shown on the
details page of each plugin using it. These Android grants belong to the package running the
hardware driver. They are independent of HAL client tokens and interface permissions.

The **All** view groups permissions by application, with a separate section for USB devices.
Select **Missing** to focus on outstanding requests, including those already queued or awaiting a
decision. Switching views leaves the queue unchanged. Tap a row to see why the permission is
needed and which package owns it. Use the action button to grant, retry, skip or open settings.

- **USB** is per package and attached device. CEM200, SS2222, Dymo M10, MSR605x and Sunmi Card
  join one queue. With HAL visible, answer each prompt once. If you decline, the remaining devices
  still get their turn. Retry a declined device from its row without restarting HAL or reconnecting
  the cable. A disconnect ends that attachment. Android's own attach chooser and remembered
  “always open” behavior remain under system control.
- **Runtime permissions** are per package. ML Kit, ZXing and Sunmi camera scanners in one APK share
  one camera grant. A separate bundle gets its own Android prompt under its own app name.
  A scanner's first use can join the queue when HAL is visible. If HAL is in the background,
  open setup to grant the missing permission. Configuring a grant does not start the camera.
- **Special access** such as display over other apps and the keyboard accessibility filter uses
  Android settings. On some versions you must select the named application from a system list.
  Return to HAL to refresh. If policies prevent access, ask the device administrator to allow the
  relevant settings page and the plugin application in kiosk mode.

**Grant missing permissions** includes optional runtime permissions and missing USB grants with
a direct dialog. Skip individual waiting rows or stop the remaining requests. A visible system
prompt must be answered or dismissed in Android. Permissions that require a settings page are
separate steps. A refusal or timeout on a required device is reported in Needs attention.
A missing optional camera grant does not mean hardware failure.

The coordinator waits for the selected implementation and a focused HAL window before dispatch.
After USB discovery, a grant or a disconnect, HAL waits for two seconds of uninterrupted focus.
This gives Android time to show its own attach chooser when a scanner switches USB modes.

If HAL keeps or regains focus for two seconds without a USB decision, it checks the grant again
and allows another half second for the driver's reply. While Android keeps focus, the normal
60-second deadline applies. If the grant is still missing and no decision arrived, HAL shows
**No response** and releases the remaining rows for manual action. Use **Retry** on that device
or **Grant missing permissions** to resume with the unanswered device first, then the remaining
USB devices and finally the runtime permissions. Android may bring the original dialog back.
HAL checks the actual grant and correlates replies to the attempt and
plugin initialization. A plugin process dying or losing selection invalidates its requests.

See the [v4 plugin contract](plugin-contract.md#android-permissions-contract-v4) for declaring a
new permission. Rebuild HAL and each bundle or provider app together for full coordination.
Older USB drivers may still display their own prompts. HAL offers app settings for legacy
runtime grants when available. Permissions unrelated to a shared plugin in a client app are
excluded. See the [device checklist](e2e-device-checklist.md#permissions-across-apks).
