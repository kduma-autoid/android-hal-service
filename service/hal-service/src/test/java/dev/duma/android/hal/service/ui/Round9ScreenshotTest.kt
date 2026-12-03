package dev.duma.android.hal.service.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.fullDevice
import dev.duma.android.hal.service.ui.hardware.HardwareCallbacks
import dev.duma.android.hal.service.ui.hardware.HardwareDetail
import dev.duma.android.hal.service.ui.hardware.HardwareInitialState
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareScreen
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.HardwareUiState
import dev.duma.android.hal.service.ui.hardware.LocalHardwareInitial
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.preview.AccessPreviewContent
import dev.duma.android.hal.service.ui.preview.OverviewPreviewContent
import dev.duma.android.hal.service.ui.preview.PreviewAccess
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.preview.SettingsPreviewContent
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason
import org.junit.Test

/**
 * Round 9, in Polish and dark like the R9 mockups: the centred stopped hero, the Overview with the demo row and no
 * attention card, Hardware by severity (sections, groups), Access with the policies link, the Settings hub and its
 * two-pane form. Compare with `.context/ui-review/screens/round9/R9-*.png`.
 */
class Round9ScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone
    private val tablet = ScreenshotDevice.Pos
    private val pl = "pl"

    private fun cap(name: String, device: ScreenshotDevice = phone, dark: Boolean = true, locale: String? = pl, content: @Composable () -> Unit) =
        captureScreen("r9-$name", device, dark, locale = locale, content = content)

    private fun hw() = FakeHardware(ApplicationProvider.getApplicationContext<Context>()).apply { fullDevice() }

    @Composable
    private fun Hardware(tab: HardwareTab, wide: Boolean, initial: HardwareInitialState = HardwareInitialState()) {
        val h = hw()
        val state = HardwareUiState(true, h.mapper.readLists())
        val ref = if (wide) { if (tab == HardwareTab.Plugins) HardwareRef.Plugin("sunmi.printer") else HardwareRef.Interface("printer") } else null
        val detail = when (ref) {
            is HardwareRef.Plugin -> HardwareDetail.Plugin(h.mapper.readPlugin(ref.id))
            is HardwareRef.Interface -> HardwareDetail.Interface(h.mapper.readInterface(ref.id))
            null -> HardwareDetail.None
        }
        CompositionLocalProvider(LocalHardwareInitial provides initial) {
            HalMainScaffold(MainDestination.Hardware, ShellUiState(OverviewService.Running), ShellCallbacks()) { padding ->
                HardwareScreen(tab, state, detail, ref, wide, HardwareCallbacks(), padding)
            }
        }
    }

    // ------------------------------------------------------------------ 1. stopped hero

    @Test fun stoppedByUser() {
        cap("01-overview-stopped", phone) { OverviewPreviewContent(PreviewHalState.stoppedByUser) }
        cap("02-overview-stopped", tablet) { OverviewPreviewContent(PreviewHalState.stoppedByUser) }
        cap("01-overview-stopped", phone, dark = false, locale = null) { OverviewPreviewContent(PreviewHalState.stoppedByUser) }
    }

    @Test fun stoppedUnexpectedlyStartingAndFailed() {
        cap("V-stopped-unexpected", phone) { OverviewPreviewContent(PreviewHalState.stoppedUnexpectedly) }
        cap("V-stopped-unexpected", tablet) { OverviewPreviewContent(PreviewHalState.stoppedUnexpectedly) }
        cap("V-starting", phone) { OverviewPreviewContent(PreviewHalState.starting) }
        cap("V-failed", phone) { OverviewPreviewContent(PreviewHalState.failed) }
    }

    @Test fun stoppedWithPermissionsMissing() {
        // Below the hero only what does not depend on the service: the permissions.
        val s = PreviewHalState.stoppedByUser.copy(device = PreviewHalState.setupNeeded.device)
        cap("V-stopped-permissions", phone) { OverviewPreviewContent(s) }
        cap("V-stopped-permissions", tablet) { OverviewPreviewContent(s) }
    }

    // ------------------------------------------------------------------ 2. running, severity

    @Test fun overviewRunning() {
        cap("03-overview-running", phone) { OverviewPreviewContent(PreviewHalState.allGood) }
        cap("03-overview-running", ScreenshotDevice.Flex3) { OverviewPreviewContent(PreviewHalState.allGood) }
        cap("V-overview-problems", phone) { OverviewPreviewContent(PreviewHalState.problems.copy(device = PreviewHalState.allGood.device)) }
    }

    @Test fun hardware() {
        cap("04-hardware-plugins", phone) { Hardware(HardwareTab.Plugins, false) }
        cap("05-hardware-interfaces", phone) { Hardware(HardwareTab.Interfaces, false) }
        cap("04-hardware-plugins", tablet) { Hardware(HardwareTab.Plugins, true) }
        cap("05-hardware-interfaces", tablet) { Hardware(HardwareTab.Interfaces, true) }
        cap("V-hardware-experimental", phone) {
            Hardware(HardwareTab.Plugins, false, HardwareInitialState(filter = dev.duma.android.hal.service.ui.hardware.PluginFilter.Experimental))
        }
    }

    // ------------------------------------------------------------------ 3. access

    @Test fun access() {
        cap("06-access-tokens", tablet) { AccessPreviewContent(wide = true) }
        cap("06b-access-tokens-empty", tablet) { AccessPreviewContent(tokens = PreviewAccess.noTokens, wide = true) }
        cap("06-access-tokens", phone) { AccessPreviewContent() }
        cap("06-access-requests", tablet) { AccessPreviewContent(AccessTab.Requests, wide = true) }
    }

    // ------------------------------------------------------------------ 5. settings

    @Test fun settings() {
        cap("07-settings-hub", phone) { SettingsPreviewContent() }
        cap("08-settings-security", tablet) { SettingsPreviewContent(SettingsGroup.Security) }
        cap("V-settings-device", phone) { SettingsPreviewContent(SettingsGroup.DeviceSetup, PreviewHalState.setupNeeded) }
        cap("V-settings-widget", phone) { SettingsPreviewContent(SettingsGroup.Widget) }
        cap("V-settings-developer", phone) { SettingsPreviewContent(SettingsGroup.Developer) }
        cap("V-settings-about", phone) { SettingsPreviewContent(SettingsGroup.About) }
        cap("V-settings-hub-stable", phone) { SettingsPreviewContent(development = false) }
    }
}
