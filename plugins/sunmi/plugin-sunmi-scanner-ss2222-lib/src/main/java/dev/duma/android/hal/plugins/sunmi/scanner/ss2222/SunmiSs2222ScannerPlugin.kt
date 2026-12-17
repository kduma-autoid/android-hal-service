package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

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
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.decodeOptions
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.Ss2222Driver
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.UsbMode
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver.DriverException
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

/** USB Host provider for SS2222; neither the Sunmi scanner SDK nor keyboard focus is required. */
@HalPluginSpec("sunmi.scanner.ss2222", "Sunmi: SS2222 USB Scanner", "Sunmi SS2222 USB barcode scanner, among others the scanner in the 3-in-1 (NFC, MSR and scanner) accessory for the Sunmi FLEX 3. Read directly over USB, with no Sunmi scanner SDK or keyboard focus needed.", devices = ["sunmi"])
@HalProvider("barcodeScanner", 110, [])
class SunmiSs2222ScannerPlugin internal constructor(
    private val appContext: Context?,
    private val newBeeper: (Context) -> Beeper = ::Beeper,
    private val newDriver: (Context, Ss2222Driver.Listener) -> Ss2222Driver,
) : BaseHalPlugin() {
    constructor(appContext: Context? = null) : this(appContext, ::Beeper, ::Ss2222Driver)
    override val pluginId = ID
    override val version = 1
    @Volatile private var callback: HalPluginEventCallback? = null
    @Volatile private var driver: Ss2222Driver? = null
    @Volatile private var context: Context? = appContext?.applicationContext
    private val generation = AtomicLong()
    private val commands = Mutex()

    /**
     * Keep the scanner reading whenever it is idle, as it does without HAL: [SETTING_DISABLE_WHEN_IDLE]
     * turned off. Off by default — HAL disables the scanner and enables it only on demand.
     */
    @Volatile private var continuousEnabled = false
    /** [SETTING_DATA_MODE]: run the scanner in its TTDATA USB mode (no keyboard). On by default. */
    @Volatile private var dataModeEnabled = true
    /** [SETTING_DEVICE_BEEP]: HAL beeps on the device's speaker and the scanner stays silent. On by default. */
    @Volatile private var deviceBeepEnabled = true
    /** `setBeep`, as it applies to the device's beep. */
    @Volatile private var readBeep = true
    @Volatile private var beeper: Beeper? = null
    /** The current session was started by [resumeContinuous], not by a client. */
    @Volatile private var autoSession = false
    /** Consecutive failed automatic starts, for the retry back-off. */
    @Volatile private var autoFailures = 0
    /** Background work of the current driver generation; cancelled with it. */
    @Volatile private var scope: CoroutineScope? = null

    override fun isSupported(): Boolean = context?.packageManager
        ?.hasSystemFeature(PackageManager.FEATURE_USB_HOST) == true

    override fun getCapabilities() = listOf(ID)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_DISABLE_WHEN_IDLE,
            title = "Disable the scanner between scans",
            description = "HAL disables the scanner and enables it only for trigger / startContinuous. " +
                "Turn off to keep it reading every barcode in front of it, as it does without HAL; " +
                "HAL then reports each one as an event.",
            default = true,
        ),
        PluginSetting(
            key = SETTING_DATA_MODE,
            title = "Use data mode (no keyboard)",
            description = "HAL switches the scanner to its TTDATA USB mode: it stops typing every code as a " +
                "keyboard and reads about twice as fast. Turn off to keep the factory keyboard mode. HAL " +
                "hands the scanner back in keyboard mode when it stops.",
            default = true,
        ),
        PluginSetting(
            key = SETTING_DEVICE_BEEP,
            title = "Beep from the device's speaker",
            description = "HAL plays the good-read beep for every code it accepts, at the media volume, and " +
                "keeps the scanner itself silent. Turn off to let the scanner beep.",
            default = true,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        if (key == SETTING_DATA_MODE) {
            dataModeEnabled = value
            driver?.preferDataMode = value
            return
        }
        if (key == SETTING_DEVICE_BEEP) {
            deviceBeepEnabled = value
            driver?.muteGoodReadBeep = value
            applyScannerBeep()
            return
        }
        if (key != SETTING_DISABLE_WHEN_IDLE) return
        val continuous = !value
        continuousEnabled = continuous
        driver?.keepScanningEnabled = continuous
        autoFailures = 0
        if (continuous) resumeContinuous() else stopAutoSession()
    }

    /**
     * The scanner's HID keyboard interface types every scan as keystrokes, trailing Enter included.
     * HAL's keyboard filter swallows them while it is enabled, so a scan handled through this plugin
     * does not also land in (or submit) the focused control. Scanning over USB works without it.
     */
    override fun getKeyboardFilterRules(): List<KeyboardFilterRule> =
        listOf(KeyboardFilterRule.UsbDevice(Ss2222Driver.VENDOR_ID, Ss2222Driver.PRODUCT_ID))



    @Synchronized
    override fun initialize(pluginContext: PluginContext) {
        val epoch = generation.incrementAndGet()
        driver?.close()
        context = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        continuousEnabled = !pluginContext.getBooleanSetting(SETTING_DISABLE_WHEN_IDLE, default = true)
        dataModeEnabled = pluginContext.getBooleanSetting(SETTING_DATA_MODE, default = true)
        deviceBeepEnabled = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        readBeep = true
        beeper?.release()
        beeper = newBeeper(context!!)
        autoSession = false
        autoFailures = 0
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        pluginContext.setPluginAvailable(false)
        val listener = object : Ss2222Driver.Listener {
            override fun onStateChanged(state: Ss2222Driver.State) {
                if (generation.get() != epoch) return
                pluginContext.setPluginAvailable(state in READY_STATES)
                if (state !in ACTIVE_STATES) autoSession = false
                emitStateChanged(buildJsonObject { put("state", state.name) })
                // Connected, or a scan (triggered, stopped or auto-stopped) ended: go back to reading.
                if (state == Ss2222Driver.State.IDLE) resumeContinuous()
            }

            override fun onBarcode(raw: ByteArray) {
                if (generation.get() != epoch) return
                if (deviceBeepEnabled && readBeep) beeper?.beep()
                // The factory output has one terminal CR. Do not trim arbitrary whitespace or
                // every trailing CR/LF: a QR's own trailing newline is part of its payload.
                val end = if (raw.lastOrNull() == 0x0d.toByte()) raw.size - 1 else raw.size
                val codeId = if (driver?.usbMode == UsbMode.DATA) {
                    AimCodeId.of(
                        raw,
                        payloadLength = end - AimCodeId.LENGTH,
                        ean13WithoutCheckDigit = driver?.writtenValue(Ss2222SymbologyOptions.EAN13_CHECK_DIGIT) == 0,
                        issn = driver?.writtenValue(Ss2222SymbologyOptions.EAN13_ISSN) == 1,
                    )
                } else null
                val start = if (codeId != null) AimCodeId.LENGTH else 0
                val body = ScannerEvents.barcode(raw, start, end, codeId?.format, codeId?.id)
                emitBarcode(body)
                emit("barcodeScanner.onScan", body)
            }

            override fun onError(code: String, message: String) {
                if (generation.get() != epoch) return
                emitError(buildJsonObject { put("code", code); put("message", message) })
            }
        }
        driver = newDriver(context!!, listener).also {
            it.keepScanningEnabled = continuousEnabled
            it.preferDataMode = dataModeEnabled
            it.muteGoodReadBeep = deviceBeepEnabled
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

    override fun getDescriptor() = SunmiSs2222ScannerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private val registry by lazy {
        val routes = SunmiSs2222ScannerPluginHal.routes.implement(
            dev.duma.android.hal.interfaces.barcodeScanner, SunmiSs2222ScannerPluginHal.aliases, emptySet()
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
                if (operation in IDLE_ONLY || (operation == "rawCommand" && input.rawWritesOrStarts())) {
                    pauseAutoSession()
                }
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                CommandResult.badRequest(e.message ?: "Invalid parameters")
            } catch (e: DriverException) {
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
                requireDriver().start(singleShot = true)
                // What the interface's contract promises; it says nothing a client could use.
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
    @HalCommand("startContinuous", "Read successive barcodes until stop.", group = "Scanning")
    @HalExample("Example", "{}")
    internal suspend fun handleStartContinuous(input: JsonObject): CommandResult =
        guarded("startContinuous", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                autoSession = false
                requireDriver().start(singleShot = false)
                // What the interface's contract promises; it says nothing a client could use.
                buildJsonObject {  }
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getStatus", "Session state, keyboard filter setting (enabled does not prove effective filtering), whether the scanner reads whenever it is idle (the setting) and whether the device, not the scanner, beeps. usbMode is data or keyboard; it and device are null while no scanner is open.", group = "Scanning", output = GetStatusOutput::class)
    @HalExample("Example", "{}", "{\"state\":\"IDLE\",\"available\":true,\"keyboardFilterEnabled\":true,\"continuous\":false,\"deviceBeep\":true,\"usbMode\":\"data\",\"device\":{\"model\":\"SS2222\",\"productId\":\"2502D57G00001\",\"hardwareVersion\":\"V3.0.A\",\"firmwareVersion\":\"2.4.94\"}}")
    internal suspend fun handleGetStatus(input: JsonObject): CommandResult =
        guarded("getStatus", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                status()
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getDeviceInfo", "Read SS2222 product, hardware and firmware information.", group = "Scanning", output = GetDeviceInfoOutput::class)
    @HalExample("Example", "{}", "{\"model\":\"SS2222\",\"productId\":\"2502D57G00001\",\"hardwareVersion\":\"V3.0.A\",\"firmwareVersion\":\"2.4.94\"}")
    internal suspend fun handleGetDeviceInfo(input: JsonObject): CommandResult =
        guarded("getDeviceInfo", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                val active = requireDriver()
                active.queryRevision()
                deviceInfo(active)
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getSymbologies", "Read which symbologies are enabled; an unknown value is null.", group = "Configuration", output = GetSymbologiesOutput::class)
    @HalExample("Example", "{}", "{\"EAN13\":true,\"EAN8\":false,\"UPC_A\":false,\"UPC_E\":false,\"CODE128\":true,\"GS1_128\":false,\"CODE39\":false,\"ITF\":false,\"CODABAR\":false,\"QR_CODE\":true,\"DATA_MATRIX\":false,\"PDF417\":false,\"CODE11\":false,\"GS1_DATABAR\":false}")
    internal suspend fun handleGetSymbologies(input: JsonObject): CommandResult =
        guarded("getSymbologies", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                symbologies(requireDriver())
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setSymbologies", "Enable or disable the given symbologies while idle, all or none of them; until the scanner loses power or HAL stops.", group = "Configuration", input = SetSymbologiesInput::class)
    @HalExample("Example", "{\"EAN13\":true,\"EAN8\":false,\"UPC_A\":false,\"UPC_E\":false,\"CODE128\":true,\"GS1_128\":false,\"CODE39\":false,\"ITF\":false,\"CODABAR\":false,\"QR_CODE\":true,\"DATA_MATRIX\":false,\"PDF417\":false,\"CODE11\":false,\"GS1_DATABAR\":false}")
    internal suspend fun handleSetSymbologies(input: JsonObject): CommandResult =
        guarded("setSymbologies", input) {
            val body = run {
                val values = Ss2222Parameters.symbologies(input)
                requireDriver().writeParams(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getSymbologyOptions", "Read the check digit, add-on, ISSN and UPC options; an unknown value is null.", group = "Configuration", output = GetSymbologyOptionsOutput::class)
    @HalExample("Example", "{}", "{\"EAN13\":{\"transmitCheckDigit\":true,\"convertToIssn\":false,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false},\"EAN8\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false},\"UPC_A\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"UPC_E\":{\"preamble\":\"system\",\"transmitCheckDigit\":true,\"convertToUpcA\":false},\"CODE39\":{\"fullAscii\":false,\"verifyCheckDigit\":false,\"transmitCheckDigit\":false},\"ITF\":{\"verifyCheckDigit\":false,\"transmitCheckDigit\":false},\"CODABAR\":{\"stripStartStop\":false},\"CODE11\":{\"checkDigits\":\"none\",\"transmitCheckDigit\":false}}")
    internal suspend fun handleGetSymbologyOptions(input: JsonObject): CommandResult =
        guarded("getSymbologyOptions", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                symbologyOptions(requireDriver())
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setSymbologyOptions", "Change the given options while idle, all or none of them; until the scanner loses power or HAL stops.", group = "Configuration", input = SetSymbologyOptionsInput::class)
    @HalExample("Example", "{\"EAN13\":{\"transmitCheckDigit\":true,\"convertToIssn\":false,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false},\"EAN8\":{\"transmitCheckDigit\":true,\"addOn2\":false,\"addOn5\":false,\"requireAddOn\":false},\"UPC_A\":{\"preamble\":\"system\",\"transmitCheckDigit\":true},\"UPC_E\":{\"preamble\":\"system\",\"transmitCheckDigit\":true,\"convertToUpcA\":false},\"CODE39\":{\"fullAscii\":false,\"verifyCheckDigit\":false,\"transmitCheckDigit\":false},\"ITF\":{\"verifyCheckDigit\":false,\"transmitCheckDigit\":false},\"CODABAR\":{\"stripStartStop\":false},\"CODE11\":{\"checkDigits\":\"none\",\"transmitCheckDigit\":false}}")
    internal suspend fun handleSetSymbologyOptions(input: JsonObject): CommandResult =
        guarded("setSymbologyOptions", input) {
            val body = run {
                val values = Ss2222SymbologyOptions.parse(input)
                requireDriver().writeParams(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("isBeep", "Whether an accepted code beeps; null if the scanner's own setting is unknown.", group = "Configuration", output = IsBeepOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsBeep(input: JsonObject): CommandResult =
        guarded("isBeep", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                val enabled = if (deviceBeepEnabled) JsonPrimitive(readBeep)
                else flag(readByte(requireDriver(), Ss2222Parameters.GOOD_READ_BEEP))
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
                // The scanner's own beep stays off while HAL beeps: the switch is for HAL's.
                if (deviceBeepEnabled) readBeep = enabled
                else {
                    pauseAutoSession()
                    requireDriver().writeParams(mapOf(Ss2222Parameters.GOOD_READ_BEEP to if (enabled) 1 else 0))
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
                val active = requireDriver()
                if (!deviceBeepEnabled) active.beep(error = kind == "error")
                else if (kind == "error") beeper?.errorBeep()
                else beeper?.beep()
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("readParam", "Read one observed SSI parameter; value is hex bytes.", group = "SSI diagnostics", experimental = true, superRequired = true, input = ReadParamInput::class, output = ReadParamOutput::class)
    @HalExample("Example", "{\"id\":138}", "{\"id\":138,\"value\":\"11\"}")
    internal suspend fun handleReadParam(input: JsonObject): CommandResult =
        guarded("readParam", input) {
            val body = run {
                JsonParams.checkKeys(input, setOf("id"))
                val id = Ss2222Parameters.readable(JsonParams.integer(input, "id"))
                parameter(requireDriver(), id)
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setParams", "Temporary, idle-only writes restricted to the named configuration allowlist.", group = "SSI diagnostics", experimental = true, superRequired = true, input = SetParamsInput::class)
    @HalExample("Example", "{\"parameters\":[{\"id\":3,\"value\":1}]}")
    internal suspend fun handleSetParams(input: JsonObject): CommandResult =
        guarded("setParams", input) {
            val body = run {
                val values = Ss2222Parameters.parameters(input)
                requireDriver().writeParams(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("rawCommand", "Controlled SSI opcode and hex payload. A3/C7/C6/E6/E9/EA only; the controller enforces state and write policy. A3 returns its reply as hex bytes, C7 the same as readParam, the others {}.", group = "SSI diagnostics", experimental = true, superRequired = true, input = RawCommandInput::class, output = RawCommandOutput::class)
    @HalExample("Example", "{\"opcode\":163,\"data\":\"\"}", "{\"reply\":\"60 A4 00 00 50 72 6F 64 75 63 74 …\"}")
    internal suspend fun handleRawCommand(input: JsonObject): CommandResult =
        guarded("rawCommand", input) {
            val body = run {
                raw(Ss2222Parameters.raw(input), requireDriver())
            }
            CommandResult.Success(body.toString())
        }

    @HalEvent("barcode", "Decoded barcode. format and aimId are known in data mode only. data is the bytes as UTF-8; rawData has the code's exact bytes, without the AIM id and the CR the scanner adds.", payload = BarcodePayload::class)
    @HalEventExample("Example", "{\"data\":\"123\",\"format\":\"CODE128\",\"rawData\":\"MTIz\",\"aimId\":\"]C0\"}")
    private fun emitBarcode(data: JsonObject) = emit("$ID.barcode", data)

    @HalEvent("stateChanged", "Scanner lifecycle or scan session changed.", payload = StateChangedPayload::class)
    @HalEventExample("Example", "{\"state\":\"IDLE\"}")
    private fun emitStateChanged(data: JsonObject) = emit("$ID.stateChanged", data)

    @HalEvent("error", "USB, protocol or configuration failure.", payload = ErrorPayload::class)
    @HalEventExample("Example", "{\"code\":\"command_timeout\",\"message\":\"SSI response timed out\"}")
    private fun emitError(data: JsonObject) = emit("$ID.error", data)


    private fun requireDriver(): Ss2222Driver = driver
        ?: throw DriverException("unavailable", "SS2222 is not initialized")

    private fun status(): JsonObject = buildJsonObject {
        val active = driver
        put("state", active?.state?.name ?: "DISCONNECTED")
        put("available", active?.state in READY_STATES)
        put("keyboardFilterEnabled", context?.let(KeyboardFilter::isEnabled) ?: false)
        put("continuous", continuousEnabled)
        put("deviceBeep", deviceBeepEnabled)
        put("usbMode", when (active?.usbMode) {
            UsbMode.DATA -> JsonPrimitive("data")
            UsbMode.KEYBOARD_HID -> JsonPrimitive("keyboard")
            null -> JsonNull
        })
        put("device", if (active?.deviceInfo == null) JsonNull else deviceInfo(active))
    }

    private fun deviceInfo(active: Ss2222Driver): JsonObject = buildJsonObject {
        active.deviceInfo?.let {
            put("model", it.model)
            put("productId", it.productId)
            put("hardwareVersion", it.hardwareVersion)
            put("firmwareVersion", it.firmwareVersion)
        }
    }

    private suspend fun symbologies(active: Ss2222Driver): JsonObject {
        val values = Ss2222Parameters.symbologies.mapValues { (_, id) -> flag(readByte(active, id)) }
        return JsonObject(values)
    }

    private suspend fun symbologyOptions(active: Ss2222Driver): JsonObject =
        Ss2222SymbologyOptions.all.decodeOptions { readByte(active, it) }

    private suspend fun readByte(active: Ss2222Driver, id: Int): Int {
        val bytes = active.readParam(id)
        if (bytes.size != 1) throw DriverException("invalid_response", "Unexpected value length for parameter $id")
        return bytes[0].toInt() and 0xff
    }

    private fun flag(value: Int) = when (value) {
        0 -> JsonPrimitive(false)
        1 -> JsonPrimitive(true)
        else -> JsonNull
    }

    /** [SETTING_DEVICE_BEEP] changed: one of the two beeps, not both and not none. */
    private fun applyScannerBeep() {
        scope?.launch {
            commands.withLock {
                val active = driver ?: return@withLock
                try {
                    pauseAutoSession()
                    active.writeParams(mapOf(Ss2222Parameters.GOOD_READ_BEEP to if (deviceBeepEnabled) 0 else 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DriverException) {
                    Log.w("SS2222", "The scanner's beep changes with the next connection (${e.code})")
                }
            }
        }
    }

    private suspend fun parameter(active: Ss2222Driver, id: Int): JsonObject {
        val bytes = active.readParam(id)
        return buildJsonObject { put("id", id); put("value", JsonParams.hex(bytes)) }
    }

    private suspend fun raw(op: Ss2222Parameters.RawOperation, active: Ss2222Driver): JsonObject {
        // State-changing diagnostics go through the controller, never directly to USB.
        return when (op.opcode) {
            0xA3 -> {
                val reply = active.queryRevision()
                buildJsonObject { put("reply", JsonParams.hex(reply)) }
            }
            0xC7 -> parameter(active, op.parameter!!)
            0xC6 -> { active.writeParams(op.writes); buildJsonObject {} }
            0xE6 -> { active.beep(op.beepError); buildJsonObject {} }
            0xE9 -> { active.start(singleShot = false); buildJsonObject {} }
            0xEA -> { active.stop(); buildJsonObject {} }
            else -> error("Validated opcode was not handled")
        }
    }

    /**
     * Starts continuous reading if [SETTING_DISABLE_WHEN_IDLE] is off and the scanner is idle. Queued behind
     * client commands on [commands], so it never interleaves with one; whatever state a command left
     * behind is re-checked here. A failed start retries with a back-off instead of on every IDLE.
     */
    private fun resumeContinuous(afterMs: Long = 0) {
        val epoch = generation.get()
        scope?.launch {
            if (afterMs > 0) delay(afterMs)
            commands.withLock {
                val active = driver
                if (generation.get() != epoch || active == null) return@withLock
                if (!continuousEnabled || active.state != Ss2222Driver.State.IDLE) return@withLock
                try {
                    autoSession = true
                    active.start(singleShot = false)
                    autoFailures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DriverException) {
                    autoSession = false
                    // Not ready rather than failing (e.g. mid USB mode switch): the next IDLE resumes.
                    if (e.code in NOT_READY_CODES) return@withLock
                    val wait = (1_000L shl autoFailures.coerceAtMost(5)).coerceAtMost(30_000L)
                    autoFailures++
                    Log.w("SS2222", "Continuous reading did not start (${e.code}); retrying in ${wait}ms")
                    resumeContinuous(afterMs = wait)
                }
            }
        }
    }

    /** Stops the background session before a command that needs an idle scanner; it resumes after. */
    private suspend fun pauseAutoSession() {
        val active = driver ?: return
        if (autoSession && active.state in ACTIVE_STATES) active.stop()
    }

    /** The setting was turned off: end the background session (a client's own scan keeps running). */
    private fun stopAutoSession() {
        scope?.launch {
            commands.withLock {
                val active = driver ?: return@withLock
                if (autoSession && active.state in ACTIVE_STATES) {
                    try {
                        active.stop()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: DriverException) {
                        Log.w("SS2222", "Could not stop continuous reading (${e.code})")
                    }
                }
                autoSession = false
            }
        }
    }

    /** Raw SSI opcodes that write parameters (C6) or start a session (E9) — both need an idle scanner. */
    private fun JsonObject.rawWritesOrStarts(): Boolean =
        (this["opcode"] as? JsonPrimitive)?.content?.toIntOrNull() in setOf(0xC6, 0xE9)

    private fun emit(event: String, body: JsonObject) {
        try {
            callback?.onEvent(event, body.toString())
        } catch (e: Exception) {
            Log.w("SS2222", "Event callback failed for $event", e)
        }
    }

    companion object {
        const val ID = "sunmi.scanner.ss2222"
        private const val SETTING_DISABLE_WHEN_IDLE = "disableWhenIdle"
        private const val SETTING_DATA_MODE = "usbDataMode"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"
        /** Operations the controller only accepts while idle; the background session pauses for them. */
        private val IDLE_ONLY = setOf("trigger", "startContinuous", "setSymbologies", "setSymbologyOptions", "setParams")
        private val ACTIVE_STATES = setOf(Ss2222Driver.State.STARTING, Ss2222Driver.State.SCANNING)
        private val NOT_READY_CODES = setOf("invalid_state", "not_connected", "device_disconnected")
        private val READY_STATES = setOf(Ss2222Driver.State.IDLE, Ss2222Driver.State.STARTING,
            Ss2222Driver.State.SCANNING, Ss2222Driver.State.STOPPING)
    }
}
