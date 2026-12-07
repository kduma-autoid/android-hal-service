package dev.duma.android.hal.plugins.sunmi.nfc

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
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

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor.withFlatLists(
        pluginId = pluginId,
        name = "Sunmi: NFC",
        description = "Turns the NFC modules (under-screen and external) on and off through the Sunmi peripheral manager, available on Sunmi devices such as the FLEX 3, CPad and L3.",
        version = version,
        capabilities = getCapabilities(),
        methods = listOf(
            MethodDescriptor(
                "sunmi.nfc.getModules",
                "Get the NFC modules snapshot (same body as sunmi.nfc.modulesChanged). " +
                    "state is initializing until the Sunmi service reports the module list.",
                "sunmi.nfc",
                exampleParameters = "{}",
                exampleOutput = MODULES_EXAMPLE
            ),
            MethodDescriptor(
                "sunmi.nfc.switchModule",
                "Switch the active NFC module. sn must be on the module list; without sn the " +
                    "built-in (host) module is selected.",
                "sunmi.nfc",
                exampleParameters = """{"sn":"NFC-002"}""",
                exampleOutput = "{}"
            ),
            MethodDescriptor(
                "sunmi.nfc.setWatermarkAlpha",
                "Set NFC watermark transparency (0-100). One value shared by every module with a " +
                    "watermark; set while an accessory is active, it is applied when switching back. " +
                    "Fails with unavailable while the NFC adapter is off (a few seconds after switchModule).",
                "sunmi.nfc",
                exampleParameters = """{"alpha":100}""",
                exampleOutput = "{}"
            )
        ),
        events = listOf(
            EventDescriptor(
                MODULES_CHANGED,
                "Fired with the full snapshot when the modules, the active module, the watermark, " +
                    "the antenna location or the main display change. state: initializing | ready | " +
                    "unavailable. controller: builtin | external | unknown. type: host | ext | accessory | " +
                    "subScreen | unknown. location: antenna rect in full-display pixels for the current " +
                    "rotation (host only), otherwise null with locationUnavailableReason.",
                "sunmi.nfc",
                exampleEvent = MODULES_EXAMPLE
            )
        )
    )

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

    override suspend fun onExecute(method: String, params: String): CommandResult = executeMutex.withLock {
        try {
            when (method) {
                "sunmi.nfc.getModules" -> {
                    val json = synchronized(lifecycleLock) {
                        refreshEnvironment()
                        snapshotEngine.snapshot().toJson()
                    }
                    CommandResult.Success(json)
                }
                "sunmi.nfc.switchModule" -> {
                    if (!snapshotEngine.isReady()) {
                        return@withLock CommandResult.unavailable("NFC module list not received yet")
                    }
                    val requestedSn = JSONObject(params.ifBlank { "{}" }).optString("sn", "").trim()
                    val sn = if (requestedSn.isEmpty()) {
                        snapshotEngine.hostSn()
                            ?: return@withLock CommandResult.badRequest("No built-in NFC module on the list")
                    } else {
                        if (!snapshotEngine.hasModule(requestedSn)) {
                            return@withLock CommandResult.badRequest("NFC module $requestedSn is not on the list")
                        }
                        requestedSn
                    }
                    sdk.switchNfc(sn)
                    CommandResult.Success()
                }
                "sunmi.nfc.setWatermarkAlpha" -> {
                    val alpha = JSONObject(params).getInt("alpha")
                    if (alpha !in 0..100) {
                        return@withLock CommandResult.badRequest("alpha must be 0-100")
                    }
                    if (!snapshotEngine.isReady()) {
                        return@withLock CommandResult.unavailable("NFC module list not received yet")
                    }
                    // While switching modules the Sunmi service restarts the NFC adapter for a few
                    // seconds and drops watermark calls ("setWaterMark but nfc adapter closed!")
                    // without saving them, so report that instead of a false success.
                    if (isNfcAdapterOff()) {
                        return@withLock CommandResult.unavailable(
                            "NFC adapter is off (switching modules?), retry when it is on"
                        )
                    }
                    sdk.setWatermarkAlpha(alpha)
                    CommandResult.Success()
                }
                else -> CommandResult.unsupportedMethod(method)
            }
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
