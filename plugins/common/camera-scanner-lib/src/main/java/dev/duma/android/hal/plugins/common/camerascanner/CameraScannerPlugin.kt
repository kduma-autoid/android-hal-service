package dev.duma.android.hal.plugins.common.camerascanner

import android.content.Context
import android.os.Build
import android.util.Log
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.interfaces.barcodePayload
import dev.duma.android.hal.interfaces.barcodeScanner
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerEvents
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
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
 * A `barcodeScanner` that reads with the device camera: HAL streams grayscale frames to a software decoder, with the
 * camera's light as the scan light, and no UI but an optional preview window. Subclasses choose the decoder and the
 * devices. Camera access in the background: [ScanUi]. See docs/spec/camera-scanner.md.
 */
abstract class CameraScannerPlugin(
    private val appContext: Context?,
    private val newBeeper: (Context) -> Beeper,
    private val newDecoder: () -> BarcodeDecoder,
    private val newFrameSource: (Context) -> FrameSource,
    private val ui: ScanUi,
) : BaseHalPlugin() {
    constructor(appContext: Context?, newDecoder: () -> BarcodeDecoder) :
        this(appContext, ::Beeper, newDecoder, ::Camera2FrameSource, AndroidScanUi())

    /** The decoder's symbologies and options. */
    protected abstract val decoderSettings: DecoderSettings
    /** Name shown in HAL. */
    protected abstract val displayName: String
    protected abstract val pluginDescription: String
    /** Priority among the `barcodeScanner` providers; camera scanners are below the scanner heads (100 and up). */
    protected abstract val priority: Int
    /** Why [isSupported] is false, as the trigger's error says. */
    protected abstract val unsupportedMessage: String
    /** The decoder version [getDeviceInfo's][EXAMPLE_DEVICE] example shows. */
    protected abstract val exampleDecoderVersion: String

    /** Whether this device can read with this plugin; [context] is the application's. */
    protected abstract fun isSupportedOn(context: Context): Boolean

    /** Whether the scan light is on by default: on models where the camera is the scanner. */
    protected open fun lightByDefault(): Boolean = lightByDefault(Build.MODEL)

    protected open val illuminationDescription: String =
        "The camera's light (on the Sunmi D2 Mini, D3 Mini and T2 Mini the scanner's light or aiming indicator, " +
            "on by default there; elsewhere a flashlight, off by default) is on while HAL reads. Turn off for glossy " +
            "codes or screens that glare. Applies from the next scan."

    /** What getSymbologyOptions describes; only asked if the decoder has options. */
    protected open val optionsDescription: String = "Options of the symbologies."

    /** How the barcode event's aimId comes about. */
    protected open val aimIdDescription: String =
        "aimId is derived from the symbology (the decoder reports no AIM modifier)."

    @Volatile private var callback: HalPluginEventCallback? = null
    @Volatile private var context: Context? = appContext?.applicationContext
    @Volatile private var controller: CameraScanController? = null
    @Volatile private var frameSource: FrameSource? = null
    @Volatile private var beeper: Beeper? = null
    private val generation = AtomicLong()
    private val commands = Mutex()

    /** [SETTING_ILLUMINATION], or what setIllumination chose until the plugin restarts. */
    @Volatile private var illumination = true
    /** [SETTING_DEVICE_BEEP]: the device beeps for each code read. */
    @Volatile private var deviceBeepEnabled = true
    @Volatile private var readBeep = true
    /** [SETTING_PREVIEW], or what setPreview chose until the plugin restarts. */
    @Volatile private var preview = true

    /** While [start] runs (it may try twice), state changes are held so a retry shows as one STARTING. */
    private val startLock = Any()
    private var startInProgress = false
    private var startAnnounced = false
    private var idleHeld = false

    override fun isSupported(): Boolean = context?.let(::isSupportedOn) ?: false

    override fun getCapabilities() = listOf(pluginId)

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_ILLUMINATION,
            title = "Turn on the scan light while reading",
            description = illuminationDescription,
            default = lightByDefault(),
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
            default = true,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        when (key) {
            SETTING_ILLUMINATION -> illumination = value
            SETTING_DEVICE_BEEP -> deviceBeepEnabled = value
            SETTING_PREVIEW -> preview = value
        }
    }

    override fun getDescriptor(): PluginDescriptor = contract.toPluginDescriptor(getCapabilities())

    @Synchronized
    override fun initialize(pluginContext: PluginContext) {
        val epoch = generation.incrementAndGet()
        closeController()
        val ctx = appContext?.applicationContext ?: pluginContext.applicationContext.applicationContext
        context = ctx
        illumination = pluginContext.getBooleanSetting(SETTING_ILLUMINATION, default = lightByDefault())
        deviceBeepEnabled = pluginContext.getBooleanSetting(SETTING_DEVICE_BEEP, default = true)
        preview = pluginContext.getBooleanSetting(SETTING_PREVIEW, default = true)
        readBeep = true
        beeper?.release()
        beeper = newBeeper(ctx)
        val frames = newFrameSource(ctx)
        frameSource = frames
        controller = CameraScanController(decoderSettings, newDecoder, frames, object : CameraScanController.Events {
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

            override fun onBarcode(code: BarcodeDecoder.Decoded) {
                if (generation.get() != epoch) return
                if (deviceBeepEnabled && readBeep) beeper?.beep()
                val (format, aimId) = decoderSettings.describe(code)
                val body = ScannerEvents.barcode(code.bytes, 0, code.bytes.size, format, aimId)
                emit("$pluginId.barcode", body)
                emit("barcodeScanner.onScan", body)
                ui.previewCode(String(code.bytes, Charsets.UTF_8))
            }

            override fun onError(code: String, message: String) {
                if (generation.get() != epoch) return
                emit("$pluginId.error", buildJsonObject { put("code", code); put("message", message) })
            }
        }, owner = pluginId).also { created ->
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
            router.dispatch(method, input)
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
        if (!isSupported()) throw ScannerException("unavailable", unsupportedMessage)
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
        val shown = PreviewCamera(camera.width, camera.height, camera.sensorOrientation, camera.facing == "front")
        if (!ui.showPreview(requireContext(), shown) { active.stop() }) {
            Log.w(TAG, "The preview may not be shown (no \"display over other apps\" permission); reading without it")
        }
    }

    private fun reportState(state: CameraScanController.State) {
        if (state == CameraScanController.State.IDLE) ui.hidePreview()
        emit("$pluginId.stateChanged", buildJsonObject { put("state", state.name) })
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

    /** getDeviceInfo's example. */
    val exampleDevice: String
        get() = "{\"decoderVersion\":${JsonPrimitive(exampleDecoderVersion)},\"cameraId\":\"0\",\"facing\":\"back\"," +
            "\"width\":1280,\"height\":720,\"flash\":true}"

    // A shared registration template specialized to the decoder. Creating it never starts a camera.
    private val registrations by lazy { cameraRoutes() }

    val contract by lazy {
        Contract(pluginId, displayName, pluginDescription, version,
            methods = registrations.map { it.command },
            events = listOf(
                event("barcode", "Decoded barcode. $aimIdDescription", barcodePayload,
                    """{"data":"5901234123457","format":"EAN13","rawData":"NTkwMTIzNDEyMzQ1Nw==","aimId":"]E0"}"""),
                event("stateChanged", "The scan session changed.", Shape(fields = listOf(
                    Field("state", "Current scan state.", Shape(Kind.STRING)))), """{"state":"SCANNING"}"""),
                event("error", "A scan failed.", Shape(fields = listOf(
                    Field("code", "Scanner error code.", Shape(Kind.STRING)),
                    Field("message", "Failure details.", Shape(Kind.STRING)))), """{"code":"camera_in_use","message":"Another app is using the camera."}""")
            ),
            bindings = listOf(Binding("barcodeScanner", priority)),
            devices = if (pluginId.startsWith("sunmi.")) setOf("sunmi") else setOf("generic", "sunmi"))
    }

    private fun event(name: String, description: String, shape: Shape, sample: String) =
        Event("$pluginId.$name", description, pluginId, shape, listOf(EventExample("Example", Json.parseToJsonElement(sample))))

    private val router by lazy {
        val trigger = Registration<CameraScannerPlugin, CommandResult>(barcodeScanner.methods.single { it.name == "barcodeScanner.trigger" }) { receiver, input ->
            JsonParams.checkKeys(input, emptySet())
            receiver.start(single = true)
            CommandResult.Success("""{"status":"scanning"}""")
        }
        val stop = registrations.single { it.command.name == "$pluginId.stop" }
        val interfaceStop = Registration(barcodeScanner.methods.single { it.name == "barcodeScanner.stop" }, invoke = stop.invoke)
        Registry(this, registrations + trigger + interfaceStop, { CommandResult.unsupportedMethod(it) },
            { CommandResult.badRequest(it) }, ValidationMode.OBSERVE, { java.util.logging.Logger.getLogger(TAG).warning(it.toString()) })
    }

    private fun cameraRoutes(): List<Registration<CameraScannerPlugin, CommandResult>> {
        val routes = mutableListOf<Registration<CameraScannerPlugin, CommandResult>>()
        fun command(
            name: String, description: String, group: String = "Configuration",
            inputShape: Shape = Shape(), outputShape: Shape = Shape(),
            params: String = "{}", output: String = "{}",
            run: suspend CameraScannerPlugin.(JsonObject) -> JsonObject
        ) {
            val sample = CommandExample("Example", Json.parseToJsonElement(params).jsonObject, Json.parseToJsonElement(output))
            val descriptor = Command("$pluginId.$name", description, pluginId, listOf(sample), inputShape, outputShape, group = group)
            routes.add(Registration(descriptor) { receiver, input -> CommandResult.Success(receiver.run(input).toString()) })
        }
        val bool = Shape(Kind.BOOLEAN)
        val text = Shape(Kind.STRING)
        val enabled = Shape(fields = listOf(Field("enabled", "Enable this setting.", bool)))
        val device = Shape(fields = listOf("decoderVersion", "cameraId", "facing", "width", "height", "flash").map {
            val type = when (it) {
                "width", "height" -> Kind.INTEGER
                "flash" -> Kind.BOOLEAN
                else -> Kind.STRING
            }
            Field(it, "Camera $it, if known.", Shape(type, nullable = true))
        })
        val statusShape = Shape(fields = listOf(Field("state", "Scanner state.", text), Field("session", "Current session.", text)) +
            listOf("available", "illumination", "deviceBeep", "preview", "previewAllowed", "previewShown", "cameraService").map {
                Field(it, "Current $it flag.", bool)
            })
        fun filterShape(required: Boolean) = Shape(fields = listOf(
            Field("mode", "Duplicate handling.", text.copy(allowedValues = listOf("off", "reread", "session").map(::JsonPrimitive)), required),
            Field("timeoutMs", "Delay before a repeated read.", Shape(Kind.INTEGER, minimum = 0.0, maximum = MAX_REREAD_MS.toDouble(), unit = "ms"), required)
        ))
        val beep = Shape(fields = listOf(Field("kind", "Sound to play.", text.copy(
            allowedValues = listOf("ok", "error").map(::JsonPrimitive)), required = false, defaultValue = JsonPrimitive("ok"))))
        fun symbologies(required: Boolean) = Shape(fields = decoderSettings.symbologies.keys.map {
            Field(it, "Enable $it decoding.", bool, required)
        })
        fun options(required: Boolean) = Shape(fields = decoderSettings.options.map { (key, values) ->
            Field(key, "Options for $key.", Shape(fields = values.map { (name, option) ->
                val choices = option.wireValues.map(option::decode)
                val type = if (choices.first().jsonPrimitive.isString) Kind.STRING else Kind.BOOLEAN
                Field(name, "Decoder option $name.", Shape(type, allowedValues = choices, nullable = required), required)
            }), required)
        })
        command("trigger", "Read one barcode with the camera.",
            group = "Scanning") { input ->
            JsonParams.checkKeys(input, emptySet())
            start(single = true)
            buildJsonObject {}
        }
        command("stop", "Stop reading.",
            group = "Scanning") { input ->
            JsonParams.checkKeys(input, emptySet())
            controller?.stop()
            buildJsonObject {}
        }
        command("startContinuous", "Read barcodes continuously until stopped.",
            group = "Scanning") { input ->
            JsonParams.checkKeys(input, emptySet())
            start(single = false)
            buildJsonObject {}
        }
        command("getStatus", "Return the current camera and session state.",
            group = "Scanning", outputShape = statusShape, output = EXAMPLE_STATUS) { input ->
            JsonParams.checkKeys(input, emptySet())
            status()
        }
        command("getDeviceInfo", "Return the camera and decoder details.",
            group = "Scanning", outputShape = device, output = exampleDevice) { input ->
            JsonParams.checkKeys(input, emptySet())
            deviceInfo()
        }
        command("getSymbologies", "List the supported symbologies.",
            outputShape = symbologies(true), output = decoderSettings.factorySymbologies.toString()) { input ->
            JsonParams.checkKeys(input, emptySet())
            decoderSettings.decodeSymbologies(requireController().values())
        }
        command("setSymbologies", "Enable or disable specific symbologies until HAL stops.",
            inputShape = symbologies(false), params = decoderSettings.factorySymbologies.toString()) { input ->
            val values = decoderSettings.parseSymbologies(input)
            requireController().write(values)
            buildJsonObject {}
        }
        if (decoderSettings.options.isNotEmpty()) {
            command("getSymbologyOptions", optionsDescription,
                outputShape = options(true), output = decoderSettings.factoryOptions.toString()) { input ->
                JsonParams.checkKeys(input, emptySet())
                decoderSettings.decodeOptions(requireController().values())
            }
            command("setSymbologyOptions", "Change decoder options until HAL stops.",
                inputShape = options(false), params = decoderSettings.factoryOptions.toString()) { input ->
                val values = decoderSettings.parseOptions(input)
                requireController().write(values)
                buildJsonObject {}
            }
        }
        command("isIllumination", "Check the scan light setting.",
            outputShape = enabled, output = """{"enabled":true}""") { input ->
            JsonParams.checkKeys(input, emptySet())
            buildJsonObject { put("enabled", illumination) }
        }
        command("setIllumination", "Change the light setting for the next scan.",
            inputShape = enabled, params = """{"enabled":false}""") { input ->
            JsonParams.checkKeys(input, setOf("enabled"))
            illumination = JsonParams.boolean(input, "enabled")
            buildJsonObject {}
        }
        command("isPreview", "Check whether the camera preview is enabled.",
            outputShape = enabled, output = """{"enabled":true}""") { input ->
            JsonParams.checkKeys(input, emptySet())
            buildJsonObject { put("enabled", preview) }
        }
        command("setPreview", "Set preview visibility for the next scan.",
            inputShape = enabled, params = """{"enabled":true}""") { input ->
            JsonParams.checkKeys(input, setOf("enabled"))
            preview = JsonParams.boolean(input, "enabled")
            buildJsonObject {}
        }
        command("getDuplicateFilter", "Read the current duplicate filter.",
            outputShape = filterShape(true), output = EXAMPLE_DUPLICATE_FILTER) { input ->
            JsonParams.checkKeys(input, emptySet())
            duplicateFilterJson(requireController().duplicateFilter)
        }
        command("setDuplicateFilter", "Change duplicate detection mode or timeout.",
            inputShape = filterShape(false), params = EXAMPLE_DUPLICATE_FILTER) { input ->
            JsonParams.checkKeys(input, setOf("mode", "timeoutMs"))
            val active = requireController()
            val current = active.duplicateFilter
            val mode = if ("mode" in input) parseFilterMode(JsonParams.string(input, "mode")) else current.mode
            val timeout = if ("timeoutMs" in input) JsonParams.integer(input, "timeoutMs").toLong() else current.timeoutMs
            require(timeout in 0..MAX_REREAD_MS) { "timeoutMs must be 0..$MAX_REREAD_MS" }
            active.duplicateFilter = CameraScanController.DuplicateFilter(mode, timeout)
            buildJsonObject {}
        }
        command("isBeep", "Check whether decoding plays a sound.",
            outputShape = enabled, output = """{"enabled":true}""") { input ->
            JsonParams.checkKeys(input, emptySet())
            buildJsonObject { put("enabled", deviceBeepEnabled && readBeep) }
        }
        command("setBeep", "Enable or disable the scan sound.",
            inputShape = enabled, params = """{"enabled":false}""") { input ->
            JsonParams.checkKeys(input, setOf("enabled"))
            readBeep = JsonParams.boolean(input, "enabled")
            buildJsonObject {}
        }
        command("beep", "Play a sound.",
            inputShape = beep, params = """{"kind":"ok"}""") { input ->
            JsonParams.checkKeys(input, setOf("kind"))
            val kind = if ("kind" in input) JsonParams.string(input, "kind") else "ok"
            require(kind == "ok" || kind == "error") { "kind must be ok or error" }
            val sound = beeper ?: throw ScannerException("unavailable", "The camera scanner is not initialized")
            if (kind == "error") sound.errorBeep() else sound.beep()
            buildJsonObject {}
        }
        return routes
    }

    companion object {
        /** Models whose camera is the scanner, with its light as the scan light (normalized: upper case, letters and digits). */
        private val SCANNER_CAMERA_MODELS = listOf("D2MINI", "D3MINI", "T2MINI")

        /** Whether the scan light is on by default: on models where the camera is the scanner (D3 MINI, T2mini, T2mini_s, D2mini). */
        fun lightByDefault(model: String?): Boolean {
            val normalized = model.orEmpty().uppercase().filter { it.isLetterOrDigit() }
            return SCANNER_CAMERA_MODELS.any { normalized.startsWith(it) }
        }

        private const val TAG = "CameraScanner"
        private const val SETTING_ILLUMINATION = "illumination"
        private const val SETTING_DEVICE_BEEP = "deviceBeep"
        private const val SETTING_PREVIEW = "preview"
        const val MAX_REREAD_MS = 3_600_000L
        const val EXAMPLE_DUPLICATE_FILTER = "{\"mode\":\"reread\",\"timeoutMs\":1000}"
        private val ACCESS_CODES = setOf("camera_disabled", "permission_denied")
        const val EXAMPLE_STATUS =
            "{\"state\":\"IDLE\",\"available\":true,\"session\":\"NONE\",\"illumination\":true,\"deviceBeep\":true,\"preview\":true,\"previewAllowed\":true,\"previewShown\":false,\"cameraService\":false}"
    }
}
