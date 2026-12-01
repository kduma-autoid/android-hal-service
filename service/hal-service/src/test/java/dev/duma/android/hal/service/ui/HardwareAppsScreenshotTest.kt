package dev.duma.android.hal.service.ui

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.plugin.BundleErrorKind
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.ss2222
import dev.duma.android.hal.service.ui.hardware.FakePlugin
import dev.duma.android.hal.service.ui.hardware.HardwareCallbacks
import dev.duma.android.hal.service.ui.hardware.HardwareDetail
import dev.duma.android.hal.service.ui.hardware.HardwareDetailScreen
import dev.duma.android.hal.service.ui.hardware.HardwareInitialState
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareScreen
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.HardwareUiState
import dev.duma.android.hal.service.ui.hardware.LocalHardwareInitial
import dev.duma.android.hal.service.ui.hardware.PluginFilter
import dev.duma.android.hal.service.ui.hardware.method
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import org.junit.Test

/** Stage 7: the state of external plugin bundle apps in Hardware (list section and plugin About). */
class HardwareAppsScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone
    private val shell = ShellUiState(OverviewService.Running)

    private fun c(pkg: String, svc: String = "PluginService") = ComponentName(pkg, "$pkg.$svc")

    private fun hw(configure: FakeHardware.() -> Unit) =
        FakeHardware(ApplicationProvider.getApplicationContext<Context>()).apply {
            builtIn(ss2222())
            external(
                FakePlugin("vendor.dymo", "Dymo scale", groups = listOf(dev.duma.android.hal.contract.DescriptorGroup(methods = listOf(method("vendor.dymo.read"))))),
                "com.vendor.dymo",
            )
            registry.bundleStates.discovered(c("com.vendor.dymo"), "vendor.dymo", "Dymo plugin app", "2.4.0")
            registry.bundleStates.connected(c("com.vendor.dymo"))
            configure()
        }

    @Composable
    private fun Main(h: FakeHardware, filter: PluginFilter = PluginFilter.All) {
        CompositionLocalProvider(LocalHardwareInitial provides HardwareInitialState(filter = filter)) {
            HalMainScaffold(MainDestination.Hardware, shell, ShellCallbacks()) { padding ->
                HardwareScreen(HardwareTab.Plugins, HardwareUiState(true, h.mapper.readLists()), HardwareDetail.None, null, false, HardwareCallbacks(), padding)
            }
        }
    }

    private fun both(name: String, content: @Composable () -> Unit) {
        for (dark in listOf(false, true)) captureScreen(name, phone, dark) { content() }
    }

    @Test fun connecting() {
        val h = hw {
            val t = registry.bundleStates
            t.discovered(c("com.vendor.zebra"), "vendor.zebra", "Zebra plugin app", "1.0.3")
            t.connecting(c("com.vendor.zebra"))
        }
        both("hw-apps-connecting") { Main(h) }
    }

    @Test fun failed() {
        val h = hw {
            val t = registry.bundleStates
            t.discovered(c("com.vendor.zebra"), "vendor.zebra", "Zebra plugin app", "1.0.3")
            t.connecting(c("com.vendor.zebra"))
            t.failed(c("com.vendor.zebra"), BundleErrorKind.BindDenied, "Not allowed to bind to service Intent { act=dev.duma.android.hal.HARDWARE_PLUGIN }")
            t.discovered(c("com.vendor.empty"), null, "Labels plugin app", "0.9")
            t.discovered(c("com.vendor.scan"), "vendor.scan", "Scanner plugin app", "3.0.0")
            t.failed(c("com.vendor.scan"), BundleErrorKind.NotKept)
        }
        both("hw-apps-failed") { Main(h, PluginFilter.Issues) }
        both("hw-apps-all") { Main(h) }
    }

    @Test fun pluginDetailShowsItsApp() {
        val h = hw { }
        val ref = HardwareRef.Plugin("vendor.dymo")
        captureScreen("hw-apps-plugin-detail", phone) {
            HardwareDetailScreen(HardwareDetail.Plugin(h.mapper.readPlugin(ref.id)), HardwareUiState(true, h.mapper.readLists()), shell, ShellCallbacks(), HardwareCallbacks())
        }
    }

    /** A bundle app with 12 services, one rejected for a duplicate id: list summary and a sibling plugin's own state. */
    @Test fun partialBundle() {
        val h = hw {
            external(
                FakePlugin("sunmi.scanner.ss2222", "SS2222 USB Scanner", groups = listOf(dev.duma.android.hal.contract.DescriptorGroup(methods = listOf(method("sunmi.scanner.ss2222.scan"))))),
                "dev.duma.android.hal.plugins.sunmi",
            )
            val t = registry.bundleStates
            for (i in 1..11) {
                val comp = c("dev.duma.android.hal.plugins.sunmi", "S$i")
                t.discovered(comp, if (i == 1) "sunmi.scanner.ss2222" else "sunmi.p$i", "Sunmi plugins", "1.2.0")
                t.connected(comp)
            }
            val demo = c("dev.duma.android.hal.plugins.sunmi", "Demo")
            t.discovered(demo, "sunmi.scanner", "Sunmi plugins", "1.2.0")
            t.failed(demo, BundleErrorKind.NotKept)
        }
        both("hw-apps-partial") { Main(h) }
        captureScreen("hw-apps-partial-detail", phone) {
            HardwareDetailScreen(HardwareDetail.Plugin(h.mapper.readPlugin("sunmi.scanner.ss2222")), HardwareUiState(true, h.mapper.readLists()), shell, ShellCallbacks(), HardwareCallbacks())
        }
    }
}
