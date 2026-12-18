# Device and permissions

Use **Settings → Device and permissions** or first-run setup. The same grant is also shown on the
details page of each plugin using it. These Android grants belong to the package running the
hardware driver. They are independent of HAL client tokens and interface permissions.

On the first visit to **Set up this device**, HAL automatically requests missing permissions
that have an Android dialog. Attached USB devices go first, followed by runtime permissions
such as notifications and camera access. Special access stays manual. HAL requests each grant
once during setup, including grants discovered while the sequence is running. Declining a
request lets the next one proceed. Rotating the screen, reopening HAL or visiting settings
does not restart the sequence.

During initial discovery, HAL waits for the permission list, pending plugin bindings and
initialization reports, and for USB changes to settle. An initially empty queue can still pick up
late device reports. The startup wait is bounded at 12 seconds so an unresponsive bundle cannot
block setup indefinitely. Both footer buttons stay disabled during discovery and while a required
grant is outstanding. HAL checks the current grants again when either button is pressed. Required grants include
notifications on Android 13 and later, display over other apps, attached USB devices and any
permission marked required by a plugin. The keyboard filter is optional. When only optional
grants remain, **Skip** finishes setup and cancels any waiting requests. Once all applicable
grants are confirmed, **Done** is the only enabled button. You can change permissions later in
settings.

The **All** view groups permissions by application, with a separate section for USB devices.
Select **Missing** to focus on outstanding requests, including those already queued or awaiting a
decision. Switching views leaves the queue unchanged. Tap a row to see why the permission is
needed and which package owns it. Use the action button to grant, retry, skip or open settings.

- **USB** is per package and attached device. CEM200, SS2222, Dymo M10, MSR605x and Sunmi Card
  appear in the list when detected. After initial setup, tap **Allow** beside the device you want
  to use. Retry a declined device from its row without restarting HAL or reconnecting the cable.
  Android's own attach chooser and remembered “always open” behavior remain under system control.
  Dymo M10, MSR605x and Sunmi Card each operate one unit at a time. A second matching unit
  cannot displace the selected device. Disconnecting the selected unit selects a remaining one.
- **Runtime permissions** are per package. ML Kit, ZXing and Sunmi camera scanners in one APK share
  one camera grant. A separate bundle gets its own Android prompt under its own app name.
  A scanner's first use can join the queue when HAL is visible. If HAL is in the background,
  open setup to grant the missing permission. This also applies to a local scan in a POS app
  while its shared plugin uses HAL for permissions. Configuring a grant does not start the camera.
- **Special access** such as display over other apps and the keyboard accessibility filter uses
  Android settings. On some versions you must select the named application from a system list.
  Return to HAL to refresh. If policies prevent access, ask the device administrator to allow the
  relevant settings page and the plugin application in kiosk mode.

In settings, choose permissions individually in any order. You can leave any row untouched. If you tap
several actions in quick succession, HAL opens one dialog at a time. Use **Skip** to cancel
an action still waiting in the queue. Answer or dismiss a visible system prompt in Android.
A refusal or timeout on a required device is reported in Needs attention.
A missing optional camera grant does not mean hardware failure.

The coordinator waits for the selected implementation and a focused HAL window before dispatch.
After USB discovery, a grant or a disconnect, HAL waits for two seconds of uninterrupted focus.
This gives Android time to show its own attach chooser when a scanner switches USB modes.

If HAL keeps or regains focus for two seconds without a USB decision, it checks the grant again
and allows another half second for the driver's reply. While Android keeps focus, the normal
60-second deadline applies. If the grant is still missing and no decision arrived, HAL shows
**No response** and releases the remaining rows for manual action. Tap **Retry** on the unanswered
device. Android may bring the original dialog back. This deadline applies only to USB.
A runtime dialog or a visit to Android settings keeps its turn until Android returns a result. HAL checks the actual grant and correlates
replies to the attempt and plugin initialization. A plugin process dying or losing selection invalidates its requests.

See the [v4 plugin contract](plugin-contract.md#android-permissions-contract-v4) for declaring a
new permission. Rebuild HAL and each bundle or provider app together for full coordination.
Without a v4 HAL, updated drivers serialize USB prompts within their own process. They check
access every two seconds and move an unanswered request to the end of the local queue after
60 seconds. An explicit refusal stops retries. Separate legacy APKs cannot coordinate with
one another. Older USB drivers may still display their own prompts. HAL offers app settings for legacy
runtime grants when available. Permissions unrelated to a shared plugin in a client app are
excluded. See the [device checklist](e2e-device-checklist.md#permissions-across-apks).
