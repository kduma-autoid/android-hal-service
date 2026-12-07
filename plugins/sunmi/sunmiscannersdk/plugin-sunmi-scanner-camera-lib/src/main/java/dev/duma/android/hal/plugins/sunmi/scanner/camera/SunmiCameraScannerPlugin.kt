package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.DescriptorGroup
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.sunmi.scanner.camera.camera.Camera2FrameSource
import dev.duma.android.hal.plugins.sunmi.scanner.camera.camera.FrameSource
import dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder.BarcodeDecoder
import dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder.SunmiImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicLong

/**
 * The built-in camera scanner of Sunmi devices (D3 Mini, T2 Mini and others with a camera), decoded in software by
 * Sunmi's Camera-Based Barcode Scanner SDK. No Sunmi UI: HAL streams camera frames to the decoder with the camera's
 * light on as the scan light. See docs/spec/sunmi-camera-scanner.md.
 */
class SunmiCameraScannerPlugin internal constructor(
    private val appContext: Context?,
    private val newBeeper: (Context) -> Beeper,
    private val newDecoder: () -> BarcodeDecoder,
    private val newFrameSource: (Context) -> FrameSource,
    private val ui: ScanUi,
) : BaseHalPlugin() {
    constructor(appContext: Context? = null) : this(appContext, ::Beeper, ::SunmiImageDecoder, ::Camera2FrameSource, AndroidScanUi())

    override val pluginId = ID
    override val version = 2
    @Volatile private var callback: HalPluginEventCallback? = null
    @Volatile private var context: Context? = appContext?.applicationContext
    @Volatile private var controller: CameraScanController? = null
    @Volatile private var frameSource: FrameSource? = null
    @Volatile private var beeper: Beeper? = null
    private val generation = AtomicLong()
    private val commands = Mutex()

    /** [SETTING_ILLUMINATION], or what [setIllumination] chose until the plugin restarts. */
    @Volatile private var illumination = true
    /** [SETTING_DEVICE_BEEP]: the device beeps for each code read. */
    @Volatile private var deviceBeepEnabled = true
    @Volatile private var readBeep = true
    /** [SETTING_PREVIEW], or what [setPreview] chose until the plugin restarts. */
    @Volatile private var preview = false

    /** While [start] runs (it may try twice), state changes are held so a retry shows as one STARTING. */
    private val startLock = Any()
    private var startInProgress = false
    private var startAnnounced = false
    private var idleHeld = false

    override fun isSupported(): Boolean {
        val pm = context?.packageManager ?: return false
        return Build.BRAND.equals("SUNMI", ignoreCase = true) && pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    override fun getCapabilities() = listOf(ID)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_ILLUMINATION,
            title = "Turn on the scan light while reading",
            description = "The camera's light (on the D2 Mini, D3 Mini and T2 Mini the scanner's light or aiming indicator, " +
                "on by default there; elsewhere a flashlight, off by default) is on while HAL reads. Turn off for glossy " +
                "codes or screens that glare. Applies from the next scan.",
            default = lightByDefault(Build.MODEL),
        ),
        PluginSetting(
            key = SETTING_DEVICE_BEEP,
            title = "Beep for each code read",
            description = "HAL plays the good-read beep from the device's speaker, at the media volume.",
            default = true,
        ),
        PluginSetting(
            key = SETTING_PREVIEW,
            title = "Show a live camera preview while reading",
            description = "A small window in the top right corner shows what the camera sees and the last code read; " +
                "touching it stops reading, the app below stays usable. Needs the \"display over other apps\" permission " +
                "for HAL. Applies from the next scan.",
            default = false,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        when (key) {
            SETTING_ILLUMINATION -> illumination = value
            SETTING_DEVICE_BEEP -> deviceBeepEnabled = value
            SETTING_PREVIEW -> preview = value
        }
    }

    override fun getDescriptor(): PluginDescriptor = descriptor().let { if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental() }

    @Synchronized
    override fun initialize(pluginContext: PluginContext) {
        val epoch = generation.incrementAndGet()
        closeController()
        val ctx = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        context = ctx
        illumination = pluginContext.getBooleanSetting(SETTING_ILLUMINATION, default = lightByDefault(Build.MODEL))
        deviceBeepEnabled = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        preview = pluginContext.getBooleanSetting(SETTING_PREVIEW, default = false)
        readBeep = true
        beeper?.release()
        beeper = newBeeper(ctx)
        val frames = newFrameSource(ctx)
        frameSource = frames
        controller = CameraScanController(newDecoder, frames, object : CameraScanController.Events {
            override fun onStateChanged(state: CameraScanController.State) {
                if (generation.get() != epoch) return
                synchronized(startLock) {
                    if (startInProgress) {
                        when (state) {
                            CameraScanController.State.STARTING -> if (startAnnounced) return else startAnnounced = true
                            CameraScanController.State.IDLE -> { idleHeld = true; return }
                            CameraScanController.State.SCANNING -> idleHeld = false
                        }
                    }
                }
                reportState(state)
            }

            override fun onBarcode(symbol: Int, bytes: ByteArray) {
                if (generation.get() != epoch) return
                if (deviceBeepEnabled && readBeep) beeper?.beep()
                val (format, aimId) = CameraScanSettings.describe(symbol)
                val body = ScannerEvents.barcode(bytes, 0, bytes.size, format, aimId)
                emit("$ID.barcode", body)
                emit("barcodeScanner.onScan", body)
                ui.previewCode(String(bytes, Charsets.UTF_8))
            }

            override fun onError(code: String, message: String) {
                if (generation.get() != epoch) return
                emit("$ID.error", buildJsonObject { put("code", code); put("message", message) })
            }
        }).also { created ->
            created.frameTap = { luminance, width, height -> if (ui.previewShown) ui.previewFrame(luminance, width, height) }
        }
        pluginContext.setPluginAvailable(isSupported())
    }

    @Synchronized
    override fun dispose() {
        generation.incrementAndGet()
        closeController()
        context?.let { ui.releaseCameraAccess(it) }
        beeper?.release()
        beeper = null
        callback = null
    }

    private fun closeController() {
        controller?.close()
        controller = null
        frameSource = null
        ui.hidePreview()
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
                    start(single = operation == "trigger")
                    buildJsonObject { if (method == "barcodeScanner.trigger") put("status", "scanning") }
                }
                "stop" -> {
                    JsonParams.checkKeys(input, emptySet())
                    controller?.stop()
                    buildJsonObject {}
                }
                "getDeviceInfo" -> {
                    JsonParams.checkKeys(input, emptySet())
                    deviceInfo()
                }
                "getSymbologies" -> {
                    JsonParams.checkKeys(input, emptySet())
                    CameraScanSettings.decodeSymbologies(requireController().values())
                }
                "setSymbologies" -> {
                    val values = CameraScanSettings.parseSymbologies(input)
                    requireController().write(values)
                    buildJsonObject {}
                }
                "getSymbologyOptions" -> {
                    JsonParams.checkKeys(input, emptySet())
                    CameraScanSettings.decodeOptions(requireController().values())
                }
                "setSymbologyOptions" -> {
                    val values = CameraScanSettings.parseOptions(input)
                    requireController().write(values)
                    buildJsonObject {}
                }
                "isIllumination" -> {
                    JsonParams.checkKeys(input, emptySet())
                    buildJsonObject { put("enabled", illumination) }
                }
                "setIllumination" -> {
                    JsonParams.checkKeys(input, setOf("enabled"))
                    illumination = JsonParams.boolean(input, "enabled")
                    buildJsonObject {}
                }
                "getDuplicateFilter" -> {
                    JsonParams.checkKeys(input, emptySet())
                    duplicateFilterJson(requireController().duplicateFilter)
                }
                "setDuplicateFilter" -> {
                    JsonParams.checkKeys(input, setOf("mode", "timeoutMs"))
                    val active = requireController()
                    val current = active.duplicateFilter
                    val mode = if ("mode" in input) parseFilterMode(JsonParams.string(input, "mode")) else current.mode
                    val timeout = if ("timeoutMs" in input) JsonParams.integer(input, "timeoutMs").toLong() else current.timeoutMs
                    require(timeout in 0..MAX_REREAD_MS) { "timeoutMs must be 0..$MAX_REREAD_MS" }
                    active.duplicateFilter = CameraScanController.DuplicateFilter(mode, timeout)
                    buildJsonObject {}
                }
                "isPreview" -> {
                    JsonParams.checkKeys(input, emptySet())
                    buildJsonObject { put("enabled", preview) }
                }
                "setPreview" -> {
                    JsonParams.checkKeys(input, setOf("enabled"))
                    preview = JsonParams.boolean(input, "enabled")
                    buildJsonObject {}
                }
                "isBeep" -> {
                    JsonParams.checkKeys(input, emptySet())
                    buildJsonObject { put("enabled", deviceBeepEnabled && readBeep) }
                }
                "setBeep" -> {
                    JsonParams.checkKeys(input, setOf("enabled"))
                    readBeep = JsonParams.boolean(input, "enabled")
                    buildJsonObject {}
                }
                "beep" -> {
                    JsonParams.checkKeys(input, setOf("kind"))
                    val kind = if ("kind" in input) JsonParams.string(input, "kind") else "ok"
                    require(kind == "ok" || kind == "error") { "kind must be ok or error" }
                    val sound = beeper ?: throw ScannerException("unavailable", "The camera scanner is not initialized")
                    if (kind == "error") sound.errorBeep() else sound.beep()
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

    /**
     * Starts a session. If Android refuses the camera to HAL (in the background, or no CAMERA permission yet), gets camera
     * access ([ScanUi.acquireCameraAccess]) and tries once more. The preview opens once the camera runs.
     */
    private suspend fun start(single: Boolean) {
        val active = requireController()
        if (!isSupported()) throw ScannerException("unavailable", "This is not a Sunmi device with a camera")
        synchronized(startLock) {
            if (startInProgress) throw ScannerException("busy", "The camera scanner is already starting")
            startInProgress = true
            startAnnounced = false
            idleHeld = false
        }
        try {
            startOrRetry(active, single)
            if (preview) openPreview()
        } finally {
            val idle = synchronized(startLock) {
                startInProgress = false
                idleHeld && active.state == CameraScanController.State.IDLE
            }
            if (idle) reportState(CameraScanController.State.IDLE)
        }
    }

    /** Opens the preview window; without the overlay permission the session goes on with no preview. */
    private fun openPreview() {
        val active = controller ?: return
        if (active.state != CameraScanController.State.SCANNING) return
        val camera = active.camera ?: frameSource?.describe() ?: return
        val shown = PreviewOverlay.Camera(camera.width, camera.height, camera.sensorOrientation, camera.facing == "front")
        if (!ui.showPreview(requireContext(), shown) { active.stop() }) {
            Log.w(TAG, "The preview may not be shown (no \"display over other apps\" permission); reading without it")
        }
    }

    private fun reportState(state: CameraScanController.State) {
        if (state == CameraScanController.State.IDLE) ui.hidePreview()
        emit("$ID.stateChanged", buildJsonObject { put("state", state.name) })
    }

    private suspend fun startOrRetry(active: CameraScanController, single: Boolean) {
        try {
            active.start(single, illumination)
        } catch (e: ScannerException) {
            // With camera access already held, there is nothing more to try.
            if (e.code !in ACCESS_CODES || ui.cameraAccess) throw e
            Log.i(TAG, "Camera refused (${e.code}); getting camera access")
            val context = requireContext()
            if (!ui.acquireCameraAccess(context)) {
                // Android opens a window of an app in the background only with an exemption such as this permission.
                val hint = if (ui.canShowPreview(context)) "" else "; HAL needs the display-over-other-apps permission to use the camera in the background"
                throw ScannerException(e.code, "${e.message}; camera access could not be gained or the permission was refused$hint")
            }
            active.start(single, illumination)
        }
    }

    private fun parseFilterMode(name: String): CameraScanController.DuplicateFilter.Mode =
        CameraScanController.DuplicateFilter.Mode.entries.firstOrNull { it.name.lowercase() == name }
            ?: throw IllegalArgumentException("mode must be off, reread or session")

    private fun duplicateFilterJson(filter: CameraScanController.DuplicateFilter) = buildJsonObject {
        put("mode", filter.mode.name.lowercase())
        put("timeoutMs", filter.timeoutMs)
    }

    private fun requireController(): CameraScanController =
        controller ?: throw ScannerException("unavailable", "The camera scanner is not initialized")

    private fun requireContext(): Context = context ?: throw ScannerException("unavailable", "The camera scanner is not initialized")

    private fun status(): JsonObject = buildJsonObject {
        val active = controller
        put("state", active?.state?.name ?: "UNAVAILABLE")
        put("available", active != null && isSupported())
        put("session", active?.session?.name ?: "NONE")
        put("illumination", illumination)
        put("deviceBeep", deviceBeepEnabled && readBeep)
        put("preview", preview)
        put("previewAllowed", context?.let { ui.canShowPreview(it) } == true)
        put("previewShown", ui.previewShown)
        put("cameraService", ui.cameraAccess)
    }

    private fun deviceInfo(): JsonObject = buildJsonObject {
        val camera = controller?.camera ?: frameSource?.describe()
        put("decoderVersion", JsonPrimitive(controller?.decoderVersion))
        put("cameraId", JsonPrimitive(camera?.cameraId))
        put("facing", JsonPrimitive(camera?.facing))
        put("width", JsonPrimitive(camera?.width))
        put("height", JsonPrimitive(camera?.height))
        put("flash", JsonPrimitive(frameSource?.describe()?.illumination))
    }

    private fun emit(event: String, body: JsonObject) {
        try {
            callback?.onEvent(event, body.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Event callback failed for $event", e)
        }
    }

    private fun descriptor() = PluginDescriptor(
        pluginId = ID, name = "Sunmi: Scanner (Camera)", version = version,
        description = "Reads barcodes with the device camera, decoded by Sunmi's camera scanner SDK with no Sunmi UI. On the D3 Mini and T2 Mini this is the built-in scanner.",
        capabilities = getCapabilities(),
        // Lowest of the barcodeScanner providers: a camera reads slower than a scanner head.
        interfaces = listOf(InterfaceBinding("barcodeScanner", priority = 40)),
        groups = listOf(
            DescriptorGroup("Scanning", methods = listOf(
                method("trigger", "Read one barcode with the camera, light on, until decoded or stopped. Returns once the camera runs."),
                method("stop", "Stop reading and turn the camera off; already idle is a successful no-op."),
                method("startContinuous", "Read each barcode shown to the camera until stop; a code still in view is reported as the duplicate filter says."),
                method("getStatus", "Session state (IDLE, STARTING, SCANNING), whether the camera scanner can be used, the session kind, " +
                    "the light, beep and preview settings, whether the preview may be shown (overlay permission) and is shown, and whether " +
                    "the camera foreground service runs (HAL then uses the camera in the background).",
                    output = EXAMPLE_STATUS),
                method("getDeviceInfo", "The decoder library's version (null until the first scan) and the camera used: id, facing, frame size, whether it has a light.",
                    output = EXAMPLE_DEVICE),
            )),
            DescriptorGroup("Configuration", methods = listOf(
                method("getSymbologies", "Which symbologies the decoder reads.", output = CameraScanSettings.factorySymbologies.toString()),
                method("setSymbologies", "Enable or disable the given symbologies, also during a session; until HAL stops.",
                    params = CameraScanSettings.factorySymbologies.toString()),
                method("getSymbologyOptions", "ISBN conversion of EAN-13 and reading of inverse (light on dark) 2D codes.",
                    output = CameraScanSettings.factoryOptions.toString()),
                method("setSymbologyOptions", "Change the given options; until HAL stops.", params = CameraScanSettings.factoryOptions.toString()),
                method("isIllumination", "Whether the light is on while reading.", output = "{\"enabled\":true}"),
                method("setIllumination", "Light on or off from the next scan, until the plugin restarts; the setting is the default.",
                    params = "{\"enabled\":false}"),
                method("isPreview", "Whether reading shows the live camera preview window.", output = "{\"enabled\":false}"),
                method("setPreview", "Live preview window on or off from the next scan, until the plugin restarts; the setting is the default.",
                    params = "{\"enabled\":true}"),
                method("getDuplicateFilter", "How continuous reading reports a code it keeps seeing: reread (not again until out of " +
                    "view for timeoutMs; the default, 1000 ms), session (each code once until stop) or off (every frame it is decoded in).",
                    output = EXAMPLE_DUPLICATE_FILTER),
                method("setDuplicateFilter", "Change mode and/or timeoutMs (0..$MAX_REREAD_MS), at once, also during a session; " +
                    "until the plugin restarts.", params = EXAMPLE_DUPLICATE_FILTER),
                method("isBeep", "Whether a code read beeps.", output = "{\"enabled\":true}"),
                method("setBeep", "Beep for codes read or not, until the plugin restarts.", params = "{\"enabled\":false}"),
                method("beep", "Play a sound on the device's speaker, kind ok (default) or error.", params = "{\"kind\":\"ok\"}"),
            )),
            DescriptorGroup(events = listOf(
                EventDescriptor("$ID.barcode", "Decoded barcode. data is the bytes as UTF-8, rawData the exact bytes; aimId is " +
                    "derived from the symbology (the decoder reports no AIM modifier).", ID,
                    exampleEvent = "{\"data\":\"5901234123457\",\"format\":\"EAN13\",\"rawData\":\"NTkwMTIzNDEyMzQ1Nw==\",\"aimId\":\"]E0\"}"),
                EventDescriptor("$ID.stateChanged", "The scan session changed: STARTING, SCANNING or IDLE.", ID, exampleEvent = "{\"state\":\"SCANNING\"}"),
                EventDescriptor("$ID.error", "The camera failed during a session, which ended.", ID,
                    exampleEvent = "{\"code\":\"camera_in_use\",\"message\":\"Another app took the camera\"}"),
            )),
        ),
    )

    private fun method(name: String, description: String, params: String = "{}", output: String = "{}") =
        ScannerEvents.method(ID, name, description, params, output)

    companion object {
        const val ID = "sunmi.scanner.camera"
        private const val TAG = "CameraScanner"
        private const val SETTING_ILLUMINATION = "illumination"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"
        private const val SETTING_PREVIEW = "preview"
        /** Models whose camera is the scanner, with its light as the scan light (normalized: upper case, letters and digits). */
        private val SCANNER_CAMERA_MODELS = listOf("D2MINI", "D3MINI", "T2MINI")

        /** Whether the scan light is on by default: on models where the camera is the scanner (D3 MINI, T2mini, T2mini_s, D2mini). */
        internal fun lightByDefault(model: String?): Boolean {
            val normalized = model.orEmpty().uppercase().filter { it.isLetterOrDigit() }
            return SCANNER_CAMERA_MODELS.any { normalized.startsWith(it) }
        }
        private const val MAX_REREAD_MS = 3_600_000L
        internal const val EXAMPLE_DUPLICATE_FILTER = "{\"mode\":\"reread\",\"timeoutMs\":1000}"
        private val ACCESS_CODES = setOf("camera_disabled", "permission_denied")
        internal const val EXAMPLE_STATUS =
            "{\"state\":\"IDLE\",\"available\":true,\"session\":\"NONE\",\"illumination\":true,\"deviceBeep\":true,\"preview\":false,\"previewAllowed\":true,\"previewShown\":false,\"cameraService\":false}"
        internal const val EXAMPLE_DEVICE =
            "{\"decoderVersion\":\"V1.5.8 (jar V1.3.0)\",\"cameraId\":\"0\",\"facing\":\"front\",\"width\":1280,\"height\":720,\"flash\":true}"
    }
}
