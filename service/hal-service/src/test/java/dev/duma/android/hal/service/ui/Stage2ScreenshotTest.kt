package dev.duma.android.hal.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.permissions.PermissionRow
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsCallbacks
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsScreen
import dev.duma.android.hal.service.ui.diagnostics.DiagnosticsViewModel
import dev.duma.android.hal.service.ui.onboarding.OnboardingScreen
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.preview.OverviewPreviewContent
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.settings.HowToContent
import dev.duma.android.hal.service.ui.settings.SettingsCallbacks
import dev.duma.android.hal.service.ui.settings.SettingsScreen
import dev.duma.android.hal.service.ui.settings.SettingsViewModel
import dev.duma.android.hal.service.ui.shell.ComingSoonScreen
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.preview.SettingsPreviewContent
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.shell.StopDialogPreview
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Test
import java.util.TimeZone

/** Stage 2 screens and states: Overview, Settings, onboarding, diagnostics, stop dialog, placeholders. */
class Stage2ScreenshotTest : ComposeScreenshotTest("") {

    private val phone = ScreenshotDevice.Phone

    private fun overview(name: String, s: HalSnapshot, devices: List<ScreenshotDevice> = listOf(phone), both: Boolean = true) {
        for (d in devices) for (dark in if (both) listOf(false, true) else listOf(false)) {
            captureScreen("overview-$name", d, dark) { OverviewPreviewContent(s) }
        }
    }

    @Test fun overviewRunning() = overview("running", PreviewHalState.running, listOf(phone, ScreenshotDevice.Flex3, ScreenshotDevice.Pos))

    @Test fun overviewRunningTall() = captureScreen("overview-running-tall", ScreenshotDevice.PhoneTall) { OverviewPreviewContent() }

    @Test fun overviewAllGood() = overview("all-good", PreviewHalState.allGood, listOf(phone, ScreenshotDevice.Flex3), both = false)

    @Test fun overviewStopped() = overview("stopped", PreviewHalState.stopped, listOf(phone, ScreenshotDevice.Flex3))

    @Test fun overviewStarting() = overview("starting", PreviewHalState.starting)

    @Test fun overviewFailed() = overview("failed", PreviewHalState.failed)

    @Test fun overviewStoppedUnexpectedly() = overview("stopped-unexpectedly", PreviewHalState.stoppedUnexpectedly, listOf(phone, ScreenshotDevice.Pos))

    @Test fun overviewLan() = overview("lan", PreviewHalState.lan, listOf(phone, ScreenshotDevice.Flex3))

    @Test fun overviewSetupNeeded() = overview("setup-needed", PreviewHalState.setupNeeded, both = false)

    @Test fun stopDialog() {
        for (dark in listOf(false, true)) captureScreen("stop-dialog", phone, dark) {
            Box { OverviewPreviewContent(); StopDialogPreview() }
        }
        captureScreen("stop-dialog", ScreenshotDevice.Pos) { Box { OverviewPreviewContent(); StopDialogPreview() } }
    }

    @Composable
    private fun Settings(s: HalSnapshot, group: SettingsGroup?, highlight: SetupRow? = null) =
        SettingsPreviewContent(group, s, highlight = highlight)

    @Test fun settingsSetupNeeded() {
        for (dark in listOf(false, true)) captureScreen("settings-setup-needed", phone, dark) { Settings(PreviewHalState.setupNeeded, SettingsGroup.DeviceSetup) }
        captureScreen("settings-setup-needed", ScreenshotDevice.Pos) { Settings(PreviewHalState.setupNeeded, SettingsGroup.DeviceSetup) }
    }

    @Test fun settingsAllowed() {
        captureScreen("settings-allowed", phone) { Settings(PreviewHalState.allGood, SettingsGroup.DeviceSetup) }
        captureScreen("settings-allowed", phone, dark = true) { Settings(PreviewHalState.allGood, SettingsGroup.DeviceSetup) }
    }

    @Test fun settingsRestrictedSheet() {
        captureScreen("settings-restricted", phone) { Settings(PreviewHalState.restricted, SettingsGroup.DeviceSetup) }
        for (d in listOf(ScreenshotDevice.Flex3, phone)) captureScreen("settings-restricted-sheet", d) {
            Box(Modifier.fillMaxSize()) {
                SettingsPreviewContent(SettingsGroup.DeviceSetup, PreviewHalState.restricted)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp), bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp)),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
                            HowToContent(SetupRow.Overlay, "dev.duma.android.hal.service", {}, Modifier.fillMaxWidth(if (d == phone) 1f else 0.42f))
                        }
                    }
                }
            }
        }
    }

    @Test fun settingsPermissions() {
        val host = "dev.duma.android.hal.service"
        val bundle = "dev.duma.android.hal.plugins.mlkit"
        fun usb(name: String, owner: String, state: PermissionState) = PermissionRow(
            "usb:$name", owner, "HAL Service", "usb", name, setOf(name), listOf(name), "usb", true, state, false,
        )
        val rows = listOf(
            PermissionRow("camera", host, "HAL Service", "android.permission.CAMERA", "Aparat",
                setOf("zx"), listOf("ZXing-C++"), "camera_scan", false, PermissionState.Granted, false),
            usb("Newland CEM200", host, PermissionState.Granted),
            usb("Sunmi SS2222", host, PermissionState.Denied),
            usb("Sunmi Card", host, PermissionState.TimedOut),
            PermissionRow("bundle:camera", bundle, "ML Kit Scanner", "android.permission.CAMERA", "Aparat",
                setOf("ml"), listOf("ML Kit"), "camera_scan", false, PermissionState.Missing, false),
        )
        val good = PreviewHalState.allGood
        val sample = good.copy(device = good.device.copy(permissions = rows))
        captureScreen("settings-permissions", phone, locale = "pl") {
            Settings(sample, SettingsGroup.DeviceSetup)
        }
        captureScreen("settings-missing", phone, locale = "pl", beforeCapture = {
            rule.onNodeWithText("Brakujące 3").performClick()
            rule.onNodeWithText("Newland CEM200").assertDoesNotExist()
            rule.onNodeWithText("Sunmi Card").performClick()
            rule.onNodeWithText(host, substring = true).assertExists()
        }) { Settings(sample, SettingsGroup.DeviceSetup) }
        val waiting = rows.map { row ->
            when (row.state) {
                PermissionState.Denied -> row.copy(state = PermissionState.Pending)
                PermissionState.TimedOut, PermissionState.Missing -> row.copy(state = PermissionState.Queued)
                else -> row
            }
        }
        captureScreen("settings-queued", ScreenshotDevice.PhoneTall, locale = "pl", fontScale = 1.35f) {
            Settings(good.copy(device = good.device.copy(permissions = waiting)), SettingsGroup.DeviceSetup)
        }
        captureScreen("setup-permissions", phone, locale = "pl") {
            OnboardingScreen(SettingsViewModel.map(sample, PreviewHalState.about), {}, {}, {})
        }
        captureScreen("settings-permissions", ScreenshotDevice.Pos, dark = true, locale = "pl") {
            Settings(sample, SettingsGroup.DeviceSetup)
        }
    }

    @Test fun settingsHighlight() = captureScreen("settings-highlight", phone) { Settings(PreviewHalState.setupNeeded, SettingsGroup.DeviceSetup, SetupRow.KeyboardFilter) }

    @Test fun onboarding() {
        for (dark in listOf(false, true)) captureScreen("onboarding", phone, dark) {
            OnboardingScreen(SettingsViewModel.map(PreviewHalState.setupNeeded, PreviewHalState.about), {}, {}, {})
        }
        captureScreen("onboarding", ScreenshotDevice.Pos) {
            OnboardingScreen(SettingsViewModel.map(PreviewHalState.setupNeeded, PreviewHalState.about), {}, {}, {})
        }
        captureScreen("onboarding-done", phone) {
            OnboardingScreen(SettingsViewModel.map(PreviewHalState.allGood, PreviewHalState.about), {}, {}, {})
        }
    }

    @Test fun diagnostics() {
        val vm = { DiagnosticsViewModel.mapFor(PreviewHalState.running) }
        for (dark in listOf(false, true)) captureScreen("diagnostics", phone, dark) { DiagnosticsScreen(vm(), DiagnosticsCallbacks()) }
    }

    @Test fun comingSoon() {
        captureScreen("coming-soon-hardware", phone) {
            HalMainScaffold(MainDestination.Hardware, ShellUiState(OverviewMapper.map(PreviewHalState.running).service, true), ShellCallbacks()) { pad ->
                ComingSoonScreen(MainDestination.Hardware, pad)
            }
        }
        captureScreen("coming-soon-hardware", ScreenshotDevice.Flex3) {
            HalMainScaffold(MainDestination.Hardware, ShellUiState(OverviewMapper.map(PreviewHalState.running).service, true), ShellCallbacks()) { pad ->
                ComingSoonScreen(MainDestination.Hardware, pad)
            }
        }
    }
}

