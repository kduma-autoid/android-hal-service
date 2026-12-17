package dev.duma.android.hal.plugins.newland.cem200

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.common.usbscanner.AimSymbology
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.cem200.driver.Cem200Controller
import dev.duma.android.hal.plugins.newland.cem200.driver.Cem200Driver
import dev.duma.android.hal.plugins.newland.cem200.driver.Cem200UsbLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
 * USB Host provider for the Newland CEM200 (Sunmi "CPad Price Checker") in its factory keyboard mode. The scanner keeps
 * its USB identity; HAL opens its command channel with feature report FE and hands it back as a keyboard when it stops.
 * See docs/spec/newland-cem200.md.
 */
@HalPluginSpec("newland.scanner.cem200", "Newland: CEM200 USB Scanner", "Newland CEM200 2D barcode scanner accessory, available for the Sunmi CPad (as the Price Checker) and for the Sunmi FLEX 3.")
@HalProvider("barcodeScanner", 105, [])
class NewlandCem200ScannerPlugin internal constructor(
    private val appContext: Context?,
    private val newBeeper: (Context) -> Beeper,
    private val newDriver: (Context, Cem200Driver.Listener) -> Cem200Driver,
) : BaseHalPlugin() {
    constructor(appContext: Context? = null) : this(appContext, ::Beeper, ::Cem200Driver)

    override val pluginId = ID
    override val version = 1
    @Volatile private var callback: HalPluginEventCallback? = null
    @Volatile private var driver: Cem200Driver? = null
    @Volatile private var context: Context? = appContext?.applicationContext
    private val generation = AtomicLong()
    private val commands = Mutex()

    /** [SETTING_DISABLE_WHEN_IDLE] turned off: read whatever is presented, as without HAL. */
    @Volatile private var continuousEnabled = false
    /** [SETTING_DEVICE_BEEP]: HAL beeps on the device's speaker and the scanner stays silent. */
    @Volatile private var deviceBeepEnabled = true
    @Volatile private var readBeep = true
    @Volatile private var beeper: Beeper? = null
    @Volatile private var autoSession = false
    @Volatile private var autoFailures = 0
    @Volatile private var scope: CoroutineScope? = null

    override fun isSupported(): Boolean = context?.packageManager?.hasSystemFeature(PackageManager.FEATURE_USB_HOST) == true

    override fun getCapabilities() = listOf(ID)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_DISABLE_WHEN_IDLE,
            title = "Disable the scanner between scans",
            description = "HAL lets the scanner read only for trigger / startContinuous. Turn off to keep it reading every " +
                "barcode presented to it, as it does without HAL; HAL then reports each one as an event.",
            default = true,
        ),
        PluginSetting(
            key = SETTING_DEVICE_BEEP,
            title = "Beep from the device's speaker",
            description = "HAL plays the good-read beep for every code it accepts, at the media volume, and keeps the " +
                "scanner itself silent. Turn off to let the scanner beep. Applies from the next connection.",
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
                continuousEnabled = !value
                autoFailures = 0
                if (continuousEnabled) resumeContinuous() else stopAutoSession()
            }
        }
    }

    /** Before HAL opens it, and if HAL is killed, the scanner types codes as a keyboard; the filter swallows them. */
    override fun getKeyboardFilterRules(): List<KeyboardFilterRule> =
        listOf(KeyboardFilterRule.UsbDevice(Cem200UsbLink.VENDOR_ID, Cem200UsbLink.PRODUCT_ID_KEYBOARD))



    @Synchronized
    override fun initialize(pluginContext: PluginContext) {
        val epoch = generation.incrementAndGet()
        driver?.close()
        context = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        continuousEnabled = !pluginContext.getBooleanSetting(SETTING_DISABLE_WHEN_IDLE, default = true)
        deviceBeepEnabled = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        readBeep = true
        beeper?.release()
        beeper = newBeeper(context!!)
        autoSession = false
        autoFailures = 0
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        pluginContext.setPluginAvailable(false)
        val listener = object : Cem200Driver.Listener {
            override fun onStateChanged(state: Cem200Driver.State) {
                if (generation.get() != epoch) return
                pluginContext.setPluginAvailable(state in READY_STATES)
                if (state != Cem200Driver.State.SCANNING) autoSession = false
                emitStateChanged(buildJsonObject { put("state", state.name) })
                if (state == Cem200Driver.State.IDLE) resumeContinuous()
            }

            override fun onBarcode(raw: ByteArray, terminator: ByteArray) {
                if (generation.get() != epoch) return
                if (deviceBeepEnabled && readBeep) beeper?.beep()
                emitBarcode(raw, terminator)
            }

            override fun onError(code: String, message: String) {
                if (generation.get() != epoch) return
                emitError(buildJsonObject { put("code", code); put("message", message) })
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
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }

    override fun getDescriptor() = NewlandCem200ScannerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private val registry by lazy {
        val routes = NewlandCem200ScannerPluginHal.routes.implement(
            dev.duma.android.hal.interfaces.barcodeScanner, NewlandCem200ScannerPluginHal.aliases, emptySet()
        )
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = BuildConfig.WITH_EXPERIMENTAL,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) })
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    private suspend fun guarded(operation: String, input: JsonObject, block: suspend () -> CommandResult): CommandResult =
        commands.withLock {
            try {
                if (operation in IDLE_ONLY) pauseAutoSession()
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                CommandResult.badRequest(e.message ?: "Invalid parameters")
            } catch (e: ScannerException) {
                ScannerEvents.failure(e.code, e.message)
            }
        }

    @HalImplements("barcodeScanner.trigger")
    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("trigger", "Wait for one barcode until decoded or stopped.", group = "Scanning")
    @HalExample("Example", "{}")
    internal suspend fun handleTrigger(input: JsonObject, unified: Boolean): CommandResult =
        guarded("trigger", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                autoSession = false
                requireDriver().start(single = true)
                buildJsonObject { if (unified) put("status", "scanning") }
            }
            CommandResult.Success(body.toString())
        }

    @HalImplements("barcodeScanner.stop")
    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("stop", "Stop scanning; already idle is a successful no-op.", group = "Scanning")
    @HalExample("Example", "{}")
    internal suspend fun handleStop(input: JsonObject): CommandResult =
        guarded("stop", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                requireDriver().stop()
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("startContinuous", "Read each barcode presented to the scanner until stop.", group = "Scanning")
    @HalExample("Example", "{}")
    internal suspend fun handleStartContinuous(input: JsonObject): CommandResult =
        guarded("startContinuous", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                autoSession = false
                requireDriver().start(single = false)
                buildJsonObject {  }
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getStatus", "Session state, keyboard filter setting (enabled does not prove effective filtering), whether the scanner reads whenever it is idle (the setting) and whether the device, not the scanner, beeps. device is null while no scanner is open.", group = "Scanning", output = GetStatusOutput::class)
    @HalExample("Example", "{}", "{\"state\":\"IDLE\",\"available\":true,\"keyboardFilterEnabled\":true,\"continuous\":false,\"deviceBeep\":true,\"device\":{\"model\":\"NLS-CEM200-SM\",\"serialNumber\":\"MA100001\",\"hardwareVersion\":\"V1.c\",\"firmwareVersion\":\"UJ101.YM.G04.1\",\"decoderVersion\":\"7.2.13-em2x\"}}")
    internal suspend fun handleGetStatus(input: JsonObject): CommandResult =
        guarded("getStatus", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                status()
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getDeviceInfo", "Read the scanner's model, serial number, hardware, firmware and decoder versions.", group = "Scanning", output = GetDeviceInfoOutput::class)
    @HalExample("Example", "{}", "{\"model\":\"NLS-CEM200-SM\",\"serialNumber\":\"MA100001\",\"hardwareVersion\":\"V1.c\",\"firmwareVersion\":\"UJ101.YM.G04.1\",\"decoderVersion\":\"7.2.13-em2x\"}")
    internal suspend fun handleGetDeviceInfo(input: JsonObject): CommandResult =
        guarded("getDeviceInfo", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                deviceInfo(requireDriver().productInfo())
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getSymbologies", "Read which symbologies are enabled; an unknown value is null.", group = "Configuration", output = GetSymbologiesOutput::class)
    @HalExample("Example", "{}", "{\"EAN13\":true,\"EAN8\":true,\"UPC_A\":true,\"UPC_E\":false,\"CODE128\":true,\"GS1_128\":true,\"CODE39\":true,\"CODE93\":true,\"ITF\":true,\"CODABAR\":false,\"CODE11\":false,\"GS1_DATABAR\":true,\"QR_CODE\":true,\"MICRO_QR\":false,\"DATA_MATRIX\":false,\"PDF417\":false,\"AZTEC\":false}")
    internal suspend fun handleGetSymbologies(input: JsonObject): CommandResult =
        guarded("getSymbologies", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                val keys = Cem200Settings.symbologies.values.map { it.first }
                val values = requireDriver().read(keys)
                JsonObject(Cem200Settings.symbologies.mapValues { (_, entry) -> flag(values[entry.first.toString()]) })
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setSymbologies", "Enable or disable the given symbologies while idle; until the scanner loses power or HAL stops.", group = "Configuration", input = SetSymbologiesInput::class)
    @HalExample("Example", "{\"EAN13\":true,\"EAN8\":true,\"UPC_A\":true,\"UPC_E\":false,\"CODE128\":true,\"GS1_128\":true,\"CODE39\":true,\"CODE93\":true,\"ITF\":true,\"CODABAR\":false,\"CODE11\":false,\"GS1_DATABAR\":true,\"QR_CODE\":true,\"MICRO_QR\":false,\"DATA_MATRIX\":false,\"PDF417\":false,\"AZTEC\":false}")
    internal suspend fun handleSetSymbologies(input: JsonObject): CommandResult =
        guarded("setSymbologies", input) {
            val body = run {
                val values = Cem200Settings.parseSymbologies(input)
                requireDriver().write(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getSymbologyOptions", "Read the check digit, add-on, ISSN/ISBN, UPC and other options; an unknown value is null.", group = "Configuration", output = GetSymbologyOptionsOutput::class)
    @HalExample("Example", "{}", "{\"EAN13\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false,\"convertToIssn\":true,\"convertToIsbn\":true,\"isbnFormat\":\"isbn10\"},\"EAN8\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false,\"convertToEan13\":false},\"UPC_A\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"UPC_E\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"CODE39\":{\"checkDigit\":\"none\",\"transmitStartStop\":false,\"fullAscii\":false},\"ITF\":{\"checkDigit\":\"none\"},\"CODABAR\":{\"checkDigit\":\"none\",\"transmitStartStop\":false},\"CODE11\":{\"transmitCheckDigit\":true}}")
    internal suspend fun handleGetSymbologyOptions(input: JsonObject): CommandResult =
        guarded("getSymbologyOptions", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                val keys = Cem200Settings.options.values.flatMap { it.values }.map { it.id }
                val values = requireDriver().read(keys)
                JsonObject(Cem200Settings.options.mapValues { (_, options) ->
                    JsonObject(options.mapValues { (_, option) ->
                        values[option.id.toString()]?.toIntOrNull()?.let(option::decode) ?: JsonNull
                    })
                })
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setSymbologyOptions", "Change the given options while idle; until the scanner loses power or HAL stops. EAN add-ons read reliably only with requireAddOn.", group = "Configuration", input = SetSymbologyOptionsInput::class)
    @HalExample("Example", "{\"EAN13\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false,\"convertToIssn\":true,\"convertToIsbn\":true,\"isbnFormat\":\"isbn10\"},\"EAN8\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false,\"convertToEan13\":false},\"UPC_A\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"UPC_E\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"CODE39\":{\"checkDigit\":\"none\",\"transmitStartStop\":false,\"fullAscii\":false},\"ITF\":{\"checkDigit\":\"none\"},\"CODABAR\":{\"checkDigit\":\"none\",\"transmitStartStop\":false},\"CODE11\":{\"transmitCheckDigit\":true}}")
    internal suspend fun handleSetSymbologyOptions(input: JsonObject): CommandResult =
        guarded("setSymbologyOptions", input) {
            val body = run {
                val values = Cem200Settings.parseOptions(input)
                requireDriver().write(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("isBeep", "Whether an accepted code beeps.", group = "Configuration", output = IsBeepOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsBeep(input: JsonObject): CommandResult =
        guarded("isBeep", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                val enabled = if (deviceBeepEnabled) JsonPrimitive(readBeep)
                else flag(requireDriver().read(listOf(Cem200Settings.Control.GOOD_READ_BEEP)).values.single())
                buildJsonObject { put("enabled", enabled) }
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setBeep", "Beep for accepted codes or not, until the plugin restarts.", group = "Configuration", input = SetBeepInput::class)
    @HalExample("Example", "{\"enabled\":false}")
    internal suspend fun handleSetBeep(input: JsonObject): CommandResult =
        guarded("setBeep", input) {
            val body = run {
                JsonParams.checkKeys(input, setOf("enabled"))
                val enabled = JsonParams.boolean(input, "enabled")
                if (deviceBeepEnabled) readBeep = enabled
                else {
                    pauseAutoSession()
                    requireDriver().write(mapOf(Cem200Settings.Control.GOOD_READ_BEEP to if (enabled) 1 else 0))
                }
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("beep", "Play a sound, kind ok (default) or error, on the device's speaker or the scanner as set.", group = "Configuration", input = BeepInput::class)
    @HalExample("Example", "{\"kind\":\"ok\"}")
    internal suspend fun handleBeep(input: JsonObject): CommandResult =
        guarded("beep", input) {
            val body = run {
                JsonParams.checkKeys(input, setOf("kind"))
                val kind = if ("kind" in input) JsonParams.string(input, "kind") else "ok"
                require(kind == "ok" || kind == "error") { "kind must be ok or error" }
                if (!deviceBeepEnabled) requireDriver().beep(error = kind == "error")
                else if (kind == "error") beeper?.errorBeep()
                else beeper?.beep()
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalEvent("barcode", "Decoded barcode. data is the bytes as UTF-8; rawData has the code's exact bytes, without the AIM id and the terminator the scanner adds.", payload = BarcodePayload::class)
    @HalEventExample("Example", "{\"data\":\"123\",\"format\":\"CODE128\",\"rawData\":\"MTIz\",\"aimId\":\"]C0\"}")
    private fun emitBarcode(data: JsonObject) = emit("$ID.barcode", data)

    @HalEvent("stateChanged", "Scanner lifecycle or scan session changed.", payload = StateChangedPayload::class)
    @HalEventExample("Example", "{\"state\":\"IDLE\"}")
    private fun emitStateChanged(data: JsonObject) = emit("$ID.stateChanged", data)

    @HalEvent("error", "USB, protocol or configuration failure.", payload = ErrorPayload::class)
    @HalEventExample("Example", "{\"code\":\"command_timeout\",\"message\":\"The scanner did not answer\"}")
    private fun emitError(data: JsonObject) = emit("$ID.error", data)


    private fun emitBarcode(raw: ByteArray, terminator: ByteArray) {
        var end = raw.size
        if (terminator.isNotEmpty() && raw.size >= terminator.size &&
            raw.copyOfRange(raw.size - terminator.size, raw.size).contentEquals(terminator)
        ) end -= terminator.size
        val aimId = AimSymbology.id(raw)
        val start = if (aimId != null) AimSymbology.LENGTH else 0
        // Without its check digit an EAN-13 is as long as a UPC-A; only the option HAL wrote tells them apart.
        val ean13Short = driver?.writtenValue(Cem200Settings.EAN13_CHECK_DIGIT) == 1
        val body = ScannerEvents.barcode(raw, start, end, aimId?.let { format(it, end - start, ean13Short) }, aimId)
        emitBarcode(body)
        emit("barcodeScanner.onScan", body)
    }

    private fun requireDriver(): Cem200Driver = driver ?: throw ScannerException("unavailable", "The CEM200 is not initialized")

    private fun status(): JsonObject = buildJsonObject {
        val active = driver
        put("state", active?.state?.name ?: "DISCONNECTED")
        put("available", active?.state in READY_STATES)
        put("keyboardFilterEnabled", context?.let(KeyboardFilter::isEnabled) ?: false)
        put("continuous", continuousEnabled)
        put("deviceBeep", deviceBeepEnabled)
        put("device", active?.deviceInfo?.let(::deviceInfo) ?: JsonNull)
    }

    private fun deviceInfo(info: Cem200Controller.DeviceInfo): JsonObject = buildJsonObject {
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

    private fun applyScannerBeep() {
        scope?.launch {
            commands.withLock {
                val active = driver ?: return@withLock
                try {
                    pauseAutoSession()
                    active.write(mapOf(Cem200Settings.Control.GOOD_READ_BEEP to if (deviceBeepEnabled) 0 else 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ScannerException) {
                    Log.w(TAG, "The scanner's beep changes with the next connection (${e.code})")
                }
            }
        }
    }

    private fun resumeContinuous(afterMs: Long = 0) {
        val epoch = generation.get()
        scope?.launch {
            if (afterMs > 0) delay(afterMs)
            commands.withLock {
                val active = driver
                if (generation.get() != epoch || active == null) return@withLock
                if (!continuousEnabled || active.state != Cem200Driver.State.IDLE) return@withLock
                try {
                    autoSession = true
                    active.start(single = false)
                    autoFailures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ScannerException) {
                    autoSession = false
                    if (e.code in NOT_READY_CODES) return@withLock
                    val wait = (1_000L shl autoFailures.coerceAtMost(5)).coerceAtMost(30_000L)
                    autoFailures++
                    Log.w(TAG, "Continuous reading did not start (${e.code}); retrying in ${wait}ms")
                    resumeContinuous(afterMs = wait)
                }
            }
        }
    }

    private suspend fun pauseAutoSession() {
        val active = driver ?: return
        if (autoSession && active.state == Cem200Driver.State.SCANNING) active.stop()
    }

    private fun stopAutoSession() {
        scope?.launch {
            commands.withLock {
                val active = driver ?: return@withLock
                if (autoSession && active.state == Cem200Driver.State.SCANNING) {
                    try {
                        active.stop()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ScannerException) {
                        Log.w(TAG, "Could not stop continuous reading (${e.code})")
                    }
                }
                autoSession = false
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

    companion object {
        const val ID = "newland.scanner.cem200"
        private const val TAG = "CEM200"
        private const val SETTING_DISABLE_WHEN_IDLE = "disableWhenIdle"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"
        private val IDLE_ONLY = setOf("trigger", "startContinuous", "setSymbologies", "setSymbologyOptions")
        private val NOT_READY_CODES = setOf("invalid_state", "not_connected", "device_disconnected")
        private val READY_STATES = setOf(Cem200Driver.State.IDLE, Cem200Driver.State.SCANNING)

        /**
         * The `barcodeScanner` format for an AIM id and the length of its data. `E0` is the EAN/UPC family: 13 digits
         * an EAN-13 (or a UPC-A with its country), 10–12 a UPC-A (12 an EAN-13 when HAL turned its check digit off), 6–9 a UPC-E; `E3` an EAN-13 with its add-on (an
         * EAN-8 keeps `E4`); `X0` an ISSN or ISBN, which are EAN-13 codes.
         */
        internal fun format(aimId: String, length: Int, ean13WithoutCheckDigit: Boolean = false): String = when (aimId[1]) {
            'X' -> "EAN13"
            'G' -> "CODE93"
            'z' -> "AZTEC"
            else -> AimSymbology.format(aimId) { modifier ->
                when {
                    modifier == '3' -> "EAN13"
                    length >= 13 -> "EAN13"
                    length == 12 && ean13WithoutCheckDigit -> "EAN13"
                    length in 10..12 -> "UPC_A"
                    length in 6..9 -> "UPC_E"
                    else -> "UNKNOWN"
                }
            }
        }
    }
}
