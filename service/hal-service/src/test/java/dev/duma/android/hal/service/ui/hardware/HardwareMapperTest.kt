package dev.duma.android.hal.service.ui.hardware

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.SetupCode
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.definer
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.lightContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.SUNMI_PRINTER
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.implementationOf
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerImplementations
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.sourceIdOf
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerProvider
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.printerWith5Providers
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.scaleContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.scannerContract
import dev.duma.android.hal.service.ui.hardware.FakeHardware.Companion.ss2222
import dev.duma.android.hal.routing.SelectionReason
import dev.duma.android.hal.service.ui.state.InterfaceHint
import dev.duma.android.hal.service.ui.state.InterfaceHintKind
import dev.duma.android.hal.service.ui.state.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HardwareMapperTest {
    private lateinit var hw: FakeHardware

    @Before fun setUp() {
        hw = FakeHardware(ApplicationProvider.getApplicationContext<Context>())
    }

    private fun item(id: String) = hw.lists().plugins.items.first { it.id == id }

    // ------------------------------------------------------------------ notices and setup codes

    private val hidPos = SetupCode("hidpos", "USB HID POS", "Switches to HID POS.", "@INTERF5", readerInit = true, group = "USB interface")
    private val keyboard = PluginNotice("kbd", PluginNotice.Level.WARNING, "Keyboard mode", "Partly usable.", setupCodes = listOf("hidpos", "gone"))

    @Test fun `notices reach the detail worst first with only codes that exist, and the row counts warnings and errors`() {
        val scanner = withApi("newland.ns021", listOf(hidPos))
        hw.builtIn(scanner)
        val info = PluginNotice("i", PluginNotice.Level.INFO, "Info")
        val error = PluginNotice("e", PluginNotice.Level.ERROR, "Broken")
        hw.registry.setPluginNotices("newland.ns021", listOf(info, keyboard, error), null, null)

        val detail = hw.plugin("newland.ns021")
        assertEquals(listOf("e", "kbd", "i"), detail.notices.map { it.id })
        assertEquals(listOf("hidpos"), detail.notices.single { it.id == "kbd" }.setupCodes)
        assertEquals(listOf(hidPos), detail.setupCodes)
        assertEquals(1, item("newland.ns021").warningNotices)
        assertEquals(1, item("newland.ns021").errorNotices)

        hw.registry.setPluginNotices("newland.ns021", emptyList(), null, null)
        assertEquals(0, item("newland.ns021").alertNotices)
        assertTrue(hw.plugin("newland.ns021").notices.isEmpty())
    }

    @Test fun `setup codes are asked once per plugin instance`() {
        val scanner = withApi("newland.ns021", listOf(hidPos))
        hw.builtIn(scanner)
        repeat(3) { hw.plugin("newland.ns021") }
        assertEquals(1, scanner.setupCodeReads)
        hw.builtIn(withApi("other.none"))
        assertTrue(hw.plugin("other.none").setupCodes.isEmpty())
    }

    private fun withApi(id: String, codes: List<SetupCode> = emptyList()) =
        FakePlugin(id, groups = listOf(DescriptorGroup(methods = listOf(method("$id.ping")))), setupCodes = codes)

    // ------------------------------------------------------------------ plugin list

    @Test fun `descriptions reach the plugin and interface rows and details`() {
        val c = contract("widget", listOf(method("widget.go")), description = "Does widget things.")
        hw.builtIn(FakePlugin("interface.widget", defines = listOf(c)))
        hw.builtIn(FakePlugin("vendor.widget", binds = listOf(InterfaceBinding("widget")), description = "Vendor widget, USB only."))
        hw.builtIn(FakePlugin("vendor.plain", binds = listOf(InterfaceBinding("widget"))))

        assertEquals("Vendor widget, USB only.", item("vendor.widget").description)
        assertEquals(null, item("vendor.plain").description)
        assertEquals("Vendor widget, USB only.", hw.plugin("vendor.widget").description)
        assertEquals("Does widget things.", hw.lists().interfaces.items.single { it.id == "widget" }.description)
        assertEquals("Does widget things.", hw.iface("widget").description)
    }

    @Test fun `a stopped service has no lists and no details`() {
        hw.builtIn(ss2222())
        hw.running = false
        assertNull(hw.mapper.readLists())
        assertEquals(DetailState.ServiceStopped, hw.mapper.readPlugin("sunmi.scanner.ss2222"))
        assertEquals(DetailState.ServiceStopped, hw.mapper.readInterface("printer"))
    }

    @Test fun `pure interface definers are not plugins but a refused definer stays with its warning`() {
        hw.builtIn(definer(scaleContract, "Scale"))
        // The second claim on "scale" is refused: it keeps its own API, but a pure definer would be a ghost.
        hw.builtIn(FakePlugin("dymo.m10", "Dymo M10", defines = listOf(scaleContract), capabilities = emptyList()))
        hw.builtIn(FakePlugin("sunmi.device", "Sunmi Device Info", groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.device.get"))))))

        val ids = hw.lists().plugins.items.map { it.id }
        assertEquals(listOf("sunmi.device"), ids.filter { it != "dymo.m10" })
        assertFalse("interface.scale" in ids)
        // dymo.m10 is a pure definer whose contract was refused (interface.scale came first).
        assertEquals(PluginStatus.ContractIgnored, item("dymo.m10").status)
    }

    @Test fun `a definer with its own api stays on the list`() {
        hw.builtIn(
            FakePlugin(
                "combo", "Combo", defines = listOf(lightContract),
                groups = listOf(DescriptorGroup(methods = listOf(method("combo.x")))),
            ),
        )
        assertEquals(PluginStatus.Active, item("combo").status)
    }

    @Test fun `status follows the precedence unsupported, not connected, ignored, experimental, active`() {
        hw.builtIn(FakePlugin("a.active", "A", groups = listOf(DescriptorGroup(methods = listOf(method("a.active.x"))))))
        hw.builtIn(FakePlugin("b.unsupported", "B", supported = false, experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("b.x"))))))
        hw.builtIn(FakePlugin("c.away", "C", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("c.x"))))))
        hw.registry.setPluginAvailability("c.away", false)
        hw.builtIn(FakePlugin("d.exp", "D", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("d.x"))))))
        hw.builtIn(FakePlugin("e.exp.on", "E", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("e.x"))))))
        hw.experimental.enablePlugin("e.exp.on")

        assertEquals(PluginStatus.Active, item("a.active").status)
        assertEquals(PluginStatus.NotSupported, item("b.unsupported").status)
        assertEquals(PluginStatus.NotConnected, item("c.away").status)
        assertEquals(PluginStatus.ExperimentalOff, item("d.exp").status)
        assertEquals(PluginStatus.Experimental, item("e.exp.on").status)
    }

    @Test fun `sections group by state in display order and filters count what the chips say`() {
        hw.builtIn(FakePlugin("z.active", "Zed", groups = listOf(DescriptorGroup(methods = listOf(method("z.x"))))))
        hw.builtIn(FakePlugin("m.exp", "Mid", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("m.x"))))))
        hw.builtIn(FakePlugin("a.active", "Alpha", groups = listOf(DescriptorGroup(methods = listOf(method("a.x"))))))
        hw.builtIn(FakePlugin("n.off", "Nope", supported = false, groups = listOf(DescriptorGroup(methods = listOf(method("n.x"))))))
        hw.builtIn(FakePlugin("l.gone", "Lost", groups = listOf(DescriptorGroup(methods = listOf(method("l.x"))))))
        hw.registry.setPluginAvailability("l.gone", false)

        val plugins = hw.lists().plugins
        assertEquals(listOf("Alpha", "Lost", "Mid", "Nope", "Zed"), plugins.items.map { it.name })
        assertEquals(5, plugins.count(PluginFilter.All))
        assertEquals(2, plugins.working)
        assertEquals(0, plugins.problems)
        assertEquals(1, plugins.count(PluginFilter.Experimental))
        // Absent hardware is not a problem: not connected is a state, not supported is not applicable.
        assertEquals(
            listOf(PluginGroup.Working to listOf("Alpha", "Zed"), PluginGroup.Connectable to listOf("Lost"), PluginGroup.NotApplicable to listOf("Nope")),
            plugins.sections(PluginFilter.All).map { it.group to it.items.map { i -> i.name } },
        )
        assertEquals(listOf(Severity.Ok, Severity.State, Severity.NotApplicable), listOf("Alpha", "Lost", "Nope").map { n -> plugins.items.first { it.name == n }.status.severity })
        // An opted-out experimental plugin hides behind the chip and shows only there.
        assertEquals(listOf("Mid"), plugins.sections(PluginFilter.Experimental).single().items.map { it.name })
    }

    @Test fun `an opted-in experimental plugin works, an opted-out one has no section`() {
        assertEquals(PluginGroup.Working, PluginStatus.Experimental.group)
        assertNull(PluginStatus.ExperimentalOff.group)
        assertEquals(PluginGroup.Problem, PluginStatus.ContractIgnored.group)
        assertEquals(Severity.Problem, PluginStatus.ContractIgnored.severity)
    }

    @Test fun `a row knows its source, version and counts`() {
        hw.external(ss2222())
        val row = item("sunmi.scanner.ss2222")
        assertEquals(SourceKind.External, row.source)
        assertEquals(11, row.methods)
        assertEquals(3, row.events)
        assertEquals(1, row.version)
    }

    @Test fun `keyboard filter off is flagged only for plugins that declare rules`() {
        hw.builtIn(ss2222())
        hw.builtIn(FakePlugin("plain", "Plain", groups = listOf(DescriptorGroup(methods = listOf(method("plain.x"))))))
        assertTrue(item("sunmi.scanner.ss2222").keyboardFilterOff)
        assertFalse(item("plain").keyboardFilterOff)
        hw.keyboardFilterOn = true
        assertFalse(item("sunmi.scanner.ss2222").keyboardFilterOff)
    }

    // ------------------------------------------------------------------ interface list

    @Test fun `interfaces list shows the registry default, available first and a neutral hint for the rest`() {
        hw.printerWith5Providers()
        hw.builtIn(definer(lightContract, "Light"))
        hw.builtIn(FakePlugin("sunmi.light", "Sunmi Status Light", binds = listOf(InterfaceBinding("light")), groups = emptyList()))
        hw.registry.setPluginAvailability("sunmi.light", false)

        val list = hw.lists().interfaces.items
        assertEquals(listOf("printer", "light"), list.map { it.id })
        val light = list[1]
        assertEquals("Light", light.name)
        assertEquals(0, light.ready)
        assertEquals(1, light.total)
        assertNull(light.defaultProviderName)
        // Nothing is ready only because the device is not plugged in: a state, not a problem.
        assertEquals(Severity.State, light.severity)
        assertEquals(InterfaceHint(InterfaceHintKind.Connect, "Sunmi Status Light"), light.hint)
        val printer = list[0]
        assertEquals("Printer", printer.name)
        // sunmi, bt, usb (off), legacy (not connected), label (unsupported): 2 are ready.
        assertEquals(2, printer.ready)
        assertEquals(5, printer.total)
        assertEquals("Sunmi Printer", printer.defaultProviderName)
    }

    @Test fun `an interface whose only ready provider is switched off is a problem and leads the list`() {
        hw.builtIn(definer(lightContract, "Light"))
        hw.builtIn(FakePlugin("std.light", "Standard Light", binds = listOf(InterfaceBinding("light", 1))))
        hw.builtIn(definer(contract("gadget", listOf(method("gadget.go"))), "Gadget"))
        hw.registry.setInterfaceEnabled("light", "std.light", false)

        val list = hw.lists().interfaces.items
        assertEquals(listOf("light", "gadget"), list.map { it.id })
        assertEquals(Severity.Problem, list[0].severity)
        assertEquals(InterfaceHint(InterfaceHintKind.SwitchedOff, "Standard Light"), list[0].hint)
        // Nothing provides it at all: neutral.
        assertEquals(Severity.State, list[1].severity)
        assertEquals(InterfaceHintKind.NothingProvides, list[1].hint.kind)
    }

    @Test fun `an experimental provider without opt-in is not ready and never the default`() {
        hw.builtIn(definer(lightContract, "Light"))
        hw.builtIn(FakePlugin("exp.light", "Experimental Light", experimental = true, binds = listOf(InterfaceBinding("light", 100))))
        hw.builtIn(FakePlugin("std.light", "Standard Light", binds = listOf(InterfaceBinding("light", 1))))

        val before = hw.lists().interfaces.items.single()
        assertEquals(1, before.ready)
        assertEquals("Standard Light", before.defaultProviderName)

        hw.mapper.setExperimental("exp.light", true)
        val after = hw.lists().interfaces.items.single()
        assertEquals(2, after.ready)
        assertEquals("Experimental Light", after.defaultProviderName)
    }

    @Test fun `unknown interfaces fall back to the definer name and then to the id`() {
        val ids = hw.registry
        hw.builtIn(FakePlugin("interface.gadget", "[Interface] Gadget", defines = listOf(contract("gadget", listOf(method("gadget.go")))), capabilities = emptyList()))
        hw.builtIn(FakePlugin("custom.definer", "Custom thing", defines = listOf(contract("noname", listOf(method("noname.go")))), capabilities = emptyList()))
        val names = hw.lists().interfaces.items.associate { it.id to it.name }
        assertEquals("Gadget", names["gadget"])
        assertEquals("Custom thing", names["noname"])
        assertNotNull(ids)
        assertEquals("zzz", InterfaceNamer.Raw.name("zzz", null))
    }

    // ------------------------------------------------------------------ plugin detail

    @Test fun `SS2222 detail carries settings, keyboard filter, experimental opt-in and grouped methods`() {
        hw.builtIn(ss2222())
        hw.builtIn(definer(scannerContract, "Barcode Scanner"))
        hw.settings.setBoolean("sunmi.scanner.ss2222", "dataMode", false)

        val d = hw.plugin("sunmi.scanner.ss2222")
        assertEquals(PluginStatus.Active, d.status)
        assertFalse(d.wholePluginExperimental)
        assertEquals(listOf(true, false), d.settings.map { it.on })
        assertEquals("disableBetweenScans", d.settings[0].key)
        assertTrue(d.settings[0].description.length > 100)
        assertEquals(KeyboardFilterUi(listOf("USB 324F:0113"), enabled = false), d.keyboardFilter)
        assertEquals(ExperimentalUi(enabled = false, methods = 3, events = 0), d.experimental)
        assertEquals(emptyList<String>(), d.capabilities) // the only capability is the plugin id itself
        assertEquals(11, d.methods.size)
        assertEquals(3, d.events.size)
        assertEquals(listOf("Scanning", "Configuration", "SSI diagnostics"), d.methodGroups)
        assertEquals("trigger", d.methods.first().title)
        assertEquals("sunmi.scanner.ss2222.trigger", d.methods.first().doc.id)
        assertEquals("ssi.beep", d.methods.first { it.doc.id.endsWith("ssi.beep") }.title)
        assertTrue(d.methods.first { it.title == "ssi.beep" }.doc.experimental)
        assertFalse(d.methods.first { it.title == "trigger" }.doc.experimental)
        assertEquals("sunmi.scanner.ss2222", d.methods.commonPermission())
        assertEquals("""{"timeoutMs":5000}""", d.methods.first().doc.params)
    }

    @Test fun `the keyboard filter card follows the Android setting`() {
        hw.builtIn(ss2222())
        hw.keyboardFilterOn = true
        assertEquals(true, hw.plugin("sunmi.scanner.ss2222").keyboardFilter?.enabled)
    }

    @Test fun `an experimental event alone earns the opt-in row, which the old screen missed`() {
        hw.builtIn(FakePlugin("evt", "Eventful", groups = listOf(DescriptorGroup(methods = listOf(method("evt.m")), events = listOf(event("evt.e", experimental = true))))))
        val d = hw.plugin("evt")
        assertEquals(ExperimentalUi(false, methods = 0, events = 1), d.experimental)
        assertFalse(d.wholePluginExperimental)
    }

    @Test fun `a plugin without anything experimental has no opt-in row`() {
        hw.builtIn(FakePlugin("calm", "Calm", groups = listOf(DescriptorGroup(methods = listOf(method("calm.m"))))))
        assertNull(hw.plugin("calm").experimental)
    }

    @Test fun `a fully experimental plugin counts every method and event and reads the opt-in`() {
        hw.builtIn(
            FakePlugin(
                "sunmi.kiosk", "Sunmi Kiosk Mode", experimental = true, capabilities = listOf("kiosk"),
                groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.kiosk.enter"), method("sunmi.kiosk.exit")), events = listOf(event("sunmi.kiosk.changed")))),
            ),
        )
        var d = hw.plugin("sunmi.kiosk")
        assertTrue(d.wholePluginExperimental)
        assertEquals(PluginStatus.ExperimentalOff, d.status)
        assertEquals(ExperimentalUi(false, 2, 1), d.experimental)
        assertEquals(listOf("kiosk"), d.capabilities)
        assertTrue(d.methods.all { it.doc.experimental })
        hw.experimental.enablePlugin("sunmi.kiosk")
        d = hw.plugin("sunmi.kiosk")
        assertEquals(PluginStatus.Experimental, d.status)
        assertTrue(d.experimental!!.enabled)
    }

    @Test fun `without an experimental config the opt-in row is hidden`() {
        hw.builtIn(FakePlugin("evt", "Eventful", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("evt.m"))))))
        val noConfig = HardwareMapper({ hw.registry }, { null }, hw.settings, { false })
        assertNull((noConfig.readPlugin("evt") as DetailState.Ready).value.experimental)
    }

    @Test fun `an unavailable plugin is marked in its detail, the old screen only did so in the list`() {
        hw.builtIn(FakePlugin("legacy", "Legacy", groups = listOf(DescriptorGroup(methods = listOf(method("legacy.m"))))))
        hw.registry.setPluginAvailability("legacy", false)
        assertEquals(PluginStatus.NotConnected, hw.plugin("legacy").status)
    }

    @Test fun `an unsupported plugin has a status, no settings and no instance to ask`() {
        hw.builtIn(FakePlugin("sunmi.nfc", "Sunmi NFC", supported = false, settings = listOf(PluginSetting("k", "T", "", true)), groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.nfc.read"))))))
        val d = hw.plugin("sunmi.nfc")
        assertEquals(PluginStatus.NotSupported, d.status)
        assertTrue(d.settings.isEmpty())
        assertFalse(d.settingsUnavailable)
        assertEquals(PluginStatus.NotSupported, item("sunmi.nfc").status)
    }

    @Test fun `unknown plugins are not found instead of echoing the id`() {
        hw.builtIn(ss2222())
        assertEquals(DetailState.NotFound, hw.mapper.readPlugin("does.not.exist"))
        assertEquals(DetailState.NotFound, hw.mapper.readInterface("nope"))
    }

    @Test fun `source of an external plugin carries the package`() {
        hw.external(ss2222(), "dev.duma.android.hal.bundle.msr605x")
        val d = hw.plugin("sunmi.scanner.ss2222")
        assertEquals(SourceKind.External, d.source)
        assertEquals("dev.duma.android.hal.bundle.msr605x", d.packageName)
    }

    @Test fun `empty examples stay empty so the card can leave the block out`() {
        hw.builtIn(FakePlugin("e", "E", groups = listOf(DescriptorGroup(methods = listOf(method("e.m", params = "", result = ""))))))
        val m = hw.plugin("e").methods.single().doc
        assertEquals("", m.params)
        assertEquals("", m.result)
    }

    // ------------------------------------------------------------------ plugin detail: interfaces

    @Test fun `a provider says how much of the contract it supports and what it lacks`() {
        hw.printerWith5Providers()
        val p = hw.plugin("sunmi.printer").provides.single()
        assertEquals("Printer", p.name)
        assertEquals(1, p.version)
        assertEquals(100, p.priority)
        assertEquals(listOf("escpos", "tspl", "image", "cut"), p.features)
        assertEquals(4, p.supportedMethods)
        assertEquals(5, p.totalMethods)
        assertEquals(listOf("printer.printZpl" to "zpl"), p.unsupported)
        assertTrue(p.registered)
        assertEquals(1, hw.plugin("sunmi.printer").interfaceCount)
    }

    @Test fun `a binding to an interface nobody defines is reported as unregistered`() {
        hw.builtIn(printerProvider("lonely.printer", "Lonely"))
        val p = hw.plugin("lonely.printer").provides.single()
        assertFalse(p.registered)
        assertNull(p.version)
        assertEquals(0, p.totalMethods)
    }

    @Test fun `a defined contract that is honoured shows its size and features`() {
        hw.printerWith5Providers()
        val d = hw.plugin("interface.printer")
        val def = d.defines.single()
        assertNull(def.ignored)
        assertEquals(5, def.methodCount)
        assertEquals(listOf("escpos", "tspl", "zpl", "image", "cut"), def.features)
        assertEquals("Printer", def.name)
        assertTrue(d.methods.isEmpty())
    }

    @Test fun `a refused contract names who holds the interface`() {
        hw.builtIn(FakePlugin("dymo.m10", "Dymo M10 Postal Scale", defines = listOf(scaleContract), groups = listOf(DescriptorGroup(methods = listOf(method("dymo.m10.read"))))))
        hw.builtIn(FakePlugin("sunmi.printer", "Sunmi Printer", defines = listOf(scaleContract), groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.printer.print"))))))
        val d = hw.plugin("sunmi.printer")
        assertEquals(PluginStatus.ContractIgnored, d.status)
        assertEquals(IgnoredReason.DefinedBy("dymo.m10", "Dymo M10 Postal Scale"), d.defines.single().ignored)
        assertNull(hw.plugin("dymo.m10").defines.single().ignored)
    }

    @Test fun `an unsupported definer holds nothing and nobody defines the interface`() {
        hw.builtIn(FakePlugin("old.scale", "Old Scale", supported = false, defines = listOf(scaleContract), groups = listOf(DescriptorGroup(methods = listOf(method("old.scale.read"))))))
        assertEquals(IgnoredReason.NotRegistered, hw.plugin("old.scale").defines.single().ignored)
    }

    @Test fun `an external plugin that displaced a built-in does not hold the built-in's contract`() {
        val builtIn = FakePlugin("shared.scale", "Built-in Scale", defines = listOf(scaleContract), groups = listOf(DescriptorGroup(methods = listOf(method("shared.scale.read")))))
        hw.builtIn(builtIn)
        hw.external(FakePlugin("shared.scale", "External Scale", version = 2, defines = listOf(scaleContract), groups = listOf(DescriptorGroup(methods = listOf(method("shared.scale.read"))))))
        assertEquals(IgnoredReason.Displaced, hw.plugin("shared.scale").defines.single().ignored)
    }

    // ------------------------------------------------------------------ interface detail

    @Test fun `printer detail keeps unsupported providers out of the order and tells the two axes apart`() {
        hw.printerWith5Providers()
        val d = hw.iface("printer")
        assertEquals("Printer", d.name)
        assertEquals(1, d.version)
        assertEquals(listOf("escpos", "tspl", "zpl", "image", "cut"), d.features)
        assertEquals(DefinerUi("interface.printer", "[Interface] Printer"), d.definedBy)
        assertEquals(listOf("sunmi.printer", "bt.printer", "usb.printer", "legacy.printer"), d.order.map { it.pluginId })
        assertEquals(listOf("sunmi.label"), d.unsupported.map { it.pluginId })
        assertEquals(5, d.providerCount)

        val sunmi = d.order[0]
        assertTrue(sunmi.isDefault && sunmi.available && sunmi.enabled)
        assertEquals(SourceKind.BuiltIn, sunmi.source)
        assertEquals(SourceKind.External, d.order[1].source)
        val usb = d.order[2]
        assertTrue(usb.available && !usb.enabled && !usb.isDefault)
        val legacy = d.order[3]
        assertTrue(!legacy.available && legacy.enabled)
        assertFalse(d.unsupported.single().supported)
        // Only the registry says which one is the default.
        assertEquals(1, d.order.count { it.isDefault })
    }

    @Test fun `a provider that is both off and disconnected shows both facts`() {
        hw.printerWith5Providers()
        hw.mapper.setProviderEnabled("printer", "legacy.printer", false)
        val legacy = hw.iface("printer").order.first { it.pluginId == "legacy.printer" }
        assertFalse(legacy.available)
        assertFalse(legacy.enabled)
    }

    @Test fun `methods carry the feature they need, super and experimental flags and relative titles`() {
        hw.builtIn(
            definer(
                contract(
                    "printer",
                    listOf(method("printer.print", "printer"), method("printer.printZpl", "printer", superRequired = true), method("printer.raw", "printer", experimental = true)),
                    features = listOf(dev.duma.android.hal.contract.InterfaceFeature("zpl", "ZPL", listOf("printer.printZpl"))),
                ),
                "Printer",
            ),
        )
        val d = hw.iface("printer")
        assertEquals(listOf("print", "printZpl", "raw"), d.methods.map { it.title })
        assertEquals(listOf(null, "zpl", null), d.methods.map { it.doc.needs })
        assertEquals(listOf(false, true, false), d.methods.map { it.doc.isSuper })
        assertEquals(listOf(false, false, true), d.methods.map { it.doc.experimental })
        assertEquals("printer", d.commonPermission)
        assertTrue(d.events.isEmpty())
    }

    @Test fun `an interface with an experimental contract marks every method`() {
        hw.builtIn(definer(contract("light", listOf(method("light.on"))).copy(experimental = true), "Light"))
        assertTrue(hw.iface("light").methods.single().doc.experimental)
    }

    @Test fun `different permissions are not collapsed and events come from the contract`() {
        hw.builtIn(definer(scannerContract.copy(methods = listOf(method("barcodeScanner.a", "x"), method("barcodeScanner.b", "y"))), "Barcode Scanner"))
        val d = hw.iface("barcodeScanner")
        assertNull(d.commonPermission)
        assertEquals(listOf("barcode"), d.events.map { it.title })
    }

    @Test fun `an interface without providers lists none`() {
        hw.builtIn(definer(lightContract, "Light"))
        val d = hw.iface("light")
        assertEquals(0, d.providerCount)
    }

    @Test fun `an experimental provider without opt-in is flagged`() {
        hw.builtIn(definer(lightContract, "Light"))
        hw.builtIn(FakePlugin("exp.light", "Experimental Light", experimental = true, binds = listOf(InterfaceBinding("light"))))
        val p = hw.iface("light").order.single()
        assertTrue(p.experimentalOff)
        assertFalse(p.isDefault)
        hw.experimental.enablePlugin("exp.light")
        val on = hw.iface("light").order.single()
        assertFalse(on.experimentalOff)
        assertTrue(on.isDefault)
    }

    // ------------------------------------------------------------------ writes

    @Test fun `a plugin setting is stored and the plugin is told`() {
        val p = ss2222()
        hw.builtIn(p)
        hw.mapper.setPluginSetting("sunmi.scanner.ss2222", "dataMode", false)
        assertEquals(listOf("dataMode" to false), p.changes)
        assertFalse(hw.settings.getBoolean("sunmi.scanner.ss2222", "dataMode", true))
        assertEquals(false, hw.plugin("sunmi.scanner.ss2222").settings.first { it.key == "dataMode" }.on)
        // The other one keeps its default.
        assertEquals(true, hw.plugin("sunmi.scanner.ss2222").settings.first { it.key == "disableBetweenScans" }.on)
    }

    @Test fun `the experimental opt-in writes through ExperimentalConfig`() {
        hw.builtIn(ss2222())
        hw.mapper.setExperimental("sunmi.scanner.ss2222", true)
        assertTrue(hw.experimental.isPluginEnabled("sunmi.scanner.ss2222"))
        assertTrue(hw.plugin("sunmi.scanner.ss2222").experimental!!.enabled)
        hw.mapper.setExperimental("sunmi.scanner.ss2222", false)
        assertFalse(hw.experimental.isPluginEnabled("sunmi.scanner.ss2222"))
    }

    @Test fun `moving a provider swaps it with its neighbour among the supported ones and the default follows`() {
        hw.printerWith5Providers()
        hw.mapper.moveProvider("printer", "bt.printer", -1)
        var d = hw.iface("printer")
        assertEquals(listOf("bt.printer", "sunmi.printer", "usb.printer", "legacy.printer"), d.order.map { it.pluginId })
        assertEquals("bt.printer", d.order.single { it.isDefault }.pluginId)
        assertEquals("Bluetooth ESC/POS Printer", hw.lists().interfaces.items.single().defaultProviderName)

        hw.mapper.moveProvider("printer", "bt.printer", +1)
        d = hw.iface("printer")
        assertEquals(listOf("sunmi.printer", "bt.printer", "usb.printer", "legacy.printer"), d.order.map { it.pluginId })
    }

    @Test fun `the order sent to the registry has unsupported providers appended last`() {
        hw.printerWith5Providers()
        hw.mapper.moveProvider("printer", "usb.printer", -1)
        val stored = dev.duma.android.hal.service.config.InterfacePreferenceConfig(ApplicationProvider.getApplicationContext()).getOrder("printer")
        assertEquals(listOf("sunmi.printer", "usb.printer", "bt.printer", "legacy.printer", "sunmi.label"), stored)
    }

    @Test fun `moving past either end of the order or moving an unsupported provider does nothing`() {
        hw.printerWith5Providers()
        val before = hw.iface("printer").order.map { it.pluginId }
        hw.mapper.moveProvider("printer", "sunmi.printer", -1)
        hw.mapper.moveProvider("printer", "legacy.printer", +1)
        hw.mapper.moveProvider("printer", "sunmi.label", -1)
        hw.mapper.moveProvider("printer", "ghost", -1)
        assertEquals(before, hw.iface("printer").order.map { it.pluginId })
        assertEquals(listOf("sunmi.label"), hw.iface("printer").unsupported.map { it.pluginId })
    }

    @Test fun `switching a provider off moves the default and the ready count`() {
        hw.printerWith5Providers()
        hw.mapper.setProviderEnabled("printer", "sunmi.printer", false)
        val d = hw.iface("printer")
        assertFalse(d.order.first().enabled)
        assertEquals("bt.printer", d.order.single { it.isDefault }.pluginId)
        assertEquals(1, hw.lists().interfaces.items.single().ready)
        hw.mapper.setProviderEnabled("printer", "sunmi.printer", true)
        assertEquals("sunmi.printer", hw.iface("printer").order.single { it.isDefault }.pluginId)
    }

    @Test fun `unsupported providers keep their enabled flag when others change`() {
        hw.printerWith5Providers()
        hw.mapper.setProviderEnabled("printer", "usb.printer", true)
        assertTrue(hw.iface("printer").unsupported.single().enabled)
    }

    @Test fun `relative names strip only a real prefix`() {
        assertEquals("print", HardwareMapper.relativeName("sunmi.printer.print", "sunmi.printer"))
        assertEquals("query.getStatus", HardwareMapper.relativeName("sunmi.printerx.printer.query.getStatus".removePrefix("sunmi.printerx."), "printer"))
        assertEquals("other.thing", HardwareMapper.relativeName("other.thing", "sunmi.printer"))
        assertEquals("sunmi.printer", HardwareMapper.relativeName("sunmi.printer", "sunmi.printer"))
        assertEquals("sunmi.printerx.go", HardwareMapper.relativeName("sunmi.printerx.go", "sunmi.printer"))
    }

    // ------------------------------------------------------------------ plugin apps (bundle state)

    private fun comp(pkg: String, svc: String = "Svc") = android.content.ComponentName(pkg, "$pkg.$svc")

    @Test fun `apps are grouped per package with the worst state and the error that caused it`() {
        val t = hw.registry.bundleStates
        t.discovered(comp("com.ok"), "ok.a", "Ok App", "3.1")
        t.connected(comp("com.ok"))
        t.discovered(comp("com.mixed", "A"), "m.a", null, null)
        t.connected(comp("com.mixed", "A"))
        t.discovered(comp("com.mixed", "B"), "m.b", null, null)
        t.failed(comp("com.mixed", "B"), dev.duma.android.hal.service.plugin.BundleErrorKind.NullBinding)
        t.discovered(comp("com.wait"), "w", "Wait", null)
        t.connecting(comp("com.wait"))
        t.discovered(comp("com.none"), null, "Empty", null)

        val apps = hw.lists().plugins.apps
        // Problems first, then by name; a connecting app is not a problem.
        assertEquals(listOf("com.mixed", "com.none", "com.ok", "com.wait"), apps.map { it.packageName })
        val mixed = apps.first { it.packageName == "com.mixed" }
        // One of two services failed: the app is not Failed, but it has a problem and says which.
        assertEquals(BundleAppState.Connected, mixed.state)
        assertEquals(1, mixed.problemServices)
        assertEquals(2, mixed.totalServices)
        assertTrue(mixed.isPartial)
        assertEquals(dev.duma.android.hal.service.plugin.BundleErrorKind.NullBinding, mixed.error)
        assertEquals("com.mixed", mixed.name) // no label known
        assertEquals(1, mixed.connectedPlugins)
        val ok = apps.first { it.packageName == "com.ok" }
        assertEquals(BundleAppState.Connected, ok.state)
        assertEquals("Ok App", ok.name)
        assertEquals("3.1", ok.versionName)
        assertNull(ok.error)
        assertEquals(BundleAppState.Connecting, apps.first { it.packageName == "com.wait" }.state)
        assertEquals(BundleAppState.NoPlugin, apps.first { it.packageName == "com.none" }.state)
    }

    @Test fun `apps with a problem count as problems and lead the list`() {
        hw.builtIn(ss2222())
        val t = hw.registry.bundleStates
        t.discovered(comp("com.ok"), "ok", "Ok", null); t.connected(comp("com.ok"))
        t.discovered(comp("com.bad"), "bad", "Bad", null)
        t.failed(comp("com.bad"), dev.duma.android.hal.service.plugin.BundleErrorKind.BindRefused)
        t.discovered(comp("com.gone"), "gone", "Gone", null); t.connected(comp("com.gone")); t.disconnected(comp("com.gone"))

        val plugins = hw.lists().plugins
        assertEquals(2, plugins.problems)
        assertEquals(listOf("com.bad", "com.gone"), plugins.problemApps(PluginFilter.All).map { it.packageName })
        assertEquals(1, plugins.otherApps(PluginFilter.All).size)
        assertTrue(plugins.problemApps(PluginFilter.Experimental).isEmpty())
        assertTrue(plugins.otherApps(PluginFilter.Experimental).isEmpty())
    }

    @Test fun `an external plugin detail carries its app, a built-in does not`() {
        hw.builtIn(ss2222())
        hw.external(FakePlugin("vendor.dev", "Vendor Dev", groups = listOf(DescriptorGroup(methods = listOf(method("vendor.dev.x"))))), "com.vendor")
        hw.registry.bundleStates.discovered(comp("com.vendor"), "vendor.dev", "Vendor", "7")
        hw.registry.bundleStates.connected(comp("com.vendor"))

        val ext = hw.plugin("vendor.dev").bundle!!
        assertEquals("Vendor", ext.name)
        assertEquals(BundleAppState.Connected, ext.state)
        assertNotNull(ext.lastConnectedAtMillis)
        assertNull(hw.plugin("sunmi.scanner.ss2222").bundle)
    }

    /** The Sunmi bundle: 12 services, 11 connected; "sunmi.scanner" is taken by another plugin so its service was rejected. */
    private fun sunmiBundle() {
        hw.builtIn(FakePlugin("sunmi.scanner", "Built-in scanner", groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.scanner.scan"))))))
        hw.external(FakePlugin("sunmi.scanner.ss2222", "SS2222 USB Scanner", groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.scanner.ss2222.scan"))))), "dev.sunmi")
        val t = hw.registry.bundleStates
        for (i in 1..11) {
            val c = comp("dev.sunmi", "S$i")
            t.discovered(c, if (i == 1) "sunmi.scanner.ss2222" else "sunmi.p$i", "Sunmi plugins", "1.0")
            t.connected(c)
        }
        t.discovered(comp("dev.sunmi", "Demo"), "sunmi.scanner", "Sunmi plugins", "1.0")
        t.failed(comp("dev.sunmi", "Demo"), dev.duma.android.hal.service.plugin.BundleErrorKind.NotKept)
    }

    @Test fun `a plugin detail shows its own service, not the worst service of its package`() {
        sunmiBundle()
        val own = hw.plugin("sunmi.scanner.ss2222").bundle!!
        assertEquals(BundleAppState.Connected, own.state)
        assertEquals(0, own.problemServices)
        assertEquals(1, own.totalServices)
        assertNull(own.error)
        assertFalse(own.isIssue)
        assertNotNull(own.lastConnectedAtMillis)
    }

    @Test fun `the package summary counts connected and problem services without failing the app`() {
        sunmiBundle()
        val app = hw.lists().plugins.apps.single()
        assertEquals(12, app.totalServices)
        assertEquals(11, app.connectedPlugins)
        assertEquals(1, app.problemServices)
        assertTrue(app.isPartial)
        assertEquals(BundleAppState.Connected, app.state)
        assertEquals(dev.duma.android.hal.service.plugin.BundleErrorKind.NotKept, app.error)
    }

    @Test fun `a package with a rejected duplicate counts as one issue`() {
        sunmiBundle()
        val plugins = hw.lists().plugins
        assertEquals(1, plugins.problems)
        assertEquals(listOf("dev.sunmi"), plugins.problemApps(PluginFilter.All).map { it.packageName })
    }

    @Test fun `a rejected duplicate seen as the subject is not compatible`() {
        val rejected = listOf(
            dev.duma.android.hal.service.plugin.BundleRecord(
                comp("dev.sunmi", "Demo"), "sunmi.scanner", "Sunmi", "1", dev.duma.android.hal.service.plugin.BundleBindState.Failed, 0,
                lastError = dev.duma.android.hal.service.plugin.BundleError(dev.duma.android.hal.service.plugin.BundleErrorKind.NotKept, null, 0),
            ),
        )
        val own = HardwareMapper.bundleApps(listOf(HardwareMapper.ownRecord(rejected, "dev.sunmi", "sunmi.scanner")!!)).single()
        assertEquals(BundleAppState.Failed, own.state)
        assertEquals(dev.duma.android.hal.service.plugin.BundleErrorKind.NotKept, own.error)
        assertTrue(own.isIssue)
    }

    @Test fun `no tracked apps leaves the lists as before`() {
        hw.builtIn(ss2222())
        assertTrue(hw.lists().plugins.apps.isEmpty())
    }

    // ------------------------------------------------------------------ implementation source

    private val pos = sourceIdOf("com.example.pos", implementationOf(21, 21))
    private val bundle = sourceIdOf("com.sunmi.bundle", implementationOf(19, 19))
    private val warehouse = sourceIdOf("com.example.warehouse", implementationOf(18, 18))
    private val builtIn = "builtin:" + FakePlugin::class.java.name

    private fun impl() = hw.plugin(SUNMI_PRINTER).implementation

    @Test fun `several candidates list the usable ones in selector order with the active one marked`() {
        hw.printerImplementations()
        val impl = impl()!!
        assertEquals(listOf(pos, bundle, warehouse, builtIn), impl.candidates.map { it.sourceId })
        assertEquals(listOf(true, false, false, false), impl.candidates.map { it.active })
        assertEquals(
            listOf(SourceKind.AppEmbedded, SourceKind.External, SourceKind.AppEmbedded, SourceKind.BuiltIn),
            impl.candidates.map { it.source },
        )
        assertEquals(listOf("21", "19", "18", "17"), impl.candidates.map { it.version })
        assertEquals(listOf("com.example.pos", "com.sunmi.bundle", "com.example.warehouse", null), impl.candidates.map { it.packageName })
        assertNull("the built-in implementation is named by the UI", impl.candidates.last().name)
        assertEquals(
            listOf(ImplementationState.Ready, ImplementationState.Standby, ImplementationState.Standby, ImplementationState.Standby),
            impl.candidates.map { it.state },
        )
        assertEquals(ImplementationChoice.Automatic, impl.choice)
        assertEquals(SelectionReason.NEWEST_BUILD, impl.reason)
        assertEquals("com.example.pos", impl.automaticName)
        assertFalse(impl.preferredUnavailable)
        assertFalse(impl.hasIneligible)
    }

    @Test fun `the active implementation sets the plugin's source in the list and the detail`() {
        hw.printerImplementations()
        assertEquals(SourceKind.AppEmbedded, item(SUNMI_PRINTER).source)
        assertEquals(SourceKind.AppEmbedded, hw.plugin(SUNMI_PRINTER).source)
        assertEquals("com.example.pos", hw.plugin(SUNMI_PRINTER).packageName)
    }

    @Test fun `a preference is a specific choice that decides the active one`() {
        hw.printerImplementations()
        hw.mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Specific(builtIn))
        val impl = impl()!!
        assertEquals(ImplementationChoice.Specific(builtIn), impl.choice)
        assertEquals(builtIn, impl.candidates.first().sourceId)
        assertTrue(impl.candidates.first().active)
        assertEquals(SelectionReason.PREFERRED, impl.reason)
        assertTrue(impl.activeBuiltIn)
        // Automatic still says what it would pick.
        assertEquals("com.example.pos", impl.automaticName)
        assertFalse(impl.preferredUnavailable)

        hw.mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Automatic)
        assertEquals(ImplementationChoice.Automatic, impl()!!.choice)
        assertEquals(SelectionReason.NEWEST_BUILD, impl()!!.reason)
    }

    @Test fun `a preferred implementation that cannot serve raises the banner flag and names the fallback`() {
        val bundlePlugin = implementationOf(19, 19)
        hw.builtIn(implementationOf(17, 17)).external(bundlePlugin, "com.sunmi.bundle")
        hw.mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Specific(bundle))
        hw.registry.externalFailed(bundlePlugin, "binding died")

        val impl = impl()!!
        assertTrue(impl.preferredUnavailable)
        assertEquals(ImplementationChoice.Specific(bundle), impl.choice)
        assertTrue(impl.activeBuiltIn)
        assertTrue(impl.hasIneligible)
        // The pin is kept and still selectable, listed after the usable ones.
        assertEquals(listOf(builtIn, bundle), impl.candidates.map { it.sourceId })
    }

    @Test fun `a failed candidate shows its error and is not active`() {
        val bundlePlugin = implementationOf(19, 19)
        hw.builtIn(implementationOf(17, 17)).external(bundlePlugin, "com.sunmi.bundle")
        hw.registry.externalFailed(bundlePlugin, "binding died")

        val failed = impl()!!.candidates.single { it.sourceId == bundle }
        assertEquals(ImplementationState.Failed, failed.state)
        assertFalse(failed.active)
        assertTrue(failed.error!!.contains("binding died"))
        assertEquals(builtIn, impl()!!.candidates.first().sourceId)
    }

    @Test fun `an unsupported candidate is listed after the usable ones`() {
        hw.builtIn(implementationOf(17, 17)).external(FakePlugin(SUNMI_PRINTER, "Sunmi Printer", 30, groups = listOf(DescriptorGroup(methods = listOf(method("$SUNMI_PRINTER.print")))), supported = false, buildCode = 30), "com.unsupported")
        val impl = impl()!!
        assertEquals(builtIn, impl.candidates.first().sourceId)
        assertEquals(ImplementationState.Unsupported, impl.candidates.last().state)
        assertTrue(impl.hasIneligible)
    }

    @Test fun `a single serving candidate has no section`() {
        hw.builtIn(implementationOf(17, 17))
        assertNull(impl())
        hw.builtIn(ss2222())
        assertNull(hw.plugin("sunmi.scanner.ss2222").implementation)
    }

    @Test fun `a pin whose source is gone stays as a selected Not installed row at the end`() {
        val bundlePlugin = implementationOf(19, 19)
        hw.builtIn(implementationOf(17, 17)).external(bundlePlugin, "com.sunmi.bundle")
        hw.mapper.setImplementation(SUNMI_PRINTER, ImplementationChoice.Specific(bundle))
        hw.registry.unregisterExternal(bundlePlugin)

        val impl = impl()
        // One candidate is left and serving, but the pin keeps the section alive.
        val pinned = HardwareMapper.implementation(hw.registry.getPluginSlot(SUNMI_PRINTER)!!)!!
        assertEquals(listOf(builtIn, bundle), pinned.candidates.map { it.sourceId })
        val row = pinned.candidates.last()
        assertEquals(ImplementationState.Missing, row.state)
        assertEquals("com.sunmi.bundle", row.name)
        assertEquals("", row.version)
        assertEquals(ImplementationChoice.Specific(bundle), pinned.choice)
        assertTrue(pinned.preferredUnavailable)
        assertEquals(pinned, impl)
    }

    @Test fun `a lone candidate that failed still gets the section, to explain why`() {
        val only = implementationOf(19, 19)
        hw.external(only, "com.sunmi.bundle")
        hw.registry.externalFailed(only, "binding died")
        val impl = HardwareMapper.implementation(hw.registry.getPluginSlot(SUNMI_PRINTER)!!)!!
        assertEquals(ImplementationState.Failed, impl.candidates.single().state)
        assertEquals(SelectionReason.NONE, impl.reason)
        assertNull(impl.automaticName)
    }
}
