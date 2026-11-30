package dev.duma.android.hal.design.mockups

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.*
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

    private fun shot(
        name: String, device: MockDevice, dark: Boolean, fontScale: Float = 1f,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) = captureMockup(rule, name, device, dark, fontScale, content = content)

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


    // ---- 15-18 Access
    @Test fun m15_tokens_phone_light() = shot("15-tokens", P, false) { AccessScreen(AccessUiState()) }
    @Test fun m15_tokens_phone_dark() = shot("15-tokens", P, true) { AccessScreen(AccessUiState()) }
    @Test fun m16_token_detail_full_access_phone_light() = shot("16-token-detail-full-access", P, false) { TokenDetailScreen(FakeData.tokens[1]) }
    @Test fun m17_tokens_detail_pos_light() = shot("17-tokens-detail", POS, false) { AccessScreen(AccessUiState(selected = 3)) }
    private val revoke: @androidx.compose.runtime.Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            AccessScreen(AccessUiState())
            ScrimOverlay { RevokeDialog("pos-frontend") }
        }
    }
    @Test fun m18_revoke_dialog_phone_light() = shot("18-revoke-dialog", P, false, content = revoke)
    @Test fun m18_revoke_dialog_phone_dark() = shot("18-revoke-dialog", P, true, content = revoke)

    // ---- 19-23 Connections, broadcast, sign-in, onboarding, settings
    @Test fun m19_connections_phone_light() = shot("19-connections", P, false) { ConnectionsScreen(ConnectionsUiState()) }
    @Test fun m19_connections_phone_dark() = shot("19-connections", P, true) { ConnectionsScreen(ConnectionsUiState()) }
    @Test fun m19_connections_pos_light() = shot("19-connections", POS, false) { ConnectionsScreen(ConnectionsUiState()) }
    @Test fun m20_broadcast_events_phone_light() = shot("20-broadcast-events", P, false) { BroadcastEventsScreen(BroadcastUiState(false)) }
    @Test fun m21_signin_key_hidden_phone_light() = shot("21-signin-key-hidden", P, false) {
        AccessScreen(AccessUiState(tab = AccessTab.SignIn))
    }
    @Test fun m22_onboarding_phone_light() = shot("22-onboarding", P, false) { OnboardingScreen() }
    @Test fun m22_onboarding_phone_dark() = shot("22-onboarding", P, true) { OnboardingScreen() }
    @Test fun m22_onboarding_pos_light() = shot("22-onboarding", POS, false) { OnboardingScreen() }
    @Test fun m23_settings_phone_light() = shot("23-settings", P, false) { SettingsScreen(DeviceSetupState(true, false, false)) }

    // ---- P2: 24-41
    @Test fun m24_service_stopped_hardware_phone_light() = shot("24-service-stopped-hardware", P, false) { HardwareScreen(HardwareUiState(running = false)) }
    @Test fun m25_tokens_empty_phone_light() = shot("25-tokens-empty", P, false) { AccessScreen(AccessUiState(tokens = emptyList())) }
    @Test fun m26_overview_starting_phone_light() = shot("26-overview-starting", P, false) {
        OverviewScreen(OverviewUiState(ServiceState.Starting, emptyList()))
    }
    @Test fun m27_overview_lan_phone_light() = shot("27-overview-lan", P, false) {
        OverviewScreen(OverviewUiState(ServiceState.Running, FakeData.attentionLan, lan = true))
    }
    @Test fun m28_plugin_experimental_phone_light() = shot("28-plugin-experimental", P, false) { PluginDetailScreen(PluginDetailState("sunmi.kiosk")) }
    @Test fun m29_plugin_partial_experimental_phone_light() = shot("29-plugin-partial-experimental", P, false) { PluginDetailScreen(PluginDetailState("sunmi.card")) }
    @Test fun m30_plugin_unsupported_phone_light() = shot("30-plugin-unsupported", P, false) { PluginDetailScreen(PluginDetailState("sunmi.nfc")) }
    @Test fun m30_plugin_unsupported_phone_dark() = shot("30-plugin-unsupported", P, true) { PluginDetailScreen(PluginDetailState("sunmi.nfc")) }
    @Test fun m31_plugin_not_available_phone_light() = shot("31-plugin-not-available", P, false) { PluginDetailScreen(PluginDetailState(null, notFound = true)) }
    @Test fun m32_interface_methods_printer_phone_light() = shot("32-interface-methods-printer", P, false) {
        InterfaceDetailScreen(InterfaceDetailState("printer", IfaceTab.Methods, expanded = setOf("printer.printImage")))
    }
    @Test fun m33_broadcast_events_on_phone_light() = shot("33-broadcast-events-on", P, false) { BroadcastEventsScreen(BroadcastUiState(true)) }
    @Test fun m34_server_settings_phone_light() = shot("34-server-settings", P, false) {
        ServerSettingsScreen(ServerSettingsUiState(customPort = true, portText = "99999", portError = true, lan = true))
    }
    @Test fun m35_signin_key_shown_phone_light() = shot("35-signin-key-shown", P, false) {
        AccessScreen(AccessUiState(tab = AccessTab.SignIn, signIn = SignInUiState(true, true, keyShown = true)))
    }
    @Test fun m36_signin_off_phone_light() = shot("36-signin-off", P, false) {
        AccessScreen(AccessUiState(tab = AccessTab.SignIn, signIn = SignInUiState(false, false)))
    }
    @Test fun m37_stop_dialog_phone_light() = shot("37-stop-dialog", P, false) {
        Box(Modifier.fillMaxSize()) { OverviewScreen(running); ScrimOverlay { StopDialog() } }
    }
    @Test fun m38_http_endpoints_sheet_phone_light() = shot("38-http-endpoints-sheet", P, false) {
        Box(Modifier.fillMaxSize()) { ConnectionsScreen(ConnectionsUiState()); HttpEndpointsSheet() }
    }
    @Test fun m39_plugins_filter_issues_phone_light() = shot("39-plugins-filter-issues", P, false) {
        HardwareScreen(HardwareUiState(filter = PluginFilter.Issues))
    }
    @Test fun m40_plugin_methods_pos_light() = shot("40-plugin-methods", POS, false) {
        HardwareScreen(HardwareUiState(selectedPlugin = printerMethods))
    }
    @Test fun m41_overview_fontscale_phone_light() = shot("41-overview-fontscale", P, false, fontScale = 1.3f) { OverviewScreen(running) }

    // ---- Round 2: SS2222, interfaces tab, FLEX 3
    private val ss = PluginDetailState("sunmi.scanner.ss2222")
    private val hwSs = HardwareUiState(selectedPlugin = ss, listFirstIndex = 5)
    @Test fun m10a_plugin_overview_ss2222_phone_light() = shot("10a-plugin-overview-ss2222", P, false) { PluginDetailScreen(ss) }
    @Test fun m10a_plugin_overview_ss2222_phone_dark() = shot("10a-plugin-overview-ss2222", P, true) { PluginDetailScreen(ss) }
    @Test fun m10a_plugin_overview_ss2222_pos_light() = shot("10a-plugin-overview-ss2222", POS, false) { HardwareScreen(hwSs) }
    @Test fun m10b_plugin_methods_ss2222_phone_light() = shot("10b-plugin-methods-ss2222", MockDevice.PhoneMid, false) {
        PluginDetailScreen(PluginDetailState("sunmi.scanner.ss2222", PluginTab.Methods, expanded = setOf("sunmi.scanner.ss2222.getStatus")))
    }
    @Test fun m10c_plugin_interfaces_phone_light() = shot("10c-plugin-interfaces", P, false) {
        PluginDetailScreen(PluginDetailState("sunmi.printer", PluginTab.Interfaces))
    }
    private val FLEX = MockDevice.Flex3
    @Test fun flex3_01_overview_running() = shot("01-overview-running", FLEX, false) { OverviewScreen(running) }
    @Test fun flex3_09_plugins_detail() = shot("09-plugins-detail", FLEX, false) { HardwareScreen(hwPrinter) }
    @Test fun flex3_10a_plugin_overview_ss2222() = shot("10a-plugin-overview-ss2222", FLEX, false) { HardwareScreen(hwSs) }
    @Test fun flex3_14_interface_providers_printer() = shot("14-interface-providers-printer", FLEX, false) {
        HardwareScreen(HardwareUiState(tab = HwTab.Interfaces, selectedInterface = ifacePrinter))
    }
}
