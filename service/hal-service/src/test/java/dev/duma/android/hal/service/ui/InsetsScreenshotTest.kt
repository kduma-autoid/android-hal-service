package dev.duma.android.hal.service.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.access.AccessRef
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.connections.ConnectionsMapper
import dev.duma.android.hal.service.ui.connections.ServerSettingsCallbacks
import dev.duma.android.hal.service.ui.connections.ServerSettingsScreen
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsCallbacks
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsScreen
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsViewModel
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.fullDevice
import dev.duma.android.hal.service.ui.hardware.HardwareCallbacks
import dev.duma.android.hal.service.ui.hardware.HardwareDetail
import dev.duma.android.hal.service.ui.hardware.HardwareDetailScreen
import dev.duma.android.hal.service.ui.hardware.HardwareInitialState
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareScreen
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.HardwareUiState
import dev.duma.android.hal.service.ui.hardware.LocalHardwareInitial
import dev.duma.android.hal.service.ui.onboarding.OnboardingScreen
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.preview.AccessDetailPreviewContent
import dev.duma.android.hal.service.ui.preview.AccessPreviewContent
import dev.duma.android.hal.service.ui.preview.ConnectionsPreviewContent
import dev.duma.android.hal.service.ui.preview.OverviewPreviewContent
import dev.duma.android.hal.service.ui.preview.SettingsPreviewContent
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.preview.PreviewConnections
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.settings.HowToContent
import dev.duma.android.hal.service.ui.settings.SettingsCallbacks
import dev.duma.android.hal.service.ui.settings.SettingsScreen
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Test

/**
 * Every screen with a simulated bottom taskbar (Sunmi FLEX 3: 74 px, 204 dpi, ~29 dp, swallows touches): the
 * bottom actions must sit above the red strip. PNGs carry the `-inset` suffix.
 */
class InsetsScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone
    private val flex3 = ScreenshotDevice.Flex3
    private val bar = 74
    private val shell = ShellUiState(OverviewService.Running)

    private fun cap(name: String, device: ScreenshotDevice, content: @Composable () -> Unit) =
        captureScreen(name, device, navBarPx = bar, content = content)

    private fun both(name: String, content: @Composable () -> Unit) {
        cap(name, phone, content)
        cap(name, flex3, content)
    }

    private fun hw() = FakeHardware(ApplicationProvider.getApplicationContext<Context>()).apply { fullDevice() }

    @Test fun onboarding() = both("onboarding") {
        OnboardingScreen(SettingsViewModel.map(PreviewHalState.setupNeeded, PreviewHalState.about), {}, {}, {})
    }

    @Test fun diagnostics() = both("diagnostics") { DiagnosticsScreen(DiagnosticsViewModel.mapFor(PreviewHalState.running), DiagnosticsCallbacks()) }

    @Test fun settings() {
        cap("settings-hub", phone) { SettingsPreviewContent() }
        cap("settings", phone) { SettingsPreviewContent(SettingsGroup.DeviceSetup, PreviewHalState.setupNeeded) }
        cap("settings", flex3) { SettingsPreviewContent(SettingsGroup.Security) }
    }

    @Test fun restrictedSheetContent() = cap("restricted-sheet", phone) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
        Box(Modifier.fillMaxSize(), androidx.compose.ui.Alignment.BottomCenter) {
            androidx.compose.material3.Surface(Modifier.fillMaxWidth()) {
                HowToContent(SetupRow.Overlay, "dev.duma.android.hal.service", {})
            }
        }
    }

    /** The bottom NavigationBar's container fills behind the system navigation bar inset (light and dark). */
    @Test fun navigationBarFillsBehindInset() {
        for (dark in listOf(false, true)) {
            captureScreen("overview-navbar-fill", phone, dark = dark, navBarPx = bar) { OverviewPreviewContent(PreviewHalState.running) }
        }
    }

    @Test fun overview() = both("overview") { OverviewPreviewContent(PreviewHalState.running) }

    @Test fun connections() = both("connections") { ConnectionsPreviewContent() }

    @Test fun serverSettings() = both("server-settings") {
        ServerSettingsScreen(
            ConnectionsMapper.serverState(PreviewConnections.formLan, PreviewConnections.serverSaved, false),
            shell, ShellCallbacks(), ServerSettingsCallbacks(),
        )
    }

    @Test fun access() {
        cap("tokens", phone) { AccessPreviewContent() }
        cap("tokens-wide", flex3) { AccessPreviewContent(wide = true, selected = AccessRef.Token(1)) }
        cap("requests-wide", flex3) { AccessPreviewContent(AccessTab.Requests, wide = true) }
        cap("token-detail", phone) { AccessDetailPreviewContent(AccessRef.Token(3)) }
    }

    @Composable
    private fun HardwareMain(tab: HardwareTab, wide: Boolean) {
        val h = hw()
        val state = HardwareUiState(true, h.mapper.readLists())
        val ref = if (wide) { if (tab == HardwareTab.Plugins) HardwareRef.Plugin("sunmi.printer") else HardwareRef.Interface("printer") } else null
        val detail = when (ref) {
            is HardwareRef.Plugin -> HardwareDetail.Plugin(h.mapper.readPlugin(ref.id))
            is HardwareRef.Interface -> HardwareDetail.Interface(h.mapper.readInterface(ref.id))
            null -> HardwareDetail.None
        }
        CompositionLocalProvider(LocalHardwareInitial provides HardwareInitialState()) {
            HalMainScaffold(MainDestination.Hardware, shell, ShellCallbacks()) { pad ->
                HardwareScreen(tab, state, detail, ref, wide, HardwareCallbacks(), pad)
            }
        }
    }

    @Test fun hardware() {
        cap("hardware-plugins", phone) { HardwareMain(HardwareTab.Plugins, false) }
        cap("hardware-plugins-wide", flex3) { HardwareMain(HardwareTab.Plugins, true) }
        cap("hardware-interfaces-wide", flex3) { HardwareMain(HardwareTab.Interfaces, true) }
        cap("hardware-plugin-page", phone) {
            val h = hw()
            HardwareDetailScreen(
                HardwareDetail.Plugin(h.mapper.readPlugin("sunmi.printer")), HardwareUiState(true, h.mapper.readLists()),
                shell, ShellCallbacks(), HardwareCallbacks(),
            )
        }
    }
}
