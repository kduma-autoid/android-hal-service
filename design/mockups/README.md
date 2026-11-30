# Design mockups

Standalone Jetpack Compose + Material 3 module whose only purpose is rendering design mockups to PNG on the
JVM (Robolectric native graphics + Roborazzi). No device or emulator needed. Nothing here ships in the app.

## Run

    ./gradlew :design:mockups:testDebugUnitTest

PNGs are written to `/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/proposed/`
(constant `MOCKUP_OUT_DIR` in `src/test/.../MockupCapture.kt`) as `<name>-<device>-<light|dark>.png`.

## Adding a mockup

Put the composable in `src/main` and add a test next to `SampleScreenMockupTest`:

    captureMockup(rule, "my-screen", MockDevice.Phone, dark = false) { MyScreen() }

Devices: `phone` (411x891dp, xxhdpi, portrait, gesture nav bar) and `pos` (1280x800dp, mdpi, landscape).
Content is wrapped in a fake status bar (24dp, "12:30" + icons) and, on phone, a gesture bar. Qualifiers are
applied per capture, so window size class and `NavigationSuiteScaffold` (bar on phone, rail on pos) follow the device.

`HalTheme` generates its colour scheme from the brand seed `#4C5CF5` with material-kolor; `HalTheme.extended`
holds success/warning/neutral container colours.
