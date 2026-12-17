package dev.duma.android.hal.plugins.sunmi.scanner.external

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import android.content.Context
import com.sunmi.scanner.connector.InitStatusCallback
import com.sunmi.scanner.connector.ScanResultCallback
import com.sunmi.scanner.manager.LittleFlashScanner
import com.sunmi.sdk.ServiceConnectStatus
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.scanner.common.ScannerServiceManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * HAL plugin wrapping the Sunmi LittleFlashScanner SDK for external USB/serial
 * barcode scanner modules. Provides scan trigger, configuration, and lifecycle management.
 *
 * Scan results are delivered as [EVENT_BARCODE] events.
 */
@HalPluginSpec("sunmi.scanner.external", "Sunmi: Scanner (External)", "External USB or serial scanner modules for Sunmi devices, through the Sunmi LittleFlashScanner SDK.", devices = ["sunmi"], experimental = true)
@HalProvider("barcodeScanner", 50, [])
class SunmiExternalScannerPlugin(
    private val appContext: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.scanner.external"
    override val version = 1

    private var eventCallback: HalPluginEventCallback? = null
    private val mutex = Mutex()
    private var connectionListener: ServiceConnectStatus? = null
    @Volatile
    private var initialized = false

    companion object {
        private const val EVENT_BARCODE = "sunmi.scanner.external.barcode"
        // Unified `scanner` interface event (emitted alongside the native barcode event).
        private const val EVENT_ON_SCAN = "barcodeScanner.onScan"
        private const val EVENT_INITIALIZED = "sunmi.scanner.external.initialized"
        private const val EVENT_INIT_FAILED = "sunmi.scanner.external.initFailed"
        private const val EVENT_SERVICE_CONNECTED = "sunmi.scanner.external.serviceConnected"
        private const val EVENT_SERVICE_DISCONNECTED = "sunmi.scanner.external.serviceDisconnected"
    }

    private val scanResultCallback = object : ScanResultCallback {
        // Parameter names mirror the SDK's ScanResultCallback. The JSON keys below are the event's
        // existing payload contract, so they don't map 1:1 onto the parameter names.
        override fun onScanResultAvailable(qrResult: String?, barcodeSource: ByteArray?, status: String?, subStatus: String?) {
            val payload = JSONObject()
                .put("data", qrResult ?: "")
                .put("format", status ?: "")
                .put("status", subStatus ?: "")
            if (barcodeSource != null) {
                payload.put("rawData", barcodeSource.joinToString("") { "%02x".format(it) })
            }
            emitBarcode(payload.toString())
            // Unified interface event: normalized {data, format, rawData?(base64)}; source set automatically.
            val onScan = JSONObject().put("data", qrResult ?: "").put("format", status ?: "")
            if (barcodeSource != null) {
                onScan.put("rawData", android.util.Base64.encodeToString(barcodeSource, android.util.Base64.NO_WRAP))
            }
            emitEvent(EVENT_ON_SCAN, onScan.toString())
        }
    }

    // --- Lifecycle ---

    override fun isSupported(): Boolean = true

    override fun initialize(pluginContext: PluginContext) {
        val ctx = appContext ?: return

        ScannerServiceManager.acquire(ctx)

        val listener = object : ServiceConnectStatus {
            override fun onServiceConnected() {
                initScanner()
                emitServiceConnected("{}")
            }

            override fun onServiceDisconnected() {
                initialized = false
                emitServiceDisconnected("{}")
            }
        }
        connectionListener = listener
        ScannerServiceManager.addConnectionListener(listener)

        if (ScannerServiceManager.isConnected()) {
            initScanner()
        }
    }

    private fun initScanner() {
        val scanner = LittleFlashScanner.getInstance()
        scanner.init(object : InitStatusCallback {
            override fun onSuccess() {
                initialized = true
                scanner.setScanResultCallback(scanResultCallback)
                emitInitialized("{}")
            }

            override fun onFail(failCode: String?) {
                initialized = false
                emitInitFailed(JSONObject().put("message", failCode ?: "Unknown error").toString())
            }
        })
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        eventCallback = callback
    }

    override fun getCapabilities() = listOf("sunmi.scanner.external")

    override fun getDescriptor() = SunmiExternalScannerPluginHal.contract.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private val registry by lazy {
        val routes = SunmiExternalScannerPluginHal.routes.implement(
            dev.duma.android.hal.interfaces.barcodeScanner, SunmiExternalScannerPluginHal.aliases, emptySet()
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

    private suspend fun guarded(block: suspend () -> CommandResult): CommandResult = mutex.withLock {
        return@withLock try {
            block()
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    @HalImplements("barcodeScanner.trigger")
    @HalError("not_initialized", "UNAVAILABLE", "Scanner initialization has not completed.")
    @HalCommand("trigger", "Start barcode scan. Result delivered via barcode event.", output = TriggerOutput::class)
    @HalExample("Example", "{}", "{\"status\":\"scanning\"}")
    internal suspend fun handleTrigger(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            if (!initialized) return@guarded CommandResult.Failure("not_initialized", "Scanner not initialized yet")
            scanner.start()
            CommandResult.Success("""{"status":"scanning"}""")
        }

    @HalImplements("barcodeScanner.stop")
    @HalError("not_initialized", "UNAVAILABLE", "Scanner initialization has not completed.")
    @HalCommand("stop", "Stop active barcode scan.")
    @HalExample("Example", "{}")
    internal suspend fun handleStop(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            if (!initialized) return@guarded CommandResult.Failure("not_initialized", "Scanner not initialized yet")
            scanner.stop()
            CommandResult.Success()
        }

    @HalError("not_initialized", "UNAVAILABLE", "Scanner initialization has not completed.")
    @HalCommand("setParams", "Set scanner parameters as key-value pairs.", input = SetParamsInput::class)
    @HalExample("Example", "{\"ScanMode\":\"1\",\"DurationScanMode\":\"3\"}")
    internal suspend fun handleSetParams(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            val json = JSONObject(input.toString())
            if (!initialized) return@guarded CommandResult.Failure("not_initialized", "Scanner not initialized yet")
            val map = mutableMapOf<String, String>()
            json.keys().forEach { key -> map[key] = json.getString(key) }
            scanner.setParams(map)
            CommandResult.Success()
        }

    @HalCommand("getVersion", "Get the scanner SDK version string.", output = GetVersionOutput::class)
    @HalExample("Example", "{}", "{\"version\":\"1.0.0\"}")
    internal suspend fun handleGetVersion(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            CommandResult.Success(JSONObject().put("version", scanner.version() ?: "unknown").toString())
        }

    @HalCommand("getScanEngineVersion", "Request scan engine version (async, logged by SDK).")
    @HalExample("Example", "{}")
    internal suspend fun handleGetScanEngineVersion(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            scanner.getScanEngineVersion()
            CommandResult.Success()
        }

    @HalError("not_initialized", "UNAVAILABLE", "Scanner initialization has not completed.")
    @HalCommand("sendData", "Send raw hex-encoded data to the scanner module.", input = SendDataInput::class)
    @HalExample("Example", "{\"data\":\"1b31\"}")
    internal suspend fun handleSendData(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            val json = JSONObject(input.toString())
            if (!initialized) return@guarded CommandResult.Failure("not_initialized", "Scanner not initialized yet")
            val hex = json.getString("data")
            val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            scanner.sendData(bytes)
            CommandResult.Success()
        }

    @HalCommand("release", "Release scanner resources and unregister callbacks.")
    @HalExample("Example", "{}")
    internal suspend fun handleRelease(input: JsonObject): CommandResult =
        guarded {
            val scanner = LittleFlashScanner.getInstance()
            initialized = false
            scanner.unRegisterScanResultCallback()
            scanner.release()
            CommandResult.Success()
        }

    @HalCommand("isServiceConnected", "Check if the scanner service is connected.", output = IsServiceConnectedOutput::class)
    @HalExample("Example", "{}", "{\"connected\":true}")
    internal suspend fun handleIsServiceConnected(input: JsonObject): CommandResult =
        guarded {
            CommandResult.Success(JSONObject().put("connected", ScannerServiceManager.isConnected()).toString())
        }

    @HalEvent("barcode", "Fired when a barcode is successfully scanned.", payload = BarcodePayload::class)
    @HalEventExample("Example", "{\"data\":\"5901234123457\",\"format\":\"EAN13\",\"status\":\"SCAN_SUCCESS\",\"rawData\":\"35393031323334313233343537\"}")
    private fun emitBarcode(data: String) = emitEvent(EVENT_BARCODE, data)

    @HalEvent("initialized", "Fired when the external scanner is initialized successfully.", payload = InitializedPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitInitialized(data: String) = emitEvent(EVENT_INITIALIZED, data)

    @HalEvent("initFailed", "Fired when scanner initialization fails.", payload = InitFailedPayload::class)
    @HalEventExample("Example", "{\"message\":\"Device not found\"}")
    private fun emitInitFailed(data: String) = emitEvent(EVENT_INIT_FAILED, data)

    @HalEvent("serviceConnected", "Fired when the scanner service becomes available.", payload = ServiceConnectedPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitServiceConnected(data: String) = emitEvent(EVENT_SERVICE_CONNECTED, data)

    @HalEvent("serviceDisconnected", "Fired when the scanner service disconnects.", payload = ServiceDisconnectedPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitServiceDisconnected(data: String) = emitEvent(EVENT_SERVICE_DISCONNECTED, data)


    // --- Helpers ---

    private fun emitEvent(event: String, data: String) {
        eventCallback?.onEvent(event, data)
    }
}
