package dev.duma.android.hal.service.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.ui.access.AccessCallbacks
import dev.duma.android.hal.service.ui.access.AccessScreen
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.access.TokenMapper
import dev.duma.android.hal.service.ui.access.TokensUiState
import dev.duma.android.hal.service.ui.access.effectiveAccessRef
import dev.duma.android.hal.service.ui.connections.ConnectionsCallbacks
import dev.duma.android.hal.service.ui.connections.ConnectionsScreen
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.definer
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.lightContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.scaleContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.scannerContract
import dev.duma.android.hal.service.ui.hardware.FakePlugin
import dev.duma.android.hal.service.ui.hardware.HardwareCallbacks
import dev.duma.android.hal.service.ui.hardware.HardwareDetail
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareScreen
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.HardwareUiState
import dev.duma.android.hal.service.ui.hardware.contract
import dev.duma.android.hal.service.ui.hardware.method
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.preview.GrantPreviewContent
import dev.duma.android.hal.service.ui.preview.GrantPreviewData
import dev.duma.android.hal.service.ui.preview.OverviewPreviewContent
import dev.duma.android.hal.service.ui.preview.PreviewAccess
import dev.duma.android.hal.service.ui.preview.PreviewConnections
import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.state.InterfaceFact
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import org.junit.Test

/**
 * Screenshots for app store listings (`branding/store/`): a Sunmi terminal with everything working.
 * The variant picks the set: `sunmiStable` draws the release app, `sunmiDevelopment` adds the development-only
 * plugins, the app's own DEV badge and a DEV ribbon.
 */
class StoreScreenshotTest : ComposeScreenshotTest("store") {
    private val shell = ShellUiState(OverviewService.Running)

    private data class P(val id: String, val name: String, val iface: String? = null, val priority: Int = 0)

    private val development = BuildConfig.DEVELOPMENT

    private val stablePlugins = listOf(
        P("sunmi.printerx.printer", "Sunmi: Printer", "printer", 100),
        P("sunmi.scanner.inner", "Sunmi: Scanner (Built-in)", "barcodeScanner", 100),
        P("mlkit.scanner.camera", "ML Kit: Scanner (Camera)", "barcodeScanner", 20),
        P("zxingcpp.scanner.camera", "zxing-cpp: Scanner (Camera)", "barcodeScanner", 10),
        P("dymo.m10", "Dymo M10: USB Scale", "scale"),
        P("msr605x", "MSR605X: Magnetic Card Reader/Writer", "magneticCardReader"),
        P("sunmi.led", "Sunmi: Status Light (Built-in)", "light"),
        P("sunmi.nfc", "Sunmi: NFC"),
        P("sunmi.screen", "Sunmi: Customer Screen"),
        P("sunmi.drawer", "Sunmi: Cash Drawer"),
        P("sunmi.lcd", "Sunmi: LCD"),
        P("sunmi.device", "Sunmi: TMS (Device)"),
    )

    private val developmentPlugins = listOf(
        P("sunmi.card", "Sunmi: Magnetic Card Reader (FLEX 3, CPad)", "magneticCardReader", 10),
        P("sunmi.scanner.external", "Sunmi: Scanner (External)", "barcodeScanner", 50),
        P("sunmi.docker", "Sunmi: Docker Service"),
        P("sunmi.tms.software", "Sunmi: TMS (Software)"),
        P("sunmi.tms.system", "Sunmi: TMS (System)"),
        P("sunmi.tms.network", "Sunmi: TMS (Network)"),
        P("sunmi.tms.kiosk", "Sunmi: TMS (Kiosk)"),
    )

    private val plugins = if (development) stablePlugins + developmentPlugins else stablePlugins

    private fun providers(iface: String) = plugins.count { it.iface == iface }

    private val snapshot = PreviewHalState.allGood.copy(
        plugins = plugins.map { PluginFact(it.id, it.name, PluginKind.Active, false) },
        interfaces = listOf(
            InterfaceFact("barcodeScanner", "Barcode Scanner", providers("barcodeScanner"), providers("barcodeScanner"), "Sunmi: Scanner (Built-in)"),
            InterfaceFact("light", "Light", 1, 1, "Sunmi: Status Light (Built-in)"),
            InterfaceFact("magneticCardReader", "Magnetic Card Reader", providers("magneticCardReader"), providers("magneticCardReader"), "MSR605X: Magnetic Card Reader/Writer"),
            InterfaceFact("printer", "Printer", 1, 1, "Sunmi: Printer"),
            InterfaceFact("scale", "Scale", 1, 1, "Dymo M10: USB Scale"),
        ),
        tokenCount = 3,
        transportsOn = 7,
        broadcastOn = true,
    )

    private fun hardware() = FakeHardware(ApplicationProvider.getApplicationContext<Context>()).apply {
        keyboardFilterOn = true
        val card = contract("magneticCardReader", listOf(method("magneticCardReader.read", "magneticCardReader")))
        builtIn(definer(printerContract, "Printer"))
        builtIn(definer(scannerContract, "Barcode Scanner"))
        builtIn(definer(scaleContract, "Scale"))
        builtIn(definer(lightContract, "Light"))
        builtIn(definer(card, "Magnetic Card Reader"))
        plugins.forEach { p ->
            builtIn(
                FakePlugin(
                    p.id, p.name,
                    groups = listOf(DescriptorGroup(methods = listOf(method("${p.id}.status")))),
                    binds = listOfNotNull(p.iface?.let { InterfaceBinding(it, p.priority, if (it == "printer") listOf("escpos", "tspl", "image", "cut") else emptyList()) }),
                ),
            )
        }
    }

    @Composable
    private fun Hardware(wide: Boolean) {
        val h = hardware()
        val ref = HardwareRef.Interface("barcodeScanner").takeIf { wide }
        val detail = if (wide) HardwareDetail.Interface(h.mapper.readInterface("barcodeScanner")) else HardwareDetail.None
        HalMainScaffold(MainDestination.Hardware, shell, ShellCallbacks()) { pad ->
            HardwareScreen(HardwareTab.Interfaces, HardwareUiState(true, h.mapper.readLists()), detail, ref, wide, HardwareCallbacks(), pad)
        }
    }

    @Composable
    private fun Connections() = HalMainScaffold(MainDestination.Connections, shell, ShellCallbacks()) { pad ->
        ConnectionsScreen(PreviewConnections.state(broadcastOn = true), ConnectionsCallbacks(), pad)
    }

    @Composable
    private fun Access(wide: Boolean) {
        val tokens = TokensUiState.Ready(TokenMapper.list(PreviewAccess.tokenEntities.filter { it.clientId != "dev-portal-test" }, PreviewAccess.NOW))
        val ref = effectiveAccessRef(AccessTab.Tokens, null, tokens, PreviewAccess.requests, RequestFilter.All)
        HalMainScaffold(MainDestination.Access, shell, ShellCallbacks()) { pad ->
            AccessScreen(AccessTab.Tokens, tokens, PreviewAccess.requests, RequestFilter.All, ref.takeIf { wide }, wide, PreviewAccess.NOW, AccessCallbacks(), pad)
        }
    }

    private fun shot(name: String, device: ScreenshotDevice, wide: Boolean, content: @Composable () -> Unit) =
        captureScreen(name, device) {
            Box(Modifier.fillMaxSize()) {
                content()
                if (development) DevRibbon(bottom = wide)
            }
        }

    /**
     * Diagonal DEV ribbon in a right-hand corner, in the colours of the icon band. It keeps clear of the app bar
     * actions: portrait has it just below the settings button, landscape (Stop button up there) at the bottom.
     */
    @Composable
    private fun BoxScope.DevRibbon(bottom: Boolean) {
        val width = 280.dp
        val height = 52.dp
        val fromCorner = 64.dp
        val x = width / 2 - fromCorner
        val y = fromCorner - height / 2
        Box(
            Modifier
                .align(if (bottom) Alignment.BottomEnd else Alignment.TopEnd)
                .offset(x, if (bottom) -y else y)
                .rotate(if (bottom) -45f else 45f)
                .requiredSize(width, height)
                .shadow(8.dp)
                .background(Color(0xFFFFD43B))
                // Dark stripes just inside both edges, so the band stands out on light and grey screens alike.
                .padding(vertical = 4.dp)
                .border(width = 2.dp, color = Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center,
        ) {
            Text("DEV", color = Color(0xFF1A1A1A), fontWeight = FontWeight.Black, fontSize = 30.sp, letterSpacing = 6.sp)
        }
    }

    private fun all(device: ScreenshotDevice, wide: Boolean) {
        shot("1-overview", device, wide) { OverviewPreviewContent(snapshot) }
        shot("2-hardware", device, wide) { Hardware(wide) }
        // The short landscape window has room for two permissions without scrolling.
        shot("3-grant", device, wide) { GrantPreviewContent(if (wide) GrantPreviewData.web else GrantPreviewData.app) }
        shot("4-connections", device, wide) { Connections() }
        shot("5-access", device, wide) { Access(wide) }
    }

    @Test fun portrait() = all(ScreenshotDevice.StorePortrait, wide = false)

    @Test fun landscape() = all(ScreenshotDevice.StoreLandscape, wide = true)
}
