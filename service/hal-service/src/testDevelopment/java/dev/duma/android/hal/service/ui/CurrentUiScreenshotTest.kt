package dev.duma.android.hal.service.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.navigation.NavigationView
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.plugins.generic.BarcodeScannerInterface
import dev.duma.android.hal.plugins.generic.LightInterface
import dev.duma.android.hal.plugins.generic.MagneticCardReaderInterface
import dev.duma.android.hal.plugins.generic.PrinterInterface
import dev.duma.android.hal.plugins.generic.ScaleInterface
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoBetaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface
import dev.duma.android.hal.service.auth.DeviceKeyManager
import dev.duma.android.hal.service.auth.GrantOverlayDialog
import dev.duma.android.hal.service.auth.GrantPermissionActivity
import dev.duma.android.hal.service.auth.TokenDao
import dev.duma.android.hal.service.auth.TokenEntity
import dev.duma.android.hal.service.config.BroadcastConfig
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import dev.duma.android.hal.service.config.ServerConfig
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.service.service.DashboardActivity
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.service.InterfaceDetailActivity
import dev.duma.android.hal.service.service.PluginDetailActivity
import dev.duma.android.hal.transport.core.CommandHandler
import dev.duma.android.hal.transport.core.CommandTransport
import dev.duma.android.hal.transport.core.EventTransport
import dev.duma.android.hal.transport.core.TransportConfig
import dev.duma.android.hal.transport.core.TransportRegistry
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.CompletableDeferred
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.io.FileOutputStream
import java.time.Instant

/**
 * Throwaway screenshot harness: renders every screen/state of the HAL Service app without a device
 * and writes PNGs to [OUT_DIR]. Not a regression test (it asserts nothing).
 * Opt-in: skipped unless `-Phal.screenshots=true` (see SCREENSHOTS.md).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CurrentUiScreenshotTest {

    // ------------------------------------------------------------------------------------------
    // Device / theme matrix
    // ------------------------------------------------------------------------------------------

    private class Cfg(val tag: String, val qualifiers: String)

    private val phoneLight = Cfg("phone-light", "w411dp-h891dp-port-notnight-xxhdpi")
    private val phoneDark = Cfg("phone-dark", "w411dp-h891dp-port-night-xxhdpi")
    private val posLight = Cfg("pos-light", "w1280dp-h800dp-land-notnight-mdpi")
    private val phones get() = listOf(phoneLight, phoneDark)
    private val phonesAndPos get() = listOf(phoneLight, phoneDark, posLight)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun shots(cfgs: List<Cfg>, block: (Cfg) -> Unit) {
        for (cfg in cfgs) {
            RuntimeEnvironment.setQualifiers(cfg.qualifiers)
            block(cfg)
        }
    }

    private fun path(name: String, cfg: Cfg) = "$OUT_DIR/$name-${cfg.tag}.png".also { File(OUT_DIR).mkdirs() }

    // ------------------------------------------------------------------------------------------
    // Fake data
    // ------------------------------------------------------------------------------------------

    private class FakeCommandTransport(
        override val transportId: String,
        override val displayName: String,
        override val isRunning: Boolean
    ) : CommandTransport {
        override fun start(handler: CommandHandler, config: TransportConfig) {}
        override fun stop() {}
    }

    private class FakeEventTransport(
        override val transportId: String,
        override val displayName: String,
        override val isRunning: Boolean,
        override val isToggleable: Boolean,
        override var isEnabled: Boolean
    ) : EventTransport {
        override fun start(config: TransportConfig) {}
        override fun stop() {}
        override fun pushEvent(eventName: String, jsonData: String, source: String) {}
    }

    private class FakePlugin(
        override val pluginId: String,
        private val name: String,
        override val version: Int = 1,
        private val supported: Boolean = true,
        private val experimental: Boolean = false,
        private val groups: List<DescriptorGroup> = emptyList(),
        private val interfaces: List<InterfaceBinding> = emptyList(),
        private val settings: List<PluginSetting> = emptyList(),
        private val rules: List<KeyboardFilterRule> = emptyList(),
        private val capabilities: List<String> = listOf(pluginId)
    ) : HalPlugin {
        override fun isSupported() = supported
        override fun getCapabilities() = capabilities
        override fun getDescriptor() = PluginDescriptor(
            pluginId = pluginId, name = name, version = version, experimental = experimental,
            capabilities = capabilities, groups = groups, interfaces = interfaces
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.unsupportedMethod(method)
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
        override fun getSettings() = settings
        override fun getKeyboardFilterRules() = rules
    }

    private fun m(
        name: String, desc: String, perm: String, params: String = "{}", out: String = """{"ok":true}""",
        superReq: Boolean = false, exp: Boolean = false
    ) = MethodDescriptor(name, desc, perm, superReq, exp, params, out)

    private fun e(name: String, desc: String, perm: String, example: String, exp: Boolean = false) =
        EventDescriptor(name, desc, perm, exp, example)

    private fun fakeTokens(): List<TokenEntity> {
        val t0 = Instant.parse("2026-11-30T09:15:00Z").toEpochMilli()
        return listOf(
            TokenEntity(
                id = 1, token = "hal_9f3a7c01d2e84b55a1c0b7e9d3f2a468", clientId = "pos-frontend", clientType = "web",
                permissions = "printer.*,barcodeScanner.read,magneticCardReader.read", grantedBy = "user",
                grantedAt = t0 - 3 * 3600_000, expiresAt = t0 + 21 * 3600_000,
                boundPackageName = null, boundCertHash = null, boundOrigin = "https://pos.example-shop.com"
            ),
            TokenEntity(
                id = 2, token = "hal_c4d81e7720ab9f31de05a6b8c7712e90", clientId = "Acme Cashier", clientType = "android",
                permissions = "*", grantedBy = "user", grantedAt = t0 - 26 * 3600_000, expiresAt = null,
                boundPackageName = "com.acme.cashier",
                boundCertHash = "3fa91c0b7de4a85516c2f09d4e8b7a31c5d6e0f2b9a8471d3c6e5f4a2b1c0d9e",
                boundOrigin = null
            ),
            TokenEntity(
                id = 3, token = "hal_0b12aa93f7c64d18e5a3b2c1d0f9e8a7", clientId = "dev-portal-test", clientType = "web",
                permissions = "", grantedBy = "service_key:dev-42", grantedAt = t0 - 600_000, expiresAt = t0 + 3600_000,
                boundPackageName = null, boundCertHash = null, boundOrigin = "http://localhost:5173"
            ),
            TokenEntity(
                id = 4, token = "hal_e77d09c3b1a2f45068d9c7e1a3b5f2d4", clientId = "label-printer-bridge", clientType = "service",
                permissions = "printer.print,printer.printEscPos,printer.printTspl,printer.printZpl,printer.printImage,printer.cut,scale.read,light.on",
                grantedBy = "device_key", grantedAt = t0 - 7 * 24 * 3600_000L, expiresAt = t0 + 23 * 24 * 3600_000L,
                boundPackageName = "dev.duma.labelbridge", boundCertHash = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
                boundOrigin = null
            )
        )
    }

    private class FakeTokenDao(private var tokens: List<TokenEntity>) : TokenDao {
        override suspend fun getByToken(token: String) = tokens.firstOrNull { it.token == token }
        override suspend fun getAll() = tokens
        override fun observeAll() = kotlinx.coroutines.flow.flowOf(tokens)
        override suspend fun insert(entity: TokenEntity): Long { tokens = tokens + entity; return entity.id }
        override suspend fun deleteByToken(token: String) { tokens = tokens.filterNot { it.token == token } }
        override suspend fun deleteByClientId(clientId: String) { tokens = tokens.filterNot { it.clientId == clientId } }
        override suspend fun deleteExpired(now: Long) {}
        override suspend fun updateExpiry(token: String, expiresAt: Long) {}
        override suspend fun findCandidateTokens(
            clientId: String, grantedBy: String, boundPackageName: String?, boundCertHash: String?,
            boundOrigin: String?, now: Long
        ) = emptyList<TokenEntity>()
    }

    private fun buildPluginRegistry(): PluginRegistry {
        val reg = PluginRegistry()
        reg.interfacePreferenceConfig = InterfacePreferenceConfig(app)
        reg.experimentalConfig = ExperimentalConfig(app)

        // Real interface definers + demo providers from the generic plugin libraries.
        reg.registerBuiltIn(PrinterInterface())
        reg.registerBuiltIn(BarcodeScannerInterface())
        reg.registerBuiltIn(MagneticCardReaderInterface())
        reg.registerBuiltIn(ScaleInterface())
        reg.registerBuiltIn(LightInterface())
        reg.registerBuiltIn(DemoInterface())
        reg.registerBuiltIn(DemoAlphaPlugin())
        reg.registerBuiltIn(DemoBetaPlugin())

        // Built-in printer: settings, methods, events, interface binding.
        reg.registerBuiltIn(FakePlugin(
            "sunmi.printer", "Sunmi Printer", version = 3,
            capabilities = listOf("printer", "print", "receipt"),
            interfaces = listOf(InterfaceBinding("printer", priority = 100, features = listOf("escpos", "tspl", "image", "cut"))),
            settings = listOf(
                PluginSetting("autoCut", "Cut the paper after every receipt",
                    "When enabled the cutter fires after each print job; disable for continuous label rolls.", true),
                PluginSetting("beep", "Beep when a print job finishes", "", false),
                PluginSetting("density", "High print density",
                    "Darker output, slower printing and more paper-roll heat; recommended only for thin thermal paper.", false)
            ),
            groups = listOf(
                DescriptorGroup("Printing", methods = listOf(
                    m("sunmi.printer.print", "Prints plain text lines with optional alignment and font size.", "sunmi.printer.print",
                        """{"lines":["HAL Cafe","Latte x2   7.00","TOTAL     7.00"],"align":"center","fontSize":24}""",
                        """{"jobId":"j-1042","status":"queued"}"""),
                    m("sunmi.printer.printEscPos", "Sends raw ESC/POS command bytes (base64) to the printer.", "sunmi.printer.raw",
                        """{"data":"G0AbYQFIQUwgQ2FmZQ0K"}""", """{"jobId":"j-1043","status":"queued"}""", superReq = true),
                    m("sunmi.printer.cut", "Cuts the paper (full or partial cut).", "sunmi.printer.print",
                        """{"mode":"partial"}""", """{"ok":true}""")
                )),
                DescriptorGroup("Status", methods = listOf(
                    m("sunmi.printer.getStatus", "Returns the current printer status (paper, cover, overheat).", "sunmi.printer.status",
                        "{}", """{"paper":"ok","cover":"closed","overheat":false}""")
                ), events = listOf(
                    e("sunmi.printer.statusChanged", "Fired when paper, cover or temperature state changes.", "sunmi.printer.status",
                        """{"paper":"out","cover":"closed","overheat":false}"""),
                    e("sunmi.printer.jobFinished", "Fired when a queued print job completes.", "sunmi.printer.print",
                        """{"jobId":"j-1042","result":"ok"}""")
                ))
            )
        ))
        reg.registerBuiltIn(FakePlugin(
            "sunmi.scanner", "Sunmi Scanner", version = 2,
            capabilities = listOf("scanner", "barcode"),
            interfaces = listOf(InterfaceBinding("barcodeScanner", priority = 100)),
            groups = listOf(DescriptorGroup(
                methods = listOf(
                    m("sunmi.scanner.startScan", "Starts the integrated laser scanner.", "sunmi.scanner.scan", "{}", """{"scanning":true}"""),
                    m("sunmi.scanner.stopScan", "Stops scanning.", "sunmi.scanner.scan", "{}", """{"scanning":false}""")
                ),
                events = listOf(e("sunmi.scanner.scanned", "A barcode was scanned.", "sunmi.scanner.scan",
                    """{"code":"5901234123457","symbology":"EAN13"}"""))
            ))
        ))
        reg.registerBuiltIn(FakePlugin(
            "sunmi.device", "Sunmi Device Info", version = 1,
            capabilities = listOf("device.info"),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("sunmi.device.getInfo", "Returns model, serial number and firmware of the terminal.", "sunmi.device.info",
                    "{}", """{"model":"D2s","serial":"D2S1234567890","firmware":"2.1.8"}""")
            )))
        ))

        // Built-in card reader with experimental methods mixed in, and a keyboard filter rule.
        reg.registerBuiltIn(FakePlugin(
            "sunmi.card", "Sunmi Card Reader", version = 2,
            capabilities = listOf("card.reader"),
            interfaces = listOf(InterfaceBinding("magneticCardReader", priority = 50)),
            rules = listOf(KeyboardFilterRule.UsbDevice(0x1A86, 0x7523)),
            groups = listOf(DescriptorGroup(
                methods = listOf(
                    m("sunmi.card.read", "Waits for a magnetic stripe swipe and returns the tracks.", "sunmi.card.read",
                        """{"timeoutMs":15000}""", """{"track1":"%B4111111111111111^DOE/JOHN^2912...","track2":";4111111111111111=2912...?"}"""),
                    m("sunmi.card.readNfc", "Reads an NFC card UID (preview).", "sunmi.card.read", "{}", """{"uid":"04A2243A"}""", exp = true),
                    m("sunmi.card.emvTransaction", "Runs a raw EMV transaction (preview, may change).", "sunmi.card.emv",
                        """{"amount":1250}""", """{"result":"approved"}""", superReq = true, exp = true)
                ),
                events = listOf(
                    e("sunmi.card.swiped", "A card was swiped through the stripe reader.", "sunmi.card.read", """{"track2":";411111...?"}"""),
                    e("sunmi.card.nfcDetected", "An NFC tag entered the field (preview).", "sunmi.card.read", """{"uid":"04A2243A"}""", exp = true)
                )
            ))
        ))

        // Experimental plugin (as a whole), opted in by the user below.
        reg.registerBuiltIn(FakePlugin(
            "sunmi.kiosk", "Sunmi Kiosk Mode", version = 1, experimental = true,
            capabilities = listOf("kiosk"),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("sunmi.kiosk.enable", "Locks the device into the given app.", "sunmi.kiosk.control", """{"package":"com.acme.cashier"}""", superReq = true),
                m("sunmi.kiosk.disable", "Leaves kiosk mode.", "sunmi.kiosk.control", "{}", superReq = true)
            )))
        ))
        // Experimental plugin that stays opted out (dimmed in the list).
        reg.registerBuiltIn(FakePlugin(
            "sunmi.network", "Sunmi Network Config", version = 1, experimental = true,
            capabilities = listOf("network.config"),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("sunmi.network.setStaticIp", "Sets a static IPv4 address.", "sunmi.network.control", """{"ip":"192.168.1.50"}""", superReq = true)
            )))
        ))

        // Unavailable: loaded, hardware absent right now (also a printer + light provider).
        reg.registerBuiltIn(FakePlugin(
            "sunmi.statuslight", "Sunmi Status Light", version = 1,
            capabilities = listOf("statuslight"),
            interfaces = listOf(InterfaceBinding("light", priority = 50, features = listOf("multiFlash"))),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("sunmi.statuslight.set", "Sets the status light color.", "sunmi.statuslight.set", """{"color":"green"}""")
            )))
        ))
        reg.registerBuiltIn(FakePlugin(
            "legacy.printer", "Legacy Serial Printer", version = 1,
            capabilities = listOf("legacy.printer"),
            interfaces = listOf(InterfaceBinding("printer", priority = 40, features = listOf("escpos"))),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("legacy.printer.print", "Prints over the serial port.", "legacy.printer.print", """{"text":"hello"}""")
            )))
        ))

        // Unsupported on this device.
        reg.registerBuiltIn(FakePlugin(
            "sunmi.nfc", "Sunmi NFC", version = 1, supported = false,
            capabilities = listOf("nfc"),
            groups = listOf(DescriptorGroup(
                methods = listOf(m("sunmi.nfc.poll", "Polls for an NFC tag.", "sunmi.nfc.read", "{}", """{"uid":"04A2243A"}""")),
                events = listOf(e("sunmi.nfc.tag", "An NFC tag was detected.", "sunmi.nfc.read", """{"uid":"04A2243A"}"""))
            ))
        ))
        reg.registerBuiltIn(FakePlugin(
            "sunmi.label", "Sunmi Label Printer", version = 1, supported = false,
            capabilities = listOf("label.printer"),
            interfaces = listOf(InterfaceBinding("printer", priority = 30, features = listOf("tspl"))),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("sunmi.label.print", "Prints a TSPL label.", "sunmi.label.print", """{"tspl":"SIZE 40 mm,30 mm"}""")
            )))
        ))

        // External plugins (bundle APKs).
        reg.registerExternal(FakePlugin(
            "msr605x", "MSR605X Card Reader/Writer", version = 4,
            capabilities = listOf("msr605x"),
            interfaces = listOf(InterfaceBinding("magneticCardReader", priority = 100, features = listOf("read", "write"))),
            rules = listOf(KeyboardFilterRule.UsbDevice(0x0801, 0x0003), KeyboardFilterRule.UsbDevice(0x1A86, 0x7523)),
            groups = listOf(DescriptorGroup(
                methods = listOf(
                    m("msr605x.read", "Reads tracks 1-3 of a swiped card.", "msr605x.read", """{"tracks":[1,2,3]}""",
                        """{"track1":"%A1234^...","track2":";123456=...?","track3":null}"""),
                    m("msr605x.write", "Writes tracks to a card (HiCo).", "msr605x.write", """{"track2":";123456=2912?"}""",
                        """{"ok":true}""", superReq = true),
                    m("msr605x.erase", "Erases tracks of a card.", "msr605x.write", """{"tracks":[1,2,3]}""", superReq = true)
                ),
                events = listOf(e("msr605x.swiped", "A card was swiped through the MSR605X.", "msr605x.read", """{"track2":";123456=2912?"}"""))
            ))
        ), "dev.duma.android.hal.bundle.msr605x")
        reg.registerExternal(FakePlugin(
            "dymo.m10", "Dymo M10 Postal Scale", version = 2,
            capabilities = listOf("dymo.m10"),
            interfaces = listOf(InterfaceBinding("scale", priority = 100)),
            groups = listOf(DescriptorGroup(
                methods = listOf(m("dymo.m10.read", "Reads the current weight.", "dymo.m10.read", "{}",
                    """{"weight":0.245,"unit":"kg","stable":true}""")),
                events = listOf(e("dymo.m10.weightChanged", "The weight on the scale changed.", "dymo.m10.read",
                    """{"weight":0.250,"unit":"kg","stable":false}"""))
            ))
        ), "dev.duma.android.hal.bundle.dymo")
        reg.registerExternal(FakePlugin(
            "bt.printer", "Bluetooth ESC/POS Printer", version = 1,
            capabilities = listOf("bt.printer"),
            interfaces = listOf(InterfaceBinding("printer", priority = 80, features = listOf("escpos", "image"))),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("bt.printer.print", "Prints text to the paired Bluetooth printer.", "bt.printer.print", """{"text":"hello"}""")
            )))
        ), "dev.duma.android.hal.bundle.btprinter")
        reg.registerExternal(FakePlugin(
            "usb.printer", "USB ESC/POS Printer", version = 1,
            capabilities = listOf("usb.printer"),
            interfaces = listOf(InterfaceBinding("printer", priority = 60, features = listOf("escpos", "cut"))),
            groups = listOf(DescriptorGroup(methods = listOf(
                m("usb.printer.print", "Prints text to the USB printer.", "usb.printer.print", """{"text":"hello"}""")
            )))
        ), "dev.duma.android.hal.bundle.usbprinter")

        reg.setPluginAvailability("sunmi.statuslight", false)
        reg.setPluginAvailability("legacy.printer", false)
        reg.setInterfaceEnabled("printer", "usb.printer", false)
        reg.setInterfaceEnabled("light", "sunmi.statuslight", true)
        return reg
    }

    private fun buildTransports(): TransportRegistry = TransportRegistry().apply {
        registerCommand(FakeCommandTransport("aidl", "AIDL", true))
        registerCommand(FakeCommandTransport("ws", "WebSocket", true))
        registerCommand(FakeCommandTransport("http", "HTTP REST", true))
        registerCommand(FakeCommandTransport("intent", "Android Intent", true))
        registerEvent(FakeEventTransport("aidl", "AIDL", isRunning = true, isToggleable = false, isEnabled = true))
        registerEvent(FakeEventTransport("ws", "WebSocket", isRunning = true, isToggleable = true, isEnabled = true))
        registerEvent(FakeEventTransport("broadcast", "Android Broadcast", isRunning = false, isToggleable = true, isEnabled = false))
    }

    private fun setStatic(name: String, value: Any?) {
        HalService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, value)
    }

    private fun serviceRunning(host: String = "127.0.0.1", port: Int = 8400) {
        val registry = buildPluginRegistry()
        setStatic("isServiceRunning", true)
        setStatic("transportRegistry", buildTransports())
        setStatic("pluginRegistry", registry)
        setStatic("tokenDao", FakeTokenDao(fakeTokens()))
        setStatic("broadcastConfig", BroadcastConfig(app).also {
            it.enableEvent("sunmi.scanner.scanned"); it.enableEvent("sunmi.card.swiped"); it.enableEvent("dymo.m10.weightChanged")
        })
        setStatic("experimentalConfig", ExperimentalConfig(app).also { it.enablePlugin("sunmi.kiosk") })
        setStatic("interfacePreferenceConfig", registry.interfacePreferenceConfig)
        setStatic("serverConfig", ServerConfig(app))
        setStatic("boundHost", host)
        setStatic("boundPort", port)
    }

    private fun serviceStopped() {
        setStatic("isServiceRunning", false)
        for (n in listOf("transportRegistry", "pluginRegistry", "tokenDao", "broadcastConfig", "experimentalConfig",
            "interfacePreferenceConfig", "serverConfig")) setStatic(n, null)
        setStatic("boundHost", "127.0.0.1")
        setStatic("boundPort", 8400)
    }

    private fun grantPermissions(overlay: Boolean, notifications: Boolean) {
        ShadowSettings.setCanDrawOverlays(overlay)
        if (notifications) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        else shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Before
    fun setUp() {
        ScreenshotConfig.assumeEnabled()
        File(OUT_DIR).mkdirs()
        grantPermissions(overlay = true, notifications = true)
        serviceRunning()
    }

    // ------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------

    private fun settle(ms: Long = 300) {
        repeat((ms / 50).toInt()) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <V : View> collect(v: View, cls: Class<V>, out: MutableList<V>) {
        if (cls.isInstance(v)) out += cls.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), cls, out)
    }

    private inline fun <reified V : View> View.findAll(): List<V> =
        mutableListOf<V>().also { collect(this, V::class.java, it) }

    private inline fun <reified T : Activity> open(intent: Intent? = null, block: (T) -> Unit) {
        val controller = if (intent == null) Robolectric.buildActivity(T::class.java)
        else Robolectric.buildActivity(T::class.java, intent)
        controller.setup()
        settle()
        try {
            block(controller.get())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun pluginIntent(pluginId: String?) = Intent(app, PluginDetailActivity::class.java).apply {
        if (pluginId != null) putExtra(PluginDetailActivity.EXTRA_PLUGIN_ID, pluginId)
    }

    private fun interfaceIntent(id: String) = Intent(app, InterfaceDetailActivity::class.java).apply {
        putExtra(InterfaceDetailActivity.EXTRA_INTERFACE_ID, id)
    }

    private fun goTo(a: DashboardActivity, section: Int) {
        val nav = a.window.decorView.findAll<NavigationView>().first()
        nav.setCheckedItem(section)
        nav.menu.performIdentifierAction(section, 0)
        settle()
    }

    private fun clickButton(a: Activity, startsWith: String) {
        val b = a.window.decorView.findAll<Button>().firstOrNull { it.text.toString().startsWith(startsWith) }
            ?: error("button '$startsWith' not found")
        b.performClick()
        settle(150)
    }

    private fun clickAllButtons(a: Activity, containing: String) {
        a.window.decorView.findAll<Button>().filter { it.text.toString().contains(containing) }.forEach { it.performClick() }
        settle(150)
    }

    /** Viewport shot of the whole screen, dialogs included. */
    private fun shoot(name: String, cfg: Cfg) {
        settle(100)
        captureScreenRoboImage(path(name, cfg))
    }

    /** Dialog on a dimmed full-screen backdrop (the window capture crops dialogs oddly). */
    private fun shootDialog(a: Activity?, name: String, cfg: Cfg) {
        settle(100)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val decor = dialog.window!!.decorView
        val dm = app.resources.displayMetrics
        val bmp = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val night = cfg.tag.contains("dark")
        canvas.drawColor(if (night) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        // Dim like windowDimAmount (0.6 approximately for dialogs).
        canvas.drawColor(0x99000000.toInt())
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(decor.width.takeIf { it > 0 } ?: dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST)
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        println("DIALOG $name decor=${decor.width}x${decor.height} screen=${dm.widthPixels}x${dm.heightPixels}")
        canvas.save()
        canvas.translate(0f, (dm.heightPixels - decor.height) / 2f)
        decor.draw(canvas)
        canvas.restore()
        FileOutputStream(path(name, cfg)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Full-length shot: toolbar plus the whole scrollable content, as if the screen were infinitely tall. */
    private fun shootFull(a: Activity, name: String, cfg: Cfg) {
        settle(100)
        val root = a.window.decorView
        val toolbar = root.findAll<Toolbar>().firstOrNull()
        val scroll = root.findAll<ScrollView>().firstOrNull() ?: return
        val inner = scroll.getChildAt(0)
        val top = toolbar?.bottom ?: 0
        val bmp = Bitmap.createBitmap(root.width, top + inner.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val tv = TypedValue()
        a.theme.resolveAttribute(android.R.attr.colorBackground, tv, true)
        canvas.drawColor(tv.data)
        if (toolbar != null) {
            canvas.save(); canvas.translate(toolbar.left.toFloat(), toolbar.top.toFloat()); toolbar.draw(canvas); canvas.restore()
        }
        canvas.save()
        canvas.translate(inner.left.toFloat() + scroll.left, top.toFloat())
        inner.draw(canvas)
        canvas.restore()
        FileOutputStream(path("$name-full", cfg)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ------------------------------------------------------------------------------------------
    // Dashboard
    // ------------------------------------------------------------------------------------------

    @Test
    fun dashboardRunning() = shots(phonesAndPos) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            shoot("01-dashboard-running", cfg)
            if (cfg !== posLight) shootFull(a, "01-dashboard-running", cfg)
        }
    }

    @Test
    fun dashboardLan() = shots(phones) { cfg ->
        serviceRunning(host = "0.0.0.0", port = 8400)
        ServerConfig(app).apply { setLanAccessAsLocal(true); setCustomPortEnabled(true); setPort(8400) }
        open<DashboardActivity> { a ->
            shoot("02-dashboard-running-lan", cfg)
            shootFull(a, "02-dashboard-running-lan", cfg)
        }
    }

    @Test
    fun dashboardStopped() = shots(phones) { cfg ->
        serviceStopped()
        open<DashboardActivity> { a ->
            shoot("03-dashboard-stopped", cfg)
            goTo(a, 1)
            shoot("03b-transports-service-not-running", cfg)
        }
    }

    @Test
    fun drawerOpen() = shots(phones) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            val dl = a.window.decorView.findAll<DrawerLayout>().first()
            dl.openDrawer(GravityCompat.START, false)
            settle()
            shoot("04-drawer-open", cfg)
        }
    }

    // ------------------------------------------------------------------------------------------
    // Dashboard sections
    // ------------------------------------------------------------------------------------------

    @Test
    fun transports() = shots(phones) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            goTo(a, 1)
            shoot("05-transports", cfg)
        }
    }

    @Test
    fun broadcasts() = shots(phones) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            goTo(a, 2)
            shoot("06-broadcasts", cfg)
            shootFull(a, "06-broadcasts", cfg)
        }
    }

    @Test
    fun plugins() = shots(phonesAndPos) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            goTo(a, 3)
            shoot("07-plugins-collapsed", cfg)
            if (cfg !== posLight) shootFull(a, "07-plugins-collapsed", cfg)
            clickButton(a, "2 experimental")
            shoot("08-plugins-expanded", cfg)
            shootFull(a, "08-plugins-expanded", cfg)
        }
    }

    @Test
    fun interfaces() = shots(phones) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            goTo(a, 4)
            shoot("09-interfaces", cfg)
        }
    }

    @Test
    fun tokensEmpty() = shots(phones) { cfg ->
        serviceRunning()
        setStatic("tokenDao", FakeTokenDao(emptyList()))
        open<DashboardActivity> { a ->
            goTo(a, 5)
            settle(500)
            shoot("10-tokens-empty", cfg)
        }
    }

    @Test
    fun tokensListAndRevoke() = shots(phones) { cfg ->
        serviceRunning()
        open<DashboardActivity> { a ->
            goTo(a, 5)
            settle(500)
            shoot("11-tokens-list", cfg)
            val rv = a.window.decorView.findAll<RecyclerView>().first()
            val helper = (0 until rv.itemDecorationCount).map { rv.getItemDecorationAt(it) }
                .filterIsInstance<ItemTouchHelper>().first()
            val callback = ItemTouchHelper::class.java.getDeclaredField("mCallback").apply { isAccessible = true }.get(helper)
                as ItemTouchHelper.Callback
            val vh = rv.findViewHolderForAdapterPosition(0)!!
            val onSwiped = callback.javaClass.getDeclaredMethod("onSwiped", RecyclerView.ViewHolder::class.java, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
            onSwiped.invoke(callback, vh, ItemTouchHelper.LEFT)
            settle()
            shoot("12-tokens-revoke-dialog", cfg)
        }
    }

    @Test
    fun securityNotGranted() = shots(phones) { cfg ->
        serviceRunning()
        grantPermissions(overlay = false, notifications = false)
        open<DashboardActivity> { a ->
            goTo(a, 6)
            shoot("13-security-not-granted", cfg)
            shootFull(a, "13-security-not-granted", cfg)
        }
    }

    @Test
    fun securityGranted() = shots(phones) { cfg ->
        serviceRunning()
        grantPermissions(overlay = true, notifications = true)
        DeviceKeyManager(app.getSharedPreferences("hal_device_key", Context.MODE_PRIVATE)).apply {
            getOrCreateSecret(); setEnabled(true)
        }
        app.getSharedPreferences("hal_super", Context.MODE_PRIVATE).edit().putBoolean("allow_super_via_dialog", true).apply()
        open<DashboardActivity> { a ->
            goTo(a, 6)
            shoot("14-security-granted", cfg)
            shootFull(a, "14-security-granted", cfg)
        }
    }

    // ------------------------------------------------------------------------------------------
    // Plugin detail
    // ------------------------------------------------------------------------------------------

    @Test
    fun pluginDetailPrinter() = shots(phonesAndPos) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent("sunmi.printer")) { a ->
            shoot("15-plugin-detail-settings-methods-events", cfg)
            shootFull(a, "15-plugin-detail-settings-methods-events", cfg)
        }
    }

    @Test
    fun pluginDetailKeyboardFilter() = shots(phones) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent("msr605x")) { a ->
            shoot("16-plugin-detail-keyboard-filter-external", cfg)
            shootFull(a, "16-plugin-detail-keyboard-filter-external", cfg)
        }
    }

    @Test
    fun pluginDetailExperimental() = shots(phones) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent("sunmi.kiosk")) { a ->
            shoot("17-plugin-detail-experimental-plugin", cfg)
            shootFull(a, "17-plugin-detail-experimental-plugin", cfg)
        }
        open<PluginDetailActivity>(pluginIntent("sunmi.card")) { a ->
            shoot("18-plugin-detail-experimental-methods-collapsed", cfg)
            clickAllButtons(a, "experimental")
            shootFull(a, "18b-plugin-detail-experimental-methods-expanded", cfg)
        }
    }

    @Test
    fun pluginDetailUnsupported() = shots(phones) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent("sunmi.nfc")) { a ->
            shoot("19-plugin-detail-unsupported", cfg)
        }
    }

    @Test
    fun pluginDetailDefiner() = shots(phones) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent("interface.printer")) { a ->
            shoot("20-plugin-detail-interface-definer", cfg)
            shootFull(a, "20-plugin-detail-interface-definer", cfg)
        }
    }

    @Test
    fun pluginDetailNotFound() = shots(phones) { cfg ->
        serviceRunning()
        open<PluginDetailActivity>(pluginIntent(null)) { shoot("21-plugin-detail-not-found", cfg) }
        open<PluginDetailActivity>(pluginIntent("does.not.exist")) { shoot("21b-plugin-detail-descriptor-not-available", cfg) }
    }

    // ------------------------------------------------------------------------------------------
    // Interface detail
    // ------------------------------------------------------------------------------------------

    @Test
    fun interfaceDetail() = shots(phonesAndPos) { cfg ->
        serviceRunning()
        open<InterfaceDetailActivity>(interfaceIntent("printer")) { a ->
            shoot("22-interface-detail-printer-implementors", cfg)
            shootFull(a, "22-interface-detail-printer-implementors", cfg)
        }
    }

    @Test
    fun interfaceDetailDemoAndNotFound() = shots(phones) { cfg ->
        serviceRunning()
        open<InterfaceDetailActivity>(interfaceIntent("demo")) { a -> shoot("23-interface-detail-demo", cfg) }
        open<InterfaceDetailActivity>(interfaceIntent("nope")) { shoot("24-interface-detail-not-found", cfg) }
    }

    // ------------------------------------------------------------------------------------------
    // Permission dialogs
    // ------------------------------------------------------------------------------------------

    private fun grantIntent(
        pkg: String?, origin: String?, perms: Array<String>?, clientId: String = "pos-frontend"
    ) = Intent(app, GrantPermissionActivity::class.java).apply {
        putExtra(GrantPermissionActivity.EXTRA_CLIENT_ID, clientId)
        if (pkg != null) putExtra(GrantPermissionActivity.EXTRA_PACKAGE_NAME, pkg)
        if (origin != null) putExtra(GrantPermissionActivity.EXTRA_ORIGIN, origin)
        if (perms != null) putExtra(GrantPermissionActivity.EXTRA_REQUESTED_PERMISSIONS, perms)
        putExtra(GrantPermissionActivity.EXTRA_DEADLINE, System.currentTimeMillis() + 42_000)
    }

    @Test
    fun grantDialogs() = shots(phones) { cfg ->
        val pi = PackageInfo().apply {
            packageName = "com.acme.cashier"
            applicationInfo = android.content.pm.ApplicationInfo().apply {
                packageName = "com.acme.cashier"; nonLocalizedLabel = "Acme Cashier"
            }
        }
        shadowOf(app.packageManager).installPackage(pi)
        GrantPermissionActivity.pendingResult = CompletableDeferred()
        open<GrantPermissionActivity>(grantIntent("com.acme.cashier", null,
            arrayOf("printer.print", "barcodeScanner.read", "magneticCardReader.read"), "Acme Cashier")) {
            shootDialog(null, "25-grant-dialog-package", cfg)
        }
        GrantPermissionActivity.pendingResult = CompletableDeferred()
        open<GrantPermissionActivity>(grantIntent(null, "https://pos.example-shop.com", null)) {
            shootDialog(null, "26-grant-dialog-origin-all-permissions", cfg)
        }
        GrantPermissionActivity.pendingResult = CompletableDeferred()
        open<GrantPermissionActivity>(grantIntent("com.unknown.app", null, arrayOf("scale.read"), "unknown-client")) {
            shootDialog(null, "27-grant-dialog-unknown-package", cfg)
        }
    }

    @Test
    fun grantOverlayDialog() = shots(phones) { cfg ->
        GrantOverlayDialog.show(
            app, "pos-frontend", null, "https://pos.example-shop.com",
            listOf("printer.print", "barcodeScanner.read"), CompletableDeferred(), System.currentTimeMillis() + 42_000
        )
        settle()
        shootDialog(null, "28-grant-overlay-dialog", cfg)
    }

    companion object {
        val OUT_DIR: String get() = ScreenshotConfig.dir("current")
    }
}
