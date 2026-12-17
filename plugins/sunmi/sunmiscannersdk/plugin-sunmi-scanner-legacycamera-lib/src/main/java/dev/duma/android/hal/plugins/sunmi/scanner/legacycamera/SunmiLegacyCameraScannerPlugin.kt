package dev.duma.android.hal.plugins.sunmi.scanner.legacycamera

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.sunmi.scanner.sdk.CameraScanner
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A `barcodeScanner` that opens Sunmi's own camera scanner app full screen (Sunmi Scanner SDK `CameraScanner`), as
 * HAL did before the headless camera scanner. Sunmi's app drives the scan light itself, also where HAL cannot: the
 * T2 Mini's light is an LED only Sunmi-signed apps may write. One code per trigger. See
 * docs/spec/sunmi-legacy-camera-scanner.md.
 */
@HalPluginSpec("sunmi.scanner.legacycamera", "Sunmi: Scanner (Legacy Camera)", "Reads one code with Sunmi's own camera scanner app, full screen. For devices where HAL's camera scanner cannot turn on the scan light (T2 Mini).", devices = ["sunmi"])
@HalProvider("barcodeScanner", 25, [])
class SunmiLegacyCameraScannerPlugin(private val appContext: Context? = null) : BaseHalPlugin() {

    override val pluginId = ID
    override val version = 1

    @Volatile private var context: Context? = appContext?.applicationContext
    @Volatile private var callback: HalPluginEventCallback? = null
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = Mutex()

    @Volatile private var session: LegacyCameraProxyActivity.Session? = null
    @Volatile private var illumination = lightByDefault(Build.MODEL)
    @Volatile private var deviceBeep = true
    private val symbologies = LinkedHashMap(DEFAULT_SYMBOLOGIES)

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        return Build.BRAND.equals("SUNMI", ignoreCase = true) && scannerIntent(ctx).resolveActivity(ctx.packageManager) != null
    }

    override fun getCapabilities() = listOf(pluginId)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_ILLUMINATION,
            title = "Turn on the scan light while reading",
            description = "Sunmi's scanner app turns on the scan light (on the T2 Mini, D2 Mini and T1 Mini an LED of " +
                "its own, elsewhere the camera's flash). On by default on the D2 Mini, D3 Mini, T1 Mini and T2 Mini. " +
                "Applies from the next scan.",
            default = lightByDefault(Build.MODEL),
        ),
        PluginSetting(
            key = SETTING_DEVICE_BEEP,
            title = "Beep for each code read",
            description = "Sunmi's scanner app beeps when it reads a code. Applies from the next scan.",
            default = true,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        when (key) {
            SETTING_ILLUMINATION -> illumination = value
            SETTING_DEVICE_BEEP -> deviceBeep = value
        }
    }

    override fun initialize(pluginContext: PluginContext) {
        context = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        illumination = pluginContext.getBooleanSetting(SETTING_ILLUMINATION, default = lightByDefault(Build.MODEL))
        deviceBeep = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        pluginContext.setPluginAvailable(isSupported())
    }

    override fun dispose() {
        session?.finish()
        session = null
        scope.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        callback = null
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }



    override fun getDescriptor() = SunmiLegacyCameraScannerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private val registry by lazy {
        val routes = SunmiLegacyCameraScannerPluginHal.routes.implement(
            dev.duma.android.hal.interfaces.barcodeScanner, SunmiLegacyCameraScannerPluginHal.aliases, emptySet()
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
                block()
            } catch (e: ScannerException) {
                ScannerEvents.failure(e.code, e.message)
            } catch (e: IllegalArgumentException) {
                CommandResult.badRequest(e.message ?: "Invalid parameters")
            }
        }

    @HalImplements("barcodeScanner.trigger")
    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("trigger", "Opens Sunmi's scanner full screen; one code is read, then it closes (barcode event). Fails with ui_blocked if Android does not let HAL open a window.", group = "Reading")
    @HalExample("Example", "{}")
    internal suspend fun handleTrigger(input: JsonObject, unified: Boolean): CommandResult =
        guarded("trigger", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                trigger()?.let { return@guarded it }
                buildJsonObject { if (unified) put("status", "scanning") }
            }
            CommandResult.Success(body.toString())
        }

    @HalImplements("barcodeScanner.stop")
    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("stop", "Closes Sunmi's scanner if it is open.", group = "Reading")
    @HalExample("Example", "{}")
    internal suspend fun handleStop(input: JsonObject): CommandResult =
        guarded("stop", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                session?.finish()
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getStatus", "Whether the scanner is open, whether the device has Sunmi's scanner app (and which), and the settings.", group = "Reading", output = GetStatusOutput::class)
    @HalExample("Example", "{}", "{\"state\":\"IDLE\",\"available\":true,\"app\":\"com.sunmi.scanner\",\"illumination\":true,\"deviceBeep\":true}")
    internal suspend fun handleGetStatus(input: JsonObject): CommandResult =
        guarded("getStatus", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                status()
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("getSymbologies", "Symbologies Sunmi's scanner reads.", group = "Configuration", output = GetSymbologiesOutput::class)
    @HalExample("Example", "{}", "{\"EAN13\":true,\"EAN8\":true,\"UPC_A\":true,\"UPC_E\":true,\"CODE128\":true,\"CODE39\":true,\"CODE93\":true,\"ITF\":true,\"CODABAR\":true,\"CODE11\":false,\"GS1_DATABAR\":false,\"GS1_DATABAR_EXPANDED\":false,\"QR_CODE\":true,\"MICRO_QR\":false,\"DATA_MATRIX\":true,\"PDF417\":true,\"MICRO_PDF417\":false,\"AZTEC\":true,\"HANXIN\":false}")
    internal suspend fun handleGetSymbologies(input: JsonObject): CommandResult =
        guarded("getSymbologies", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                JsonObject(symbologies.mapValues { JsonPrimitive(it.value) })
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setSymbologies", "Turns symbologies on or off from the next scan, until the plugin restarts.", group = "Configuration", input = SetSymbologiesInput::class)
    @HalExample("Example", "{\"EAN13\":true,\"EAN8\":true,\"UPC_A\":true,\"UPC_E\":true,\"CODE128\":true,\"CODE39\":true,\"CODE93\":true,\"ITF\":true,\"CODABAR\":true,\"CODE11\":false,\"GS1_DATABAR\":false,\"GS1_DATABAR_EXPANDED\":false,\"QR_CODE\":true,\"MICRO_QR\":false,\"DATA_MATRIX\":true,\"PDF417\":true,\"MICRO_PDF417\":false,\"AZTEC\":true,\"HANXIN\":false}")
    internal suspend fun handleSetSymbologies(input: JsonObject): CommandResult =
        guarded("setSymbologies", input) {
            val body = run {
                val values = parseSymbologies(input)
                symbologies.putAll(values)
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("isIllumination", "Whether Sunmi's scanner turns on the scan light.", group = "Configuration", output = IsIlluminationOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsIllumination(input: JsonObject): CommandResult =
        guarded("isIllumination", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                buildJsonObject { put("enabled", illumination) }
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setIllumination", "Scan light on or off from the next scan, until the plugin restarts; the setting is the default.", group = "Configuration", input = SetIlluminationInput::class)
    @HalExample("Example", "{\"enabled\":false}")
    internal suspend fun handleSetIllumination(input: JsonObject): CommandResult =
        guarded("setIllumination", input) {
            val body = run {
                JsonParams.checkKeys(input, setOf("enabled"))
                illumination = JsonParams.boolean(input, "enabled")
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("isBeep", "Whether Sunmi's scanner beeps for a code.", group = "Configuration", output = IsBeepOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsBeep(input: JsonObject): CommandResult =
        guarded("isBeep", input) {
            val body = run {
                JsonParams.checkKeys(input, emptySet())
                buildJsonObject { put("enabled", deviceBeep) }
            }
            CommandResult.Success(body.toString())
        }

    @HalError("unavailable", "UNAVAILABLE", "The scanner driver is unavailable.")
    @HalCommand("setBeep", "Beep on or off from the next scan, until the plugin restarts; the setting is the default.", group = "Configuration", input = SetBeepInput::class)
    @HalExample("Example", "{\"enabled\":false}")
    internal suspend fun handleSetBeep(input: JsonObject): CommandResult =
        guarded("setBeep", input) {
            val body = run {
                JsonParams.checkKeys(input, setOf("enabled"))
                deviceBeep = JsonParams.boolean(input, "enabled")
                buildJsonObject {}
            }
            CommandResult.Success(body.toString())
        }

    @HalEvent("barcode", "A code was read; symbology is Sunmi's own name for it.", group = "Reading", payload = BarcodePayload::class)
    @HalEventExample("Example", "{\"data\":\"5901234123457\",\"format\":\"EAN13\",\"rawData\":\"NTkwMTIzNDEyMzQ1Nw==\",\"symbology\":\"EAN-13\"}")
    private fun emitBarcode(data: JsonObject) = emit("$pluginId.barcode", data)

    @HalEvent("stateChanged", "Sunmi's scanner opened (SCANNING) or closed (IDLE, with why: read, cancelled, stopped, error).", group = "Reading", payload = StateChangedPayload::class)
    @HalEventExample("Example", "{\"state\":\"IDLE\",\"reason\":\"read\"}")
    private fun emitStateChanged(data: JsonObject) = emit("$pluginId.stateChanged", data)

    @HalEvent("error", "Sunmi's scanner could not read.", group = "Reading", payload = ErrorPayload::class)
    @HalEventExample("Example", "{\"code\":\"scanner_error\",\"message\":\"Sunmi's camera scanner app is not installed\"}")
    private fun emitError(data: JsonObject) = emit("$pluginId.error", data)


    /** Opens Sunmi's scanner; null when it is open, else the failure. */
    private suspend fun trigger(): CommandResult? {
        val ctx = context
        if (ctx == null || !isSupported()) return CommandResult.unavailable("Sunmi's camera scanner app is not on this device")
        if (session?.result?.isCompleted == false) return ScannerEvents.failure("busy", "Sunmi's camera scanner is already open")
        val current = LegacyCameraProxyActivity.Session(extras())
        session = current
        LegacyCameraProxyActivity.pending = current
        try {
            ctx.startActivity(Intent(ctx, LegacyCameraProxyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            current.result.complete(LegacyCameraProxyActivity.Outcome.Failed(e.message ?: "Could not open the scanner"))
        }
        val opened = withTimeoutOrNull(OPEN_TIMEOUT_MS) { current.opened.await() }
        if (opened != true) {
            LegacyCameraProxyActivity.pending = null
            val failure = if (current.result.isCompleted) current.result.await() as? LegacyCameraProxyActivity.Outcome.Failed else null
            current.result.complete(LegacyCameraProxyActivity.Outcome.Stopped)
            session = null
            return CommandResult.Failure(
                if (failure != null) "unavailable" else "ui_blocked",
                failure?.message ?: "Android did not let HAL open Sunmi's scanner (allow \"display over other apps\" for HAL)",
                CommandResult.ErrorType.UNAVAILABLE,
            )
        }
        emitStateChanged(buildJsonObject { put("state", "SCANNING") })
        scope.launch {
            val outcome = current.result.await()
            if (LegacyCameraProxyActivity.pending === current) LegacyCameraProxyActivity.pending = null
            if (session === current) session = null
            when (outcome) {
                is LegacyCameraProxyActivity.Outcome.Read -> {
                    val raw = outcome.value.toByteArray(Charsets.UTF_8)
                    val body = ScannerEvents.barcode(raw, 0, raw.size, formatOf(outcome.symbology), null)
                    emitBarcode(JsonObject(body + ("symbology" to JsonPrimitive(outcome.symbology))))
                    emit("barcodeScanner.onScan", body)
                }
                is LegacyCameraProxyActivity.Outcome.Failed ->
                    emitError(buildJsonObject { put("code", "scanner_error"); put("message", outcome.message) })
                else -> Unit
            }
            emitStateChanged(buildJsonObject {
                put("state", "IDLE")
                put("reason", when (outcome) {
                    is LegacyCameraProxyActivity.Outcome.Read -> "read"
                    LegacyCameraProxyActivity.Outcome.Cancelled -> "cancelled"
                    LegacyCameraProxyActivity.Outcome.Stopped -> "stopped"
                    is LegacyCameraProxyActivity.Outcome.Failed -> "error"
                })
            })
        }
        return null
    }

    private fun status() = buildJsonObject {
        put("state", if (session?.result?.isCompleted == false) "SCANNING" else "IDLE")
        put("available", isSupported())
        put("app", context?.let { scannerApp(it) })
        put("illumination", illumination)
        put("deviceBeep", deviceBeep)
    }

    /** The extras Sunmi's scanner app reads; its settings and album buttons are hidden. */
    private fun extras() = Bundle().apply {
        putBoolean(CameraScanner.IS_OPEN_LIGHT, illumination)
        putBoolean(CameraScanner.PLAY_SOUND, deviceBeep)
        putBoolean(CameraScanner.PLAY_VIBRATE, false)
        putBoolean(CameraScanner.IS_SHOW_SETTING, false)
        putBoolean(CameraScanner.IS_SHOW_ALBUM, false)
        putBoolean(CameraScanner.IDENTIFY_MORE_CODE, false)
        for ((key, extra) in SYMBOLOGY_EXTRAS) putBoolean(extra, symbologies.getValue(key))
    }

    private fun emit(event: String, body: JsonObject) {
        callback?.onEvent(event, body.toString())
    }

    companion object {
        const val ID = "sunmi.scanner.legacycamera"
        private const val PRIORITY = 25
        private const val OPEN_TIMEOUT_MS = 5_000L
        private const val SETTING_ILLUMINATION = "illumination"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"

        /** HAL's symbology names (as the other scanners) → Sunmi's extras. */
        internal val SYMBOLOGY_EXTRAS = linkedMapOf(
            "EAN13" to CameraScanner.IS_EAN_13_ENABLE,
            "EAN8" to CameraScanner.IS_EAN_8_ENABLE,
            "UPC_A" to CameraScanner.IS_UPC_A_ENABLE,
            "UPC_E" to CameraScanner.IS_UPC_E_ENABLE,
            "CODE128" to CameraScanner.IS_CODE_128_ENABLE,
            "CODE39" to CameraScanner.IS_CODE_39_ENABLE,
            "CODE93" to CameraScanner.IS_CODE_93_ENABLE,
            "ITF" to CameraScanner.IS_INTERLEAVED_2_OF_5_ENABLE,
            "CODABAR" to CameraScanner.IS_CODABAR_ENABLE,
            "CODE11" to CameraScanner.IS_CODE_11_ENABLE,
            "GS1_DATABAR" to CameraScanner.IS_DATABAR_ENABLE,
            "GS1_DATABAR_EXPANDED" to CameraScanner.IS_DATABAR_EXP_ENABLE,
            "QR_CODE" to CameraScanner.IS_QR_CODE_ENABLE,
            "MICRO_QR" to CameraScanner.IS_MicroQR_ENABLE,
            "DATA_MATRIX" to CameraScanner.IS_DATA_MATRIX_ENABLE,
            "PDF417" to CameraScanner.IS_PDF417_ENABLE,
            "MICRO_PDF417" to CameraScanner.IS_Micro_PDF417_ENABLE,
            "AZTEC" to CameraScanner.IS_AZTEC_ENABLE,
            "HANXIN" to CameraScanner.IS_Hanxin_ENABLE,
        )

        internal val DEFAULT_SYMBOLOGIES: Map<String, Boolean> = SYMBOLOGY_EXTRAS.keys.associateWith {
            it !in setOf("CODE11", "GS1_DATABAR", "GS1_DATABAR_EXPANDED", "MICRO_QR", "MICRO_PDF417", "HANXIN")
        }

        /** Sunmi's symbol names (spaces, dashes and case vary) → HAL's; aliases first. */
        private val FORMAT_ALIASES = mapOf(
            "UPCA" to "UPC_A", "UPCE" to "UPC_E",
            "I25" to "ITF", "INTERLEAVED25" to "ITF", "INTERLEAVED2OF5" to "ITF",
            "DATABAR" to "GS1_DATABAR", "RSS14" to "GS1_DATABAR", "GS1DATABAR" to "GS1_DATABAR",
            "DATABAREXP" to "GS1_DATABAR_EXPANDED", "DATABAREXPANDED" to "GS1_DATABAR_EXPANDED",
            "RSSEXPANDED" to "GS1_DATABAR_EXPANDED", "GS1DATABAREXPANDED" to "GS1_DATABAR_EXPANDED",
            "QR" to "QR_CODE", "QRCODE" to "QR_CODE", "MICROQR" to "MICRO_QR",
            "DATAMATRIX" to "DATA_MATRIX", "MICROPDF417" to "MICRO_PDF417",
            "ISBN10" to "EAN13", "ISBN13" to "EAN13",
        )

        /** HAL's format for Sunmi's symbol name, or `UNKNOWN`. */
        internal fun formatOf(symbology: String?): String {
            val key = symbology.orEmpty().uppercase().filter { it.isLetterOrDigit() }
            return FORMAT_ALIASES[key] ?: SYMBOLOGY_EXTRAS.keys.firstOrNull { it.filter(Char::isLetterOrDigit) == key } ?: "UNKNOWN"
        }

        /** The scan light is on by default where the camera is the scanner: D2 Mini, D3 Mini, T1 Mini, T2 Mini. */
        internal fun lightByDefault(model: String?): Boolean {
            val normalized = model.orEmpty().uppercase().filter { it.isLetterOrDigit() }
            return listOf("D2MINI", "D3MINI", "T1MINI", "T2MINI").any { normalized.startsWith(it) }
        }

        internal fun parseSymbologies(input: JsonObject): Map<String, Boolean> {
            JsonParams.checkKeys(input, SYMBOLOGY_EXTRAS.keys)
            return input.mapValues { (key, value) -> booleanOf(key, value) }
        }

        private fun booleanOf(key: String, value: JsonElement): Boolean =
            (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                ?: throw IllegalArgumentException("$key must be true or false")

        private fun scannerIntent(ctx: Context): Intent = CameraScanner.getCameraScannerIntent(ctx)

        /** The package that would open, e.g. com.sunmi.scanner; null if none. */
        private fun scannerApp(ctx: Context): String? =
            scannerIntent(ctx).resolveActivity(ctx.packageManager)?.packageName
    }
}
