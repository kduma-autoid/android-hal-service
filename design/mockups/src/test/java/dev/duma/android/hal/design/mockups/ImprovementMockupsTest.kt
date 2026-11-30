package dev.duma.android.hal.design.mockups

import dev.duma.android.hal.design.mockups.ui.improvements.DeviceSetupRestrictedScreen
import dev.duma.android.hal.design.mockups.ui.improvements.DiagnosticsReportScreen
import dev.duma.android.hal.design.mockups.ui.improvements.GrantRequestPolishScreen
import dev.duma.android.hal.design.mockups.ui.improvements.OverviewStoppedUnexpectedlyScreen
import dev.duma.android.hal.design.mockups.ui.improvements.QuickSettingsTileIllustration
import dev.duma.android.hal.design.mockups.ui.improvements.WidgetMediumPhoneIllustration
import dev.duma.android.hal.design.mockups.ui.improvements.WidgetMediumTerminalIllustration
import dev.duma.android.hal.design.mockups.ui.improvements.WidgetSmallStatesIllustration
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val IMPROVEMENTS_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/improvements"

/** Round 5: improvement proposals on top of concept A (fable-improvements.md). One test per PNG. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ImprovementMockupsTest {
    @get:Rule val rule = createMockupRule()

    private fun shot(name: String, device: MockDevice, dark: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureMockup(rule, name, device, dark = dark, outDir = IMPROVEMENTS_OUT_DIR, content = content)

    @Test fun i01_diagnostics_report_phone_light() = shot("I-01-diagnostics-report", MockDevice.Phone) { DiagnosticsReportScreen() }
    @Test fun i02_overview_stopped_unexpectedly_phone_light() = shot("I-02-overview-stopped-unexpectedly", MockDevice.Phone) { OverviewStoppedUnexpectedlyScreen() }
    @Test fun i03_grant_request_pl_phone_light() = shot("I-03-grant-request-pl", MockDevice.Phone) { GrantRequestPolishScreen() }
    @Test fun i04_device_setup_restricted_flex3_light() = shot("I-04-device-setup-restricted", MockDevice.Flex3) { DeviceSetupRestrictedScreen() }
    @Test fun i05_quick_settings_tile_phone_dark() = shot("I-05-quick-settings-tile", MockDevice.Phone, dark = true) { QuickSettingsTileIllustration() }
    @Test fun i06_widget_small_states_phone_light() = shot("I-06-widget-small-states", MockDevice.Phone) { WidgetSmallStatesIllustration() }
    @Test fun i07_widget_medium_flex3_light() = shot("I-07-widget-medium", MockDevice.Flex3) { WidgetMediumTerminalIllustration() }
    @Test fun i08_widget_medium_phone_dark() = shot("I-08-widget-medium", MockDevice.Phone, dark = true) { WidgetMediumPhoneIllustration() }
}
