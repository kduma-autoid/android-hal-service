package dev.duma.android.hal.plugins.newland.ns021

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.SetupCode
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.common.usbscanner.AimSymbology
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.nls.NlsAim
import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.ns021.driver.Ns021Driver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicLong

/**
 * USB Host provider for the Newland NS021 handheld (Sunmi VID 324F). In USB HID POS mode (`0043`) HAL controls it like
 * the CEM200, over the same command protocol; in its factory USB keyboard mode (`0041`) HAL takes the keyboard from
 * Android and decodes its keystrokes, which only yields codes, and shows a notice with the setup codes that switch it.
 * One scanner at a time. See docs/spec/newland-ns021.md.
 */
class NewlandNs021ScannerPlugin internal constructor(
    private val appContext: Context?,
    private val newBeeper: (Context) -> Beeper,
    private val newDriver: (Context, Ns021Driver.Listener) -> Ns021Driver,
) : BaseHalPlugin() {
    constructor(appContext: Context? = null) : this(appContext, ::Beeper, ::Ns021Driver)

    override val pluginId = ID
    override val version = 1
    @Volatile private var callback: HalPluginEventCallback? = null
    @Volatile private var driver: Ns021Driver? = null
    @Volatile private var context: Context? = appContext?.applicationContext
    @Volatile private var pluginContext: PluginContext? = null
    private val generation = AtomicLong()
    private val commands = Mutex()

    /** [SETTING_DISABLE_WHEN_IDLE]: the scanner reads only for trigger / startContinuous, its own button included. */
    @Volatile private var disableWhenIdle = false
    /** [SETTING_DEVICE_BEEP]: HAL beeps on the device's speaker and the scanner stays silent. */
    @Volatile private var deviceBeepEnabled = true
    @Volatile private var readBeep = true
    @Volatile private var beeper: Beeper? = null
    @Volatile private var scope: CoroutineScope? = null

    override fun isSupported(): Boolean = context?.packageManager?.hasSystemFeature(PackageManager.FEATURE_USB_HOST) == true

    override fun getCapabilities() = listOf(ID)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_DISABLE_WHEN_IDLE,
            title = "Disable the scanner between scans",
            description = "The scanner reads only for trigger / startContinuous; its own trigger button does nothing " +
                "in between. Off: it reads whenever its button is pulled (or, in its stand, whenever a code is " +
                "presented), as without HAL, and HAL reports each code as an event. HID POS mode only.",
            default = false,
        ),
        PluginSetting(
            key = SETTING_DEVICE_BEEP,
            title = "Beep from the device's speaker",
            description = "HAL plays the good-read beep for every code it accepts, at the media volume, and keeps the " +
                "scanner itself silent. Turn off to let the scanner beep. Applies from the next connection; a scanner " +
                "in keyboard mode always beeps itself.",
            default = true,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        when (key) {
            SETTING_DEVICE_BEEP -> {
                deviceBeepEnabled = value
                driver?.muteScannerBeep = value
                applyScannerBeep()
            }
            SETTING_DISABLE_WHEN_IDLE -> {
                disableWhenIdle = value
                applyIdle()
            }
        }
    }

    override fun getSetupCodes(): List<SetupCode> = Ns021SetupCodes.all

    override fun getDescriptor(): PluginDescriptor = descriptor().let { if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental() }

    @Synchronized
    override fun initialize(pluginContext: PluginContext) {
        val epoch = generation.incrementAndGet()
        driver?.close()
        context = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        this.pluginContext = pluginContext
        disableWhenIdle = pluginContext.getBooleanSetting(SETTING_DISABLE_WHEN_IDLE, default = false)
        deviceBeepEnabled = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        readBeep = true
        beeper?.release()
        beeper = newBeeper(context!!)
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        pluginContext.setPluginAvailable(false)
        pluginContext.setNotices(emptyList())
        val listener = object : Ns021Driver.Listener {
            override fun onStateChanged(state: Ns021Driver.State) {
                if (generation.get() != epoch) return
                pluginContext.setPluginAvailable(state in READY_STATES)
                emit("$ID.stateChanged", buildJsonObject {
                    put("state", state.name)
                    put("mode", driver?.mode?.name)
                })
                if (state == Ns021Driver.State.IDLE) applyIdle()
            }

            override fun onModeChanged(mode: Ns021Driver.Mode?) {
                if (generation.get() != epoch) return
                pluginContext.setNotices(if (mode == Ns021Driver.Mode.KEYBOARD) listOf(Ns021SetupCodes.keyboardModeNotice) else emptyList())
            }

            override fun onBarcode(raw: ByteArray, terminator: ByteArray) {
                if (generation.get() != epoch) return
                // In keyboard mode the scanner's own beep cannot be turned off: no second one from the device.
                if (deviceBeepEnabled && readBeep && driver?.mode == Ns021Driver.Mode.HID_POS) beeper?.beep()
                emitBarcode(raw, terminator)
            }

            override fun onError(code: String, message: String) {
                if (generation.get() != epoch) return
                emit("$ID.error", buildJsonObject { put("code", code); put("message", message) })
            }
        }
        driver = newDriver(context!!, listener).also {
            it.muteScannerBeep = deviceBeepEnabled
            it.open()
        }
    }

    @Synchronized
    override fun dispose() {
        generation.incrementAndGet()
        scope?.cancel()
        scope = null
        val previous = driver
        driver = null
        previous?.close()
        beeper?.release()
        beeper = null
        callback = null
        pluginContext = null
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }

    override suspend fun onExecute(method: String, params: String): CommandResult = commands.withLock {
        try {
            val input = Json.parseToJsonElement(params.ifBlank { "{}" }) as? JsonObject
                ?: return@withLock CommandResult.badRequest("Parameters must be a JSON object")
            val operation = when (method) {
                "barcodeScanner.trigger" -> "trigger"
                "barcodeScanner.stop" -> "stop"
                else -> method.removePrefix("$ID.")
            }
            val body = when (operation) {
                "getStatus" -> {
                    JsonParams.checkKeys(input, emptySet())
                    status()
                }
                "trigger", "startContinuous" -> {
                    JsonParams.checkKeys(input, emptySet())
                    requireDriver().start(single = operation == "trigger")
                    buildJsonObject { if (method == "barcodeScanner.trigger") put("status", "scanning") }
                }
                "stop" -> {
                    JsonParams.checkKeys(input, emptySet())
                    requireDriver().stop()
                    buildJsonObject {}
                }
                "getDeviceInfo" -> {
                    JsonParams.checkKeys(input, emptySet())
                    deviceInfo(requireDriver().productInfo())
                }
                "getSymbologies" -> {
                    JsonParams.checkKeys(input, emptySet())
                    val keys = Ns021Settings.symbologies.values.map { it.first }
                    val values = requireDriver().read(keys)
                    JsonObject(Ns021Settings.symbologies.mapValues { (_, entry) -> flag(values[entry.first.toString()]) })
                }
                "setSymbologies" -> {
                    val values = Ns021Settings.parseSymbologies(input)
                    requireDriver().write(values)
                    buildJsonObject {}
                }
                "getSymbologyOptions" -> {
                    JsonParams.checkKeys(input, emptySet())
                    val keys = Ns021Settings.options.values.flatMap { it.values }.map { it.id }
                    val values = requireDriver().read(keys)
                    JsonObject(Ns021Settings.options.mapValues { (_, options) ->
                        JsonObject(options.mapValues { (_, option) ->
                            values[option.id.toString()]?.toIntOrNull()?.let(option::decode) ?: JsonNull
                        })
                    })
                }
                "setSymbologyOptions" -> {
                    val values = Ns021Settings.parseOptions(input)
                    requireDriver().write(values)
                    buildJsonObject {}
                }
                "isBeep" -> {
                    JsonParams.checkKeys(input, emptySet())
                    val enabled = if (deviceBeepEnabled) JsonPrimitive(readBeep)
                    else flag(requireDriver().read(listOf(NlsControl.GOOD_READ_BEEP)).values.single())
                    buildJsonObject { put("enabled", enabled) }
                }
                "setBeep" -> {
                    JsonParams.checkKeys(input, setOf("enabled"))
                    val enabled = JsonParams.boolean(input, "enabled")
                    if (deviceBeepEnabled) readBeep = enabled
                    else requireDriver().write(mapOf(NlsControl.GOOD_READ_BEEP to if (enabled) 1 else 0))
                    buildJsonObject {}
                }
                "beep" -> {
                    JsonParams.checkKeys(input, setOf("kind"))
                    val kind = if ("kind" in input) JsonParams.string(input, "kind") else "ok"
                    require(kind == "ok" || kind == "error") { "kind must be ok or error" }
                    // The NS021 cannot be told to beep (BEEPON is unknown to it): always the device's speaker.
                    if (kind == "error") beeper?.errorBeep() else beeper?.beep()
                    buildJsonObject {}
                }
                else -> return@withLock CommandResult.unsupportedMethod(method)
            }
            CommandResult.Success(body.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            CommandResult.badRequest(e.message ?: "Invalid parameters")
        } catch (e: ScannerException) {
            ScannerEvents.failure(e.code, e.message)
        }
    }

    private fun emitBarcode(raw: ByteArray, terminator: ByteArray) {
        var end = raw.size
        if (terminator.isNotEmpty() && raw.size >= terminator.size &&
            raw.copyOfRange(raw.size - terminator.size, raw.size).contentEquals(terminator)
        ) end -= terminator.size
        // Keyboard mode sends no AIM id, and a code may begin with what looks like one: trust it in HID POS mode only.
        val aimId = if (driver?.mode == Ns021Driver.Mode.HID_POS) AimSymbology.id(raw) else null
        val start = if (aimId != null) AimSymbology.LENGTH else 0
        val ean13Short = driver?.writtenValue(Ns021Settings.EAN13_CHECK_DIGIT) == 1
        val body = ScannerEvents.barcode(raw, start, end, aimId?.let { NlsAim.format(it, end - start, ean13Short) }, aimId)
        emit("$ID.barcode", body)
        emit("barcodeScanner.onScan", body)
    }

    private fun requireDriver(): Ns021Driver = driver ?: throw ScannerException("unavailable", "The NS021 is not initialized")

    private fun status(): JsonObject = buildJsonObject {
        val active = driver
        put("state", active?.state?.name ?: "DISCONNECTED")
        put("available", active?.state in READY_STATES)
        put("mode", active?.mode?.name)
        put("keyboardFilterEnabled", context?.let(KeyboardFilter::isEnabled) ?: false)
        put("disableWhenIdle", disableWhenIdle)
        put("deviceBeep", deviceBeepEnabled)
        put("device", active?.deviceInfo?.let(::deviceInfo) ?: active?.serialNumber?.let { serial ->
            buildJsonObject { put("model", MODEL); put("serialNumber", serial) }
        } ?: JsonNull)
    }

    private fun deviceInfo(info: NlsController.DeviceInfo): JsonObject = buildJsonObject {
        put("model", info.model)
        put("serialNumber", info.serialNumber)
        put("hardwareVersion", info.hardwareVersion)
        put("firmwareVersion", info.firmwareVersion)
        put("decoderVersion", info.decoderVersion)
    }

    private fun flag(value: String?) = when (value) {
        "0" -> JsonPrimitive(false)
        "1" -> JsonPrimitive(true)
        else -> JsonNull
    }

    /** Puts an idle scanner into its between-sessions state; keyboard mode and a busy scanner are left alone. */
    private fun applyIdle() {
        val epoch = generation.get()
        scope?.launch {
            commands.withLock {
                val active = driver
                if (generation.get() != epoch || active == null || active.state != Ns021Driver.State.IDLE) return@withLock
                try {
                    active.idle(readWhenIdle = !disableWhenIdle)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ScannerException) {
                    Log.w(TAG, "Could not set reading between scans (${e.code})")
                }
            }
        }
    }

    private fun applyScannerBeep() {
        scope?.launch {
            commands.withLock {
                val active = driver ?: return@withLock
                if (active.mode != Ns021Driver.Mode.HID_POS || active.state != Ns021Driver.State.IDLE) return@withLock
                try {
                    active.write(mapOf(NlsControl.GOOD_READ_BEEP to if (deviceBeepEnabled) 0 else 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ScannerException) {
                    Log.w(TAG, "The scanner's beep changes with the next connection (${e.code})")
                }
            }
        }
    }

    private fun emit(event: String, body: JsonObject) {
        try {
            callback?.onEvent(event, body.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Event callback failed for $event", e)
        }
    }

    private fun descriptor() = PluginDescriptor(
        pluginId = ID, name = "Newland: NS021 USB Scanner", version = version,
        description = "Newland NS021 handheld 2D barcode scanner (Sunmi), in USB HID POS mode; in its factory USB " +
            "keyboard mode HAL only receives its codes.",
        capabilities = getCapabilities(),
        interfaces = listOf(InterfaceBinding("barcodeScanner", priority = 104)),
        groups = listOf(
            DescriptorGroup("Scanning", methods = listOf(
                method("trigger", "Wait for one barcode until decoded or stopped. HID POS mode only."),
                method("stop", "Stop scanning; already idle is a successful no-op."),
                method("startContinuous", "Read each barcode presented to the scanner until stop. HID POS mode only."),
                method("getStatus", "Session state, USB mode (HID_POS, KEYBOARD or null while none is open), keyboard filter setting, whether the scanner is disabled between scans (the setting) and whether the device, not the scanner, beeps. device is null while no scanner is open; in keyboard mode only its model and serial number are known.",
                    output = "{\"state\":\"IDLE\",\"available\":true,\"mode\":\"HID_POS\",\"keyboardFilterEnabled\":false,\"disableWhenIdle\":false,\"deviceBeep\":true,\"device\":$EXAMPLE_DEVICE}"),
                method("getDeviceInfo", "Read the scanner's model, serial number, hardware, firmware and decoder versions. HID POS mode only.", output = EXAMPLE_DEVICE),
            )),
            DescriptorGroup("Configuration", methods = listOf(
                method("getSymbologies", "Read which symbologies are enabled; an unknown value is null.",
                    output = Ns021Settings.factorySymbologies.toString()),
                method("setSymbologies", "Enable or disable the given symbologies while idle; until the scanner loses power or HAL stops.",
                    params = Ns021Settings.factorySymbologies.toString()),
                method("getSymbologyOptions", "Read the check digit, add-on, ISSN/ISBN, UPC and other options; an unknown value is null.",
                    output = Ns021Settings.factoryOptions.toString()),
                method("setSymbologyOptions", "Change the given options while idle; until the scanner loses power or HAL stops.",
                    params = Ns021Settings.factoryOptions.toString()),
                method("isBeep", "Whether an accepted code beeps.", output = "{\"enabled\":true}"),
                method("setBeep", "Beep for accepted codes or not, until the plugin restarts.", params = "{\"enabled\":false}"),
                method("beep", "Play a sound, kind ok (default) or error, on the device's speaker (the NS021 cannot be told to beep).", params = "{\"kind\":\"ok\"}"),
            )),
            DescriptorGroup(events = listOf(
                EventDescriptor("$ID.barcode", "Decoded barcode. data is the bytes as UTF-8; rawData has the code's exact bytes, " +
                    "without the AIM id and the terminator the scanner adds. In keyboard mode format and aimId are null.", ID,
                    exampleEvent = "{\"data\":\"123\",\"format\":\"CODE128\",\"rawData\":\"MTIz\",\"aimId\":\"]C0\"}"),
                EventDescriptor("$ID.stateChanged", "Scanner lifecycle, USB mode or scan session changed.", ID,
                    exampleEvent = "{\"state\":\"IDLE\",\"mode\":\"HID_POS\"}"),
                EventDescriptor("$ID.error", "USB, protocol or configuration failure.", ID,
                    exampleEvent = "{\"code\":\"command_timeout\",\"message\":\"The scanner did not answer\"}"),
            )),
        ),
    )

    private fun method(name: String, description: String, params: String = "{}", output: String = "{}") =
        ScannerEvents.method(ID, name, description, params, output)

    companion object {
        const val ID = "newland.scanner.ns021"
        private const val TAG = "NS021"
        private const val MODEL = "NS021"
        private const val EXAMPLE_DEVICE =
            "{\"model\":\"NS021\",\"serialNumber\":\"ND10217500948\",\"hardwareVersion\":\"V1.2\",\"firmwareVersion\":\"1.00.015\",\"decoderVersion\":\"4.73.100.B129D1\"}"
        private const val SETTING_DISABLE_WHEN_IDLE = "disableWhenIdle"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"
        private val READY_STATES = setOf(Ns021Driver.State.IDLE, Ns021Driver.State.SCANNING)
    }
}
