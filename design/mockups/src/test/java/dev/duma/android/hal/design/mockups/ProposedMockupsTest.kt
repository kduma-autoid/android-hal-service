package dev.duma.android.hal.design.mockups

import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.screens.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ProposedMockupsTest {
    @get:Rule val rule = createMockupRule()

    private fun shot(name: String, device: MockDevice, dark: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureMockup(rule, name, device, dark, content)

    private val P = MockDevice.Phone
    private val PT = MockDevice.PhoneTall
    private val POS = MockDevice.Pos

    // ---- 01-03 Overview
    private val running = OverviewUiState(ServiceState.Running, FakeData.attentionDefault)
    @Test fun m01_overview_running_phone_light() = shot("01-overview-running", P, false) { OverviewScreen(running) }
    @Test fun m01_overview_running_phone_dark() = shot("01-overview-running", P, true) { OverviewScreen(running) }
    @Test fun m01_overview_running_pos_light() = shot("01-overview-running", POS, false) { OverviewScreen(running) }
    private val stopped = OverviewUiState(ServiceState.Stopped, emptyList())
    @Test fun m02_overview_stopped_phone_light() = shot("02-overview-stopped", P, false) { OverviewScreen(stopped) }
    @Test fun m02_overview_stopped_phone_dark() = shot("02-overview-stopped", P, true) { OverviewScreen(stopped) }
    @Test fun m03_overview_setup_needed_phone_light() = shot("03-overview-setup-needed", P, false) {
        OverviewScreen(OverviewUiState(ServiceState.Running, FakeData.attentionSetup))
    }

    // ---- 04-07 Grant requests
    @Test fun m04_grant_app_phone_light() = shot("04-grant-request-app", P, false) { GrantRequestScreen(FakeData.requestApp) }
    @Test fun m04_grant_app_phone_dark() = shot("04-grant-request-app", P, true) { GrantRequestScreen(FakeData.requestApp) }
    @Test fun m04_grant_app_pos_light() = shot("04-grant-request-app", POS, false) { GrantRequestScreen(FakeData.requestApp) }
    @Test fun m05_grant_full_phone_light() = shot("05-grant-request-full-access", P, false) { GrantRequestScreen(FakeData.requestFull) }
    @Test fun m05_grant_full_phone_dark() = shot("05-grant-request-full-access", P, true) { GrantRequestScreen(FakeData.requestFull) }
    @Test fun m06_grant_unknown_phone_light() = shot("06-grant-request-unknown-app", P, false) { GrantRequestScreen(FakeData.requestUnknown) }
    @Test fun m07_grant_overlay_phone_dark() = shot("07-grant-request-overlay", P, true) { GrantRequestScreen(FakeData.requestOverlay) }

    // ---- 08-14 Hardware
    private val hw = HardwareUiState()
    @Test fun m08_plugins_phone_light() = shot("08-plugins", P, false) { HardwareScreen(hw) }
    @Test fun m08_plugins_phone_dark() = shot("08-plugins", P, true) { HardwareScreen(hw) }
    @Test fun m08_plugins_full_phone_light() = shot("08-plugins-full", PT, false) { HardwareScreen(hw) }
    private val hwPrinter = HardwareUiState(selectedPlugin = PluginDetailState("sunmi.printer"))
    @Test fun m09_plugins_detail_pos_light() = shot("09-plugins-detail", POS, false) { HardwareScreen(hwPrinter) }
    @Test fun m09_plugins_detail_pos_dark() = shot("09-plugins-detail", POS, true) { HardwareScreen(hwPrinter) }
    @Test fun m10_plugin_overview_printer_phone_light() = shot("10-plugin-overview-printer", P, false) { PluginDetailScreen(PluginDetailState("sunmi.printer")) }
    private val printerMethods = PluginDetailState("sunmi.printer", PluginTab.Methods, expanded = setOf("sunmi.printer.printEscPos"))
    @Test fun m11_plugin_methods_printer_phone_light() = shot("11-plugin-methods-printer", P, false) { PluginDetailScreen(printerMethods) }
    @Test fun m11_plugin_methods_printer_phone_dark() = shot("11-plugin-methods-printer", P, true) { PluginDetailScreen(printerMethods) }
    @Test fun m12_plugin_overview_keyboard_filter_phone_light() = shot("12-plugin-overview-keyboard-filter", P, false) { PluginDetailScreen(PluginDetailState("msr605x")) }
    @Test fun m13_interfaces_phone_light() = shot("13-interfaces", P, false) { HardwareScreen(HardwareUiState(tab = HwTab.Interfaces)) }
    private val ifacePrinter = InterfaceDetailState("printer")
    @Test fun m14_interface_providers_printer_phone_light() = shot("14-interface-providers-printer", P, false) { InterfaceDetailScreen(ifacePrinter) }
    @Test fun m14_interface_providers_printer_phone_dark() = shot("14-interface-providers-printer", P, true) { InterfaceDetailScreen(ifacePrinter) }
    @Test fun m14_interface_providers_printer_pos_light() = shot("14-interface-providers-printer", POS, false) {
        HardwareScreen(HardwareUiState(tab = HwTab.Interfaces, selectedInterface = ifacePrinter))
    }
}
