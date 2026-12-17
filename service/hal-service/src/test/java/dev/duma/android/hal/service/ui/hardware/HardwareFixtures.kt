package dev.duma.android.hal.service.ui.hardware

import dev.duma.android.hal.contract.PluginBuildInfo
import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.InterfaceFeature
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.descriptor.CommandExample
import dev.duma.android.hal.descriptor.EventExample
import dev.duma.android.hal.descriptor.Shape
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import dev.duma.android.hal.service.config.PluginSettingsConfig
import dev.duma.android.hal.routing.PluginSource
import dev.duma.android.hal.service.plugin.PluginRegistry

/** A plugin described by data, so a test reads like the device it models. */
class FakePlugin(
    override val pluginId: String,
    private val name: String = pluginId,
    override val version: Int = 1,
    private val experimental: Boolean = false,
    private val groups: List<DescriptorGroup> = emptyList(),
    private val defines: List<InterfaceContract> = emptyList(),
    private val binds: List<InterfaceBinding> = emptyList(),
    private val capabilities: List<String> = listOf(pluginId),
    private val supported: Boolean = true,
    private val settings: List<PluginSetting> = emptyList(),
    private val rules: List<KeyboardFilterRule> = emptyList(),
    private val description: String? = null,
    private val buildCode: Long? = null,
) : HalPlugin {
    override val buildInfo: PluginBuildInfo? get() = buildCode?.let { PluginBuildInfo(it) }
    val changes = mutableListOf<Pair<String, Boolean>>()
    override fun isSupported() = supported
    override fun getCapabilities() = capabilities
    override fun getDescriptor() = PluginDescriptor(pluginId, name, version, experimental, capabilities, groups, defines, binds, description)
    override fun initialize(pluginContext: PluginContext) {}
    override suspend fun execute(method: String, params: String) = CommandResult.unsupportedMethod(method)
    override fun setEventCallback(callback: HalPluginEventCallback?) {}
    override fun getSettings() = settings
    override fun onSettingChanged(key: String, value: Boolean) { changes += key to value }
    override fun getKeyboardFilterRules() = rules
}

fun method(name: String, permission: String = name, superRequired: Boolean = false, experimental: Boolean = false, params: String = "{}", result: String = "{}") =
    MethodDescriptor(name, "Does $name.", permission,
        if (params.isEmpty()) emptyList() else listOf(CommandExample("Test", Json.parseToJsonElement(params).jsonObject,
            Json.parseToJsonElement(result))), superRequired = superRequired, experimental = experimental)

fun event(name: String, permission: String = name, experimental: Boolean = false) =
    EventDescriptor(name, "Fires $name.", permission, Shape(),
        listOf(EventExample("Test", Json.parseToJsonElement("""{"event":"$name"}"""))), experimental = experimental)

fun contract(id: String, methods: List<MethodDescriptor>, features: List<InterfaceFeature> = emptyList(), events: List<EventDescriptor> = emptyList(), version: Int = 1, description: String? = null) =
    InterfaceContract(id, version, methods, events, features, description = description)

val usb = { v: Int, p: Int -> KeyboardFilterRule.UsbDevice(v, p) }

/** A registry with its configs, the mapper over it, and builders for the plugins of a realistic device. */
class FakeHardware(context: Context) {
    val registry = PluginRegistry()
    val experimental = ExperimentalConfig(context)
    val settings = PluginSettingsConfig(context)
    var keyboardFilterOn = false
    var running = true

    init {
        registry.experimentalConfig = experimental
        registry.interfacePreferenceConfig = InterfacePreferenceConfig(context)
    }

    val mapper = HardwareMapper(
        registry = { if (running) registry else null },
        experimental = { experimental },
        settings = settings,
        keyboardFilterEnabled = { keyboardFilterOn },
    )

    fun builtIn(p: FakePlugin) = apply { registry.registerBuiltIn(p) }
    fun external(p: FakePlugin, pkg: String = "dev.duma.bundle.${p.pluginId}") = apply { registry.registerExternal(p, pkg) }

    /** A candidate of the same plugin id served by an app that embeds the SDK. */
    fun appEmbedded(p: FakePlugin, pkg: String) = apply { registry.registerExternal(p, pkg, source = PluginSource.APP_EMBEDDED) }

    fun lists() = mapper.readLists()!!
    fun plugin(id: String) = (mapper.readPlugin(id) as DetailState.Ready).value
    fun iface(id: String) = (mapper.readInterface(id) as DetailState.Ready).value

    companion object {
        val printerContract = contract(
            "printer",
            listOf(
                method("printer.print", "printer"),
                method("printer.printEscPos", "printer"),
                method("printer.printZpl", "printer"),
                method("printer.printImage", "printer"),
                method("printer.cut", "printer"),
            ),
            features = listOf(
                InterfaceFeature("escpos", "ESC/POS", listOf("printer.printEscPos")),
                InterfaceFeature("tspl", "TSPL"),
                InterfaceFeature("zpl", "ZPL", listOf("printer.printZpl")),
                InterfaceFeature("image", "Images", listOf("printer.printImage")),
                InterfaceFeature("cut", "Cutter", listOf("printer.cut")),
            ),
        )
        val lightContract = contract("light", listOf(method("light.on", "light"), method("light.off", "light")))
        val scaleContract = contract("scale", listOf(method("scale.read", "scale")))
        val scannerContract = contract("barcodeScanner", listOf(method("barcodeScanner.trigger", "barcodeScanner")), events = listOf(event("barcodeScanner.barcode", "barcodeScanner")))

        fun definer(c: InterfaceContract, name: String) =
            FakePlugin("interface.${c.interfaceId}", "[Interface] $name", defines = listOf(c), capabilities = emptyList())

        fun printerProvider(
            id: String, name: String, version: Int = 1, priority: Int = 0, features: List<String> = listOf("escpos"),
            supported: Boolean = true, defines: List<InterfaceContract> = emptyList(),
        ) = FakePlugin(id, name, version, binds = listOf(InterfaceBinding("printer", priority, features)), supported = supported, defines = defines)

        /** The printer interface of the mockups: 5 providers in every state. */
        fun FakeHardware.printerWith5Providers(sunmiPrinterDefines: List<InterfaceContract> = emptyList()) = apply {
            builtIn(definer(printerContract, "Printer"))
            builtIn(printerProvider("sunmi.printer", "Sunmi Printer", 3, 100, listOf("escpos", "tspl", "image", "cut"), defines = sunmiPrinterDefines))
            external(printerProvider("bt.printer", "Bluetooth ESC/POS Printer", 1, 50))
            external(printerProvider("usb.printer", "USB ESC/POS Printer", 1, 40))
            builtIn(printerProvider("legacy.printer", "Legacy Serial Printer", 1, 10))
            builtIn(printerProvider("sunmi.label", "Sunmi Label Printer", 1, 5, supported = false))
            registry.setPluginAvailability("legacy.printer", false)
            registry.setInterfaceEnabled("printer", "usb.printer", false)
        }

        const val SUNMI_PRINTER = "sunmi.printerx.printer"

        /** The sourceId the registry gives an external or app-embedded [p] registered under [pkg]. */
        fun sourceIdOf(pkg: String, p: FakePlugin) = "$pkg/${p.javaClass.name}"

        fun implementationOf(version: Int, build: Long?) = FakePlugin(SUNMI_PRINTER, "Sunmi Printer", version, groups = listOf(DescriptorGroup(methods = listOf(method("$SUNMI_PRINTER.print")))), buildCode = build)

        /** Plan 5.3: one plugin id offered by HAL Service (v17), a bundle (v19), an app (v21) and a second app (v18). */
        fun FakeHardware.printerImplementations() = apply {
            builtIn(implementationOf(17, 17))
            external(implementationOf(19, 19), "com.sunmi.bundle")
            appEmbedded(implementationOf(21, 21), "com.example.pos")
            appEmbedded(implementationOf(18, 18), "com.example.warehouse")
        }

        fun ss2222() = FakePlugin(
            "sunmi.scanner.ss2222", "Sunmi: SS2222 USB Scanner", 1,
            groups = listOf(
                DescriptorGroup("Scanning", methods = listOf("trigger", "stop", "startContinuous", "getStatus", "getDeviceInfo").map {
                    method("sunmi.scanner.ss2222.$it", "sunmi.scanner.ss2222", params = if (it == "trigger") """{"timeoutMs":5000}""" else "{}", result = """{"state":"SCANNING"}""")
                }),
                DescriptorGroup("Configuration", methods = listOf("getConfig", "setConfig", "resetConfig").map { method("sunmi.scanner.ss2222.config.$it", "sunmi.scanner.ss2222") }),
                DescriptorGroup(
                    "SSI diagnostics",
                    methods = listOf("ssi.getRevision", "ssi.beep", "ssi.led").map { method("sunmi.scanner.ss2222.$it", "sunmi.scanner.ss2222", experimental = true) },
                    events = listOf("barcode", "stateChanged", "error").map { event("sunmi.scanner.ss2222.$it", "sunmi.scanner.ss2222") },
                ),
            ),
            binds = listOf(InterfaceBinding("barcodeScanner", 100)),
            settings = listOf(
                PluginSetting("disableBetweenScans", "Disable the scanner between scans", "HAL disables the scanner and enables it only for trigger / startContinuous. Turn off to keep it reading every barcode in front of it, as it does without HAL; HAL then reports each one as an event.", true),
                PluginSetting("dataMode", "Use data mode (no keyboard)", "HAL switches the scanner to its TTDATA USB mode: it stops typing every code as a keyboard and reads about twice as fast.", true),
            ),
            rules = listOf(usb(0x324F, 0x0113)),
        )

        private fun group(name: String?, vararg methods: MethodDescriptor, events: List<dev.duma.android.hal.contract.EventDescriptor> = emptyList()) =
            DescriptorGroup(name, methods.toList(), events)

        /** A plugin with [count] methods in four groups and some long examples, for filter and scrolling checks. */
        fun bulkPlugin(count: Int = 25): FakePlugin {
            val groups = listOf("Session", "Cards", "Keys", "Diagnostics")
            val long = """{"records":[${(1..40).joinToString(",") { """{"id":$it,"track1":"%B4111111111111111^DOE/JOHN^2912101","track2":";4111111111111111=2912101?","ok":true}""" }}]}"""
            val methods = (1..count).map { i ->
                method("bulk.reader.${groups[i % 4].lowercase()}.op$i", "bulk.reader", superRequired = i % 7 == 0, experimental = i % 11 == 0, params = if (i % 5 == 0) long else """{"slot":$i}""", result = if (i % 3 == 0) long else "{}")
            }
            return FakePlugin(
                "bulk.reader", "Bulk Card Reader", 2,
                groups = groups.mapIndexed { gi, g -> DescriptorGroup(g, methods.filterIndexed { i, _ -> (i + 1) % 4 == gi }) },
                capabilities = listOf("bulk.reader", "cards"),
            )
        }

        /** About 15 plugins in every state, like a Sunmi terminal with a few bundles. */
        fun FakeHardware.fullDevice() = apply {
            builtIn(definer(lightContract, "Light"))
            builtIn(definer(scannerContract, "Barcode Scanner"))
            builtIn(definer(contract("magneticCardReader", listOf(method("magneticCardReader.read", "magneticCardReader"))), "Magnetic Card Reader"))
            builtIn(definer(contract("demo", listOf(method("demo.echo", "demo"))), "Demo"))
            builtIn(
                FakePlugin(
                    "dymo.m10", "Dymo M10 Postal Scale", 2, defines = listOf(scaleContract),
                    groups = listOf(DescriptorGroup(methods = listOf(method("dymo.m10.read", "scale")), events = listOf(event("dymo.m10.weight", "scale")))),
                    binds = listOf(InterfaceBinding("scale")),
                ),
            )
            printerWith5Providers(sunmiPrinterDefines = listOf(scaleContract))
            builtIn(ss2222())
            builtIn(
                FakePlugin(
                    "sunmi.card", "Sunmi Card Reader", 2, capabilities = listOf("card.reader"),
                    groups = listOf(
                        DescriptorGroup(
                            null,
                            listOf(method("sunmi.card.read", "sunmi.card"), method("sunmi.card.readNfc", "sunmi.card", experimental = true), method("sunmi.card.status", "sunmi.card")),
                            listOf(event("sunmi.card.swiped", "sunmi.card"), event("sunmi.card.field", "sunmi.card", experimental = true)),
                        ),
                    ),
                    binds = listOf(InterfaceBinding("magneticCardReader", 10)),
                    rules = listOf(usb(0x1A86, 0x7523)),
                ),
            )
            external(
                FakePlugin(
                    "msr605x", "MSR605X Card Reader/Writer", 4, capabilities = listOf("msr605x"),
                    groups = listOf(DescriptorGroup(null, listOf(method("msr605x.read"), method("msr605x.write"), method("msr605x.erase")), listOf(event("msr605x.swiped")))),
                    binds = listOf(InterfaceBinding("magneticCardReader", 20)),
                    rules = listOf(usb(0x0801, 0x0003), usb(0x1A86, 0x7523)),
                ),
            )
            builtIn(FakePlugin("sunmi.device", "Sunmi Device Info", groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.device.info", "sunmi.device"))))))
            builtIn(
                FakePlugin(
                    "sunmi.kiosk", "Sunmi Kiosk Mode", experimental = true, capabilities = listOf("kiosk"),
                    groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.kiosk.enter", "sunmi.kiosk"), method("sunmi.kiosk.exit", "sunmi.kiosk")))),
                ),
            )
            builtIn(FakePlugin("sunmi.lab", "Sunmi Lab", experimental = true, groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.lab.x"))))))
            builtIn(FakePlugin("sunmi.light", "Sunmi Status Light", binds = listOf(InterfaceBinding("light")), capabilities = listOf("sunmi.light")))
            registry.setPluginAvailability("sunmi.light", false)
            builtIn(FakePlugin("serial.scale", "Serial Scale", groups = listOf(DescriptorGroup(methods = listOf(method("serial.scale.read"))))))
            registry.setPluginAvailability("serial.scale", false)
            builtIn(FakePlugin("sunmi.nfc", "Sunmi NFC", supported = false, groups = listOf(DescriptorGroup(methods = listOf(method("sunmi.nfc.read", "sunmi.nfc"))))))
            builtIn(
                FakePlugin(
                    "demo.alpha", "[Demo] Alpha (uppercase)", binds = listOf(InterfaceBinding("demo")),
                    groups = listOf(DescriptorGroup(methods = listOf(method("demo.alpha.ping")))),
                ),
            )
            builtIn(bulkPlugin())
            experimental.enablePlugin("sunmi.kiosk")
        }
    }
}