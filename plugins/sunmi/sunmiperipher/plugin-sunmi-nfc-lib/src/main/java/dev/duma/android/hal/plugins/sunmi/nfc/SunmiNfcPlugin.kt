package dev.duma.android.hal.plugins.sunmi.nfc

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * HAL plugin wrapping Sunmi's NFC module controller (peripheralmanager).
 *
 * `sunmi.nfc.getModules` and `sunmi.nfc.modulesChanged` share one snapshot: the plugin state,
 * the active controller, the shared watermark and every module with its type, selection,
 * watermark support and, for the built-in reader, the antenna location on the main display.
 * The event is sent, deduplicated, when the SDK module list, the Sunmi settings or the main
 * display change.
 */
@HalPluginSpec("sunmi.nfc", "Sunmi: NFC",
    "Select built-in and external NFC readers and adjust their watermark using the Sunmi peripheral manager.",
    devices = ["sunmi"], family = "Sunmi Peripheral")
class SunmiNfcPlugin internal constructor(
    private val context: Context?,
    private val sdk: NfcSdk,
    private val environment: NfcAntennaEnvironment,
    private val serialDispatcher: SerialDispatcher
) : BaseHalPlugin() {

    constructor(context: Context? = null) : this(
        context = context,
        sdk = SunmiNfcSdk,
        environment = context?.let(::AndroidNfcAntennaEnvironment) ?: UnavailableNfcAntennaEnvironment,
        serialDispatcher = MainThreadSerialDispatcher()
    )

    override val pluginId = "sunmi.nfc"
    override val version = 1

    private val executeMutex = Mutex()
    private val lifecycleLock = Any()
    private val snapshotEngine = NfcAntennaSnapshotEngine()

    @Volatile
    private var callback: HalPluginEventCallback? = null

    private var generation = 0L
    private var lifecycleToken: Any? = null
    private var listenerRegistration: NfcListenerRegistration? = null
    private var lastEmittedSnapshot: String? = null

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent("com.sunmi.nfc.ctrl").setPackage("com.sunmi.peripheralmanager")
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun getCapabilities(): List<String> = listOf("sunmi.nfc")

    override fun getDescriptor() = SunmiNfcPluginHal.contract.toPluginDescriptor(getCapabilities(), NfcSnapshotShape.models)

    private val router by lazy {
        Registry(this, SunmiNfcPluginHal.routes, { CommandResult.unsupportedMethod(it) },
            { CommandResult.badRequest(it) }, ValidationMode.OBSERVE,
            { android.util.Log.w("HAL.NFC", it.toString()) }, validator = Validator(NfcSnapshotShape.models))
    }

    override fun initialize(pluginContext: PluginContext) {
        val ctx = context ?: run {
            snapshotEngine.markUnavailable()
            emitSnapshotIfChanged()
            return
        }

        val token = Any()
        val activeGeneration: Long
        synchronized(lifecycleLock) {
            releaseResourcesLocked()
            activeGeneration = ++generation
            snapshotEngine.beginInitialization()
            lastEmittedSnapshot = null
            lifecycleToken = token

            environment.start {
                serialDispatcher.post { handleEnvironmentChange(activeGeneration) }
            }
            refreshEnvironment()
        }

        try {
            sdk.init(ctx) { success ->
                serialDispatcher.post { handleSdkInitialization(activeGeneration, token, success) }
            }
        } catch (_: Exception) {
            serialDispatcher.post { handleSdkInitialization(activeGeneration, token, false) }
        }
    }

    @HalCommand("getModules", "Get the current reader snapshot. The state is initializing until the first module list arrives.",
        output = NfcSnapshotShape::class)
    @HalExample("Two readers", output = MODULES_EXAMPLE)
    internal fun getModules(): CommandResult {
        val json = synchronized(lifecycleLock) {
            refreshEnvironment()
            snapshotEngine.snapshot().toJson()
        }
        return CommandResult.Success(json)
    }

    @HalCommand("switchModule", "Activate a reader from the current module list.")
    @HalInput("sn", Kind.STRING, "Serial number. Omit or leave blank for the built-in reader.", required = false)
    @HalExample("Built-in reader")
    @HalExample("External reader", """{"sn":"NFC-002"}""")
    internal fun switchModule(input: JsonObject): CommandResult {
        if (!snapshotEngine.isReady()) {
            return CommandResult.unavailable("NFC module list not received yet")
        }
        val requestedSn = JSONObject(input.toString()).optString("sn", "").trim()
        val sn = if (requestedSn.isEmpty()) {
            snapshotEngine.hostSn()
                ?: return CommandResult.badRequest("No built-in NFC module on the list")
        } else {
            if (!snapshotEngine.hasModule(requestedSn)) {
                return CommandResult.badRequest("NFC module $requestedSn is not on the list")
            }
            requestedSn
        }
        sdk.switchNfc(sn)
        return CommandResult.Success()
    }

    @HalCommand("setWatermarkAlpha", "Set the shared watermark level. Wait for the NFC adapter to restart after switching modules.")
    @HalInput("alpha", Kind.INTEGER, "Watermark level.", minimum = "0", maximum = "100", unit = "%")
    @HalExample("Maximum", """{"alpha":100}""")
    internal fun setWatermarkAlpha(input: JsonObject): CommandResult {
        val alpha = JSONObject(input.toString()).getInt("alpha")
        if (alpha !in 0..100) {
            return CommandResult.badRequest("alpha must be 0-100")
        }
        if (!snapshotEngine.isReady()) {
            return CommandResult.unavailable("NFC module list not received yet")
        }
        // While switching modules the Sunmi service restarts the NFC adapter for a few
        // seconds and drops watermark calls ("setWaterMark but nfc adapter closed!")
        // without saving them, so report that instead of a false success.
        if (isNfcAdapterOff()) {
            return CommandResult.unavailable(
                "NFC adapter is off (switching modules?), retry when it is on"
            )
        }
        sdk.setWatermarkAlpha(alpha)
        return CommandResult.Success()
    }

    override suspend fun onExecute(method: String, params: String): CommandResult = executeMutex.withLock {
        try {
            router.dispatch(method, Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject)
        } catch (e: IllegalArgumentException) {
            CommandResult.badRequest("Invalid JSON parameters")
        } catch (e: org.json.JSONException) {
            CommandResult.badRequest(e.message ?: "Invalid parameters")
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    override fun dispose() {
        synchronized(lifecycleLock) {
            ++generation
            releaseResourcesLocked()
            snapshotEngine.markUnavailable()
            snapshotEngine.updateEnvironment(SettingsSnapshot.UNREADABLE, DisplaySnapshot.Unavailable)
            lastEmittedSnapshot = null
        }
    }

    /** True when the device has an NFC adapter and it is not on. `isEnabled` needs no permission. */
    private fun isNfcAdapterOff(): Boolean {
        val adapter = try {
            context?.let { NfcAdapter.getDefaultAdapter(it) }
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            !adapter.isEnabled
        } catch (_: Exception) {
            false
        }
    }

    private fun handleSdkInitialization(
        expectedGeneration: Long,
        token: Any,
        success: Boolean
    ) {
        synchronized(lifecycleLock) {
            if (generation != expectedGeneration || lifecycleToken !== token) return
            if (!success) {
                snapshotEngine.markUnavailable()
                refreshEnvironment()
                emitSnapshotIfChanged()
                return
            }
            try {
                val registration = sdk.registerListener { nfcList ->
                    val copied = nfcList.orEmpty().map { nfc ->
                        CachedNfcModule(
                            sn = nfc.sn.orEmpty(),
                            sdkType = nfc.type,
                            selected = nfc.isSelect,
                            watermarkAlpha = nfc.waterMarkAlpha
                        )
                    }
                    serialDispatcher.post { handleModuleList(expectedGeneration, token, copied) }
                }
                if (generation != expectedGeneration || lifecycleToken !== token) {
                    registration.unregister()
                    return
                }
                listenerRegistration = registration
            } catch (_: Exception) {
                snapshotEngine.markUnavailable()
                refreshEnvironment()
                emitSnapshotIfChanged()
            }
        }
    }

    private fun handleModuleList(
        expectedGeneration: Long,
        token: Any,
        modules: List<CachedNfcModule>
    ) {
        synchronized(lifecycleLock) {
            if (generation != expectedGeneration || lifecycleToken !== token) return
            snapshotEngine.markReady(modules)
            refreshEnvironment()
            emitSnapshotIfChanged()
        }
    }

    private fun handleEnvironmentChange(expectedGeneration: Long) {
        synchronized(lifecycleLock) {
            if (generation != expectedGeneration) return
            refreshEnvironment()
            emitSnapshotIfChanged()
        }
    }

    private fun refreshEnvironment() {
        val settings = try {
            environment.readSettings()
        } catch (_: Exception) {
            SettingsSnapshot.UNREADABLE
        }
        val display = try {
            environment.readDisplay()
        } catch (_: Exception) {
            DisplaySnapshot.Unavailable
        }
        snapshotEngine.updateEnvironment(settings, display)
    }

    @HalEvent("modulesChanged", "A reader, selection, watermark, antenna location or display setting changed.",
        payload = NfcSnapshotShape::class)
    @HalEventExample("Two readers", MODULES_EXAMPLE)
    private fun emitSnapshotIfChanged() {
        val eventCallback = callback ?: return
        val json = snapshotEngine.snapshot().toJson()
        if (json == lastEmittedSnapshot) return
        lastEmittedSnapshot = json
        eventCallback.onEvent(MODULES_CHANGED, json)
    }

    private fun releaseResourcesLocked() {
        listenerRegistration?.let { registration ->
            try {
                registration.unregister()
            } catch (_: Exception) {
                // The remote service may already be gone.
            }
        }
        listenerRegistration = null
        lifecycleToken = null
        try {
            environment.stop()
        } catch (_: Exception) {
            // Idempotent teardown.
        }
    }

    private companion object {
        const val MODULES_CHANGED = "sunmi.nfc.modulesChanged"
        const val MODULES_EXAMPLE =
            """{"state":"ready","controller":"builtin","watermarkAlpha":100,"modules":[""" +
                """{"sn":"NFC-001","type":"host","selected":true,"hasWatermark":true,""" +
                """"location":{"displayId":0,"displayWidthPx":1920,"displayHeightPx":1080,"rotationDegrees":0,""" +
                """"rect":{"x":1200,"y":470,"width":200,"height":200},"estimated":false},"locationUnavailableReason":null},""" +
                """{"sn":"NFC-002","type":"accessory","selected":false,"hasWatermark":false,""" +
                """"location":null,"locationUnavailableReason":"notBuiltIn"}]}"""
    }
}
