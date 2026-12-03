# Design mockups

Standalone Jetpack Compose + Material 3 module whose only purpose is rendering design mockups to PNG on the
JVM (Robolectric native graphics + Roborazzi). No device or emulator needed. Nothing here ships in the app.

## Run

    ./gradlew :design:mockups:testDebugUnitTest

PNGs are written to `/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/proposed/`
(constant `MOCKUP_OUT_DIR` in `src/test/.../MockupCapture.kt`) as `<NN-name>-<phone|pos>-<light|dark>.png`.

## Layout

- `ui/theme` - `HalTheme`, `HalColors` (ALL colour generation; `ActiveColorMode` is the one-line switch:
  material-kolor TonalSpot from `#4C5CF5` with the primary roles overridden, plus extended success/warning colours).
- `ui/components` - StatusLabel, Banner, CodeBlock, CopyableRow, SectionHeader, EmptyState, MethodCard, DevBadge,
  nav frame (NavigationBar on compact / NavigationRail on expanded), dialogs (scrim + Surface).
- `ui/screens` - stateless `XScreen(state: XUiState)`; `fake/FakeData.kt` - spec 10.1 data.
- `src/test/.../ProposedMockupsTest.kt` - one test per mockup file.

Round 9 (`Round9MockupsTest`, `ui/round9`, Polish copy, dark only) adds `Phone360` (360x800dp, xhdpi) and `Tablet` (1280x800dp, mdpi) and writes to `.context/ui-review/screens/round9/`.

Devices: `phone` (411x891dp, xxhdpi), `PhoneTall` (same width, 2400dp tall, for `-full` mockups) and `pos`
(1280x800dp, mdpi, landscape). No fake status/navigation bars are drawn. Expanded layouts (rail, list-detail,
two columns) are chosen from the window width (>= 840dp), not from the adaptive scaffold.
