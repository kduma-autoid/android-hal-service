package dev.duma.android.hal.service.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.service.ui.hardware.DetailState
import dev.duma.android.hal.service.ui.hardware.FakeHardware
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.SUNMI_PRINTER
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.fullDevice
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.implementationOf
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerImplementations
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.sourceIdOf
import dev.duma.android.hal.service.ui.hardware.ImplementationChoice
import dev.duma.android.hal.service.ui.hardware.HardwareCallbacks
import dev.duma.android.hal.service.ui.hardware.HardwareDetail
import dev.duma.android.hal.service.ui.hardware.HardwareDetailScreen
import dev.duma.android.hal.service.ui.hardware.HardwareInitialState
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareScreen
import dev.duma.android.hal.service.ui.hardware.FakePlugin
import dev.duma.android.hal.service.ui.hardware.method
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.HardwareUiState
import dev.duma.android.hal.service.ui.hardware.InterfaceTab
import dev.duma.android.hal.service.ui.hardware.LocalHardwareInitial
import dev.duma.android.hal.service.ui.hardware.PluginFilter
import dev.duma.android.hal.service.ui.hardware.PluginTab
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.shell.HalMainScaffold
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import org.junit.Test

/** Stage 4: Hardware lists, plugin and interface details, every state, on the real mapper over a fake registry. */
class HardwareScreenshotTest : ComposeScreenshotTest("") {
    private val phone = ScreenshotDevice.Phone
    private val shell = ShellUiState(OverviewService.Running)

    private fun hw(configure: FakeHardware.() -> Unit = { fullDevice() }) =
        FakeHardware(ApplicationProvider.getApplicationContext<Context>()).apply(configure)

    private fun detail(h: FakeHardware, ref: HardwareRef) = when (ref) {
        is HardwareRef.Plugin -> HardwareDetail.Plugin(h.mapper.readPlugin(ref.id))
        is HardwareRef.Interface -> HardwareDetail.Interface(h.mapper.readInterface(ref.id))
    }

    /** List (and, when wide, detail) in the main scaffold. */
    @Composable
    private fun Main(h: FakeHardware, tab: HardwareTab, wide: Boolean, ref: HardwareRef? = null, initial: HardwareInitialState = HardwareInitialState()) {
        val state = HardwareUiState(true, h.mapper.readLists())
        val shown = ref ?: if (wide) {
            if (tab == HardwareTab.Plugins) HardwareRef.Plugin("sunmi.printer") else HardwareRef.Interface("printer")
        } else null
        CompositionLocalProvider(LocalHardwareInitial provides initial) {
            HalMainScaffold(MainDestination.Hardware, shell, ShellCallbacks()) { padding ->
                HardwareScreen(tab, state, shown?.let { detail(h, it) } ?: HardwareDetail.None, shown.takeIf { wide }, wide, HardwareCallbacks(), padding)
            }
        }
    }

    /** A detail page on its own screen (narrow windows). */
    @Composable
    private fun Page(h: FakeHardware, ref: HardwareRef, initial: HardwareInitialState = HardwareInitialState(), stopped: Boolean = false) {
        val state = HardwareUiState(true, h.mapper.readLists())
        CompositionLocalProvider(LocalHardwareInitial provides initial) {
            HardwareDetailScreen(
                if (stopped) when (ref) {
                    is HardwareRef.Plugin -> HardwareDetail.Plugin(DetailState.ServiceStopped)
                    is HardwareRef.Interface -> HardwareDetail.Interface(DetailState.ServiceStopped)
                } else detail(h, ref),
                state, shell, ShellCallbacks(), HardwareCallbacks(),
            )
        }
    }

    private fun both(name: String, device: ScreenshotDevice = phone, locale: String? = null, content: @Composable (Boolean) -> Unit) {
        for (dark in listOf(false, true)) captureScreen(name, device, dark, locale = locale) { content(dark) }
    }

    // ------------------------------------------------------------------ lists

    @Test fun pluginsPhone() {
        val h = hw()
        both("hw-plugins") { Main(h, HardwareTab.Plugins, false) }
        captureScreen("hw-plugins-tall", ScreenshotDevice.PhoneTall) { Main(h, HardwareTab.Plugins, false) }
    }

    @Test fun pluginsWide() {
        val h = hw()
        captureScreen("hw-plugins", ScreenshotDevice.Pos) { Main(h, HardwareTab.Plugins, true) }
        captureScreen("hw-plugins", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Plugins, true) }
        captureScreen("hw-plugins", ScreenshotDevice.Flex3, dark = true) { Main(h, HardwareTab.Plugins, true) }
    }

    @Test fun pluginsFilters() {
        val h = hw()
        for (f in listOf(PluginFilter.Experimental)) {
            captureScreen("hw-plugins-filter-${f.name.lowercase()}", phone) { Main(h, HardwareTab.Plugins, false, initial = HardwareInitialState(filter = f)) }
        }
    }

    @Test fun pluginsFilterNoMatch() {
        val h = hw { builtIn(FakePlugin("only", "Only", groups = listOf(dev.duma.android.hal.contract.DescriptorGroup(methods = listOf(method("only.x")))))) }
        captureScreen("hw-plugins-filter-empty", phone) { Main(h, HardwareTab.Plugins, false, initial = HardwareInitialState(filter = PluginFilter.Experimental)) }
    }

    @Test fun pluginsStoppedAndEmpty() {
        val h = hw()
        both("hw-stopped") {
            HalMainScaffold(MainDestination.Hardware, ShellUiState(OverviewService.Stopped), ShellCallbacks()) { padding ->
                HardwareScreen(HardwareTab.Plugins, HardwareUiState(true, null), HardwareDetail.None, null, false, HardwareCallbacks(), padding)
            }
        }
        captureScreen("hw-stopped", ScreenshotDevice.Pos) {
            HalMainScaffold(MainDestination.Hardware, ShellUiState(OverviewService.Stopped), ShellCallbacks()) { padding ->
                HardwareScreen(HardwareTab.Plugins, HardwareUiState(true, null), HardwareDetail.None, null, true, HardwareCallbacks(), padding)
            }
        }
        val empty = FakeHardware(ApplicationProvider.getApplicationContext())
        captureScreen("hw-plugins-empty", phone) { Main(empty, HardwareTab.Plugins, false) }
        captureScreen("hw-interfaces-empty", phone) { Main(empty, HardwareTab.Interfaces, false) }
        captureScreen("hw-empty", ScreenshotDevice.Flex3) { Main(empty, HardwareTab.Interfaces, true) }
    }

    @Test fun interfaces() {
        val h = hw()
        both("hw-interfaces") { Main(h, HardwareTab.Interfaces, false) }
        captureScreen("hw-interfaces", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Interfaces, true) }
        captureScreen("hw-interfaces", ScreenshotDevice.Pos) { Main(h, HardwareTab.Interfaces, true) }
        captureScreen("hw-interfaces", ScreenshotDevice.Flex3, dark = true) { Main(h, HardwareTab.Interfaces, true) }
    }

    @Test fun interfacesPolish() {
        val h = hw()
        captureScreen("hw-interfaces", phone, locale = "pl") { Main(h, HardwareTab.Interfaces, false) }
        captureScreen("hw-plugins", phone, locale = "pl") { Main(h, HardwareTab.Plugins, false) }
    }

    // ------------------------------------------------------------------ plugin detail

    private val ss2222 = HardwareRef.Plugin("sunmi.scanner.ss2222")

    @Test fun pluginSs2222() {
        val h = hw { fullDevice(); keyboardFilterOn = true }
        both("hw-plugin-ss2222") { Page(h, ss2222) }
        captureScreen("hw-plugin-ss2222", ScreenshotDevice.Pos) { Main(h, HardwareTab.Plugins, true, ss2222) }
        captureScreen("hw-plugin-ss2222", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Plugins, true, ss2222) }
        captureScreen("hw-plugin-ss2222-tall", ScreenshotDevice.PhoneTall) { Page(h, ss2222) }
    }

    private val impl = HardwareRef.Plugin(SUNMI_PRINTER)

    @Test fun pluginImplementation() {
        val h = hw { printerImplementations() }
        both("hw-plugin-impl") { Page(h, impl) }
        captureScreen("hw-plugin-impl", ScreenshotDevice.Pos) { Main(h, HardwareTab.Plugins, true, impl) }
        captureScreen("hw-plugin-impl", phone, locale = "pl") { Page(h, impl) }
    }

    /** The user pinned the bundle, which then failed: the banner, the error and the hint all show. */
    @Test fun pluginImplementationPreferredFailed() {
        val bundle = implementationOf(19, 19)
        val h = hw {
            builtIn(implementationOf(17, 17)); external(bundle, "com.sunmi.bundle"); appEmbedded(implementationOf(21, 21), "com.example.pos")
            mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Specific(sourceIdOf("com.sunmi.bundle", bundle)))
            registry.externalFailed(bundle, "binding died")
        }
        both("hw-plugin-impl-failed") { Page(h, impl) }
        captureScreen("hw-plugin-impl-failed", ScreenshotDevice.Pos) { Main(h, HardwareTab.Plugins, true, impl) }
        captureScreen("hw-plugin-impl-failed", phone, locale = "pl") { Page(h, impl) }
    }

    /** The pinned bundle was uninstalled: its row stays, selected, as "Not installed". */
    @Test fun pluginImplementationPinGone() {
        val bundle = implementationOf(19, 19)
        val h = hw {
            builtIn(implementationOf(17, 17)); external(bundle, "com.sunmi.bundle"); appEmbedded(implementationOf(21, 21), "com.example.pos")
            mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Specific(sourceIdOf("com.sunmi.bundle", bundle)))
            registry.unregisterExternal(bundle)
        }
        captureScreen("hw-plugin-impl-gone", phone) { Page(h, impl) }
        captureScreen("hw-plugin-impl-gone", phone, locale = "pl") { Page(h, impl) }
    }

    @Test fun pluginSs2222Tabs() {
        val h = hw { fullDevice(); keyboardFilterOn = true }
        captureScreen("hw-plugin-ss2222-methods", phone) { Page(h, ss2222, HardwareInitialState(pluginTab = PluginTab.Methods, expanded = listOf("sunmi.scanner.ss2222.getStatus"))) }
        captureScreen("hw-plugin-ss2222-methods", phone, dark = true) { Page(h, ss2222, HardwareInitialState(pluginTab = PluginTab.Methods, expanded = listOf("sunmi.scanner.ss2222.getStatus"))) }
        captureScreen("hw-plugin-ss2222-events", phone) { Page(h, ss2222, HardwareInitialState(pluginTab = PluginTab.Events)) }
        captureScreen("hw-plugin-ss2222-interfaces", phone) { Page(h, ss2222, HardwareInitialState(pluginTab = PluginTab.Interfaces)) }
        captureScreen("hw-plugin-ss2222-methods", ScreenshotDevice.Pos) { Main(h, HardwareTab.Plugins, true, ss2222, HardwareInitialState(pluginTab = PluginTab.Methods, expanded = listOf("sunmi.scanner.ss2222.getStatus"))) }
    }

    @Test fun pluginKeyboardFilterOffAndPartialExperimental() {
        val h = hw()
        val card = HardwareRef.Plugin("sunmi.card")
        both("hw-plugin-card") { Page(h, card) }
        captureScreen("hw-plugin-msr605x", phone) { Page(h, HardwareRef.Plugin("msr605x")) }
    }

    @Test fun pluginExperimental() {
        val h = hw()
        both("hw-plugin-kiosk-on") { Page(h, HardwareRef.Plugin("sunmi.kiosk")) }
        captureScreen("hw-plugin-lab-off", phone) { Page(h, HardwareRef.Plugin("sunmi.lab")) }
    }

    @Test fun pluginUnsupportedAndNotConnected() {
        val h = hw()
        both("hw-plugin-unsupported") { Page(h, HardwareRef.Plugin("sunmi.nfc")) }
        captureScreen("hw-plugin-not-connected", phone) { Page(h, HardwareRef.Plugin("serial.scale")) }
    }

    @Test fun pluginInterfacesTab() {
        val h = hw()
        captureScreen("hw-plugin-printer-interfaces", phone) { Page(h, HardwareRef.Plugin("sunmi.printer"), HardwareInitialState(pluginTab = PluginTab.Interfaces)) }
        captureScreen("hw-plugin-printer-interfaces", phone, dark = true) { Page(h, HardwareRef.Plugin("sunmi.printer"), HardwareInitialState(pluginTab = PluginTab.Interfaces)) }
        captureScreen("hw-plugin-definer", phone) { Page(h, HardwareRef.Plugin("interface.printer")) }
    }

    @Test fun pluginBulkMethods() {
        val h = hw()
        val bulk = HardwareRef.Plugin("bulk.reader")
        val open = listOf("bulk.reader.session.op20", "bulk.reader.session.op12")
        captureScreen("hw-plugin-bulk-methods", phone) { Page(h, bulk, HardwareInitialState(pluginTab = PluginTab.Methods)) }
        captureScreen("hw-plugin-bulk-methods-open", phone) { Page(h, bulk, HardwareInitialState(pluginTab = PluginTab.Methods, expanded = open)) }
        captureScreen("hw-plugin-bulk-methods-query", phone) { Page(h, bulk, HardwareInitialState(pluginTab = PluginTab.Methods, query = "op1")) }
        captureScreen("hw-plugin-bulk-methods", phone, dark = true) { Page(h, bulk, HardwareInitialState(pluginTab = PluginTab.Methods)) }
        captureScreen("hw-plugin-bulk-methods", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Plugins, true, bulk, HardwareInitialState(pluginTab = PluginTab.Methods, expanded = open)) }
    }

    @Test fun pluginErrors() {
        val h = hw()
        captureScreen("hw-plugin-notfound", phone) { Page(h, HardwareRef.Plugin("does.not.exist")) }
        captureScreen("hw-plugin-stopped", phone) { Page(h, ss2222, stopped = true) }
        captureScreen("hw-interface-notfound", phone) { Page(h, HardwareRef.Interface("nope")) }
        captureScreen("hw-interface-notfound", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Interfaces, true, HardwareRef.Interface("nope")) }
    }

    // ------------------------------------------------------------------ interface detail

    private val printer = HardwareRef.Interface("printer")

    @Test fun interfacePrinter() {
        val h = hw()
        both("hw-interface-printer") { Page(h, printer) }
        captureScreen("hw-interface-printer", ScreenshotDevice.Pos) { Main(h, HardwareTab.Interfaces, true, printer) }
        captureScreen("hw-interface-printer", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Interfaces, true, printer) }
        captureScreen("hw-interface-printer", phone, locale = "pl") { Page(h, printer) }
        captureScreen("hw-interface-printer-large-font", phone, fontScale = 1.5f) { Page(h, printer) }
    }

    @Test fun interfacePrinterMethods() {
        val h = hw()
        captureScreen("hw-interface-printer-methods", phone) { Page(h, printer, HardwareInitialState(interfaceTab = InterfaceTab.Methods, expanded = listOf("printer.printZpl"))) }
        captureScreen("hw-interface-scanner-events", phone) { Page(h, HardwareRef.Interface("barcodeScanner"), HardwareInitialState(interfaceTab = InterfaceTab.Events)) }
    }

    @Test fun interfaceLightNoProvider() {
        val h = hw()
        both("hw-interface-light") { Page(h, HardwareRef.Interface("light")) }
        captureScreen("hw-interface-light", ScreenshotDevice.Flex3) { Main(h, HardwareTab.Interfaces, true, HardwareRef.Interface("light")) }
        val none = hw { builtIn(FakeHardware.definer(FakeHardware.lightContract, "Light")) }
        captureScreen("hw-interface-light-no-providers", phone) { Page(none, HardwareRef.Interface("light")) }
    }

    @Test fun interfaceExperimentalProvider() {
        val h = hw {
            builtIn(FakeHardware.definer(FakeHardware.lightContract, "Light"))
            builtIn(FakePlugin("exp.light", "Experimental Light", experimental = true, binds = listOf(dev.duma.android.hal.contract.InterfaceBinding("light", 100))))
            builtIn(FakePlugin("std.light", "Standard Light", binds = listOf(dev.duma.android.hal.contract.InterfaceBinding("light", 1))))
        }
        captureScreen("hw-interface-light-experimental", phone) { Page(h, HardwareRef.Interface("light")) }
    }
}
