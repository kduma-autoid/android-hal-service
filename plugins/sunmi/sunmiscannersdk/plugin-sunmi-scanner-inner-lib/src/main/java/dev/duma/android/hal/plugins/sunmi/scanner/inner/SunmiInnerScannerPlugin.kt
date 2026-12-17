package dev.duma.android.hal.plugins.sunmi.scanner.inner

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import android.content.Context
import android.view.KeyEvent
import com.sunmi.scanner.entity.CodeEnable
import com.sunmi.scanner.entity.CodeSetting
import com.sunmi.scanner.entity.Entity
import com.sunmi.scanner.entity.Pair
import com.sunmi.scanner.entity.Result
import com.sunmi.scanner.entity.ServiceSetting
import com.sunmi.scanner.io.DataCallback
import com.sunmi.scanner.io.QueryCallback
import com.sunmi.scanner.sdk.InnerScanner
import com.sunmi.sdk.ServiceConnectStatus
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.sunmi.scanner.common.ScannerServiceManager
import dev.duma.android.hal.plugins.sunmi.scanner.common.compat.ScannerService
import dev.duma.android.hal.plugins.sunmi.scanner.common.compat.SunmiHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * HAL plugin wrapping the Sunmi InnerScanner SDK for built-in hardware barcode scanners.
 * Provides scan trigger, full configuration management, and query capabilities.
 *
 * Scan results are delivered as events; trigger/stop return immediately.
 * Configuration get/set methods use SunmiHelper to generate SDK commands.
 */
@HalPluginSpec("sunmi.scanner.inner", "Sunmi: Scanner (Built-in)", "Built-in barcode scanner of Sunmi devices, through the Sunmi InnerScanner SDK.", devices = ["sunmi"])
@HalProvider("barcodeScanner", 100, [])
class SunmiInnerScannerPlugin(
    private val appContext: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.scanner.inner"
    override val version = 1

    private var eventCallback: HalPluginEventCallback? = null
    private val mutex = Mutex()
    private var connectionListener: ServiceConnectStatus? = null
    private var broadcastReceiver: ScannerBroadcastReceiver? = null
    private var beeper: Beeper? = null
    private var pluginContext: PluginContext? = null

    companion object {
        private const val CALLBACK_KEY = "hal_inner_scanner"
        private const val QUERY_TIMEOUT_MS = 5000L

        private const val EVENT_BARCODE = "sunmi.scanner.inner.barcode"
        // Unified `scanner` interface event (emitted alongside the native barcode event).
        private const val EVENT_ON_SCAN = "barcodeScanner.onScan"
        private const val EVENT_SCAN_START = "sunmi.scanner.inner.scanStart"
        private const val EVENT_SCAN_STOP = "sunmi.scanner.inner.scanStop"
        private const val EVENT_SERVICE_CONNECTED = "sunmi.scanner.inner.serviceConnected"
        private const val EVENT_SERVICE_DISCONNECTED = "sunmi.scanner.inner.serviceDisconnected"

        /** Whether ScannerHead's model id names a scan head; `NONE` means the device has none. */
        internal fun hasScanHead(model: Int): Boolean = model != ScannerService.NONE
    }

    private val decodeCallback = object : DataCallback() {
        override fun onResult(data: String?, rawData: ByteArray?, format: String?) {
            val payload = JSONObject()
                .put("data", data ?: "")
                .put("format", format ?: "")
            if (rawData != null) {
                payload.put("rawData", android.util.Base64.encodeToString(rawData, android.util.Base64.NO_WRAP))
            }
            val payloadStr = payload.toString()
            emitBarcode(payloadStr)
            // Also emit the unified interface event; source is set to this pluginId automatically.
            emitEvent(EVENT_ON_SCAN, payloadStr)
        }
    }

    // --- Lifecycle ---

    /**
     * ScannerHead runs on Sunmi devices without a scan head too (D3 Mini, T2 Mini: model `NONE`). There the plugin is
     * unavailable, so it is not the default `barcodeScanner` and the camera scanner takes over.
     */
    private fun updateAvailability() {
        val model = try {
            InnerScanner.getInstance().getScannerModel()
        } catch (e: Exception) {
            return
        }
        pluginContext?.setPluginAvailable(hasScanHead(model))
    }

    override fun isSupported(): Boolean = true

    override fun initialize(pluginContext: PluginContext) {
        val ctx = appContext ?: return
        this.pluginContext = pluginContext

        beeper?.release()
        beeper = Beeper(ctx)

        ScannerServiceManager.acquire(ctx)

        val listener = object : ServiceConnectStatus {
            override fun onServiceConnected() {
                InnerScanner.getInstance().registerDecodeCallback(CALLBACK_KEY, decodeCallback)
                updateAvailability()
                emitServiceConnected("{}")
            }

            override fun onServiceDisconnected() {
                emitServiceDisconnected("{}")
            }
        }
        connectionListener = listener
        ScannerServiceManager.addConnectionListener(listener)

        broadcastReceiver = ScannerBroadcastReceiver(
            onScan = { _, _ -> /* barcode already handled by decodeCallback */ },
            onScanStart = { emitScanStart("{}") },
            onScanStop = { emitScanStop("{}") }
        ).also { it.register(ctx) }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        eventCallback = callback
    }

    override fun getCapabilities() = listOf("sunmi.scanner.inner")

    override fun getDescriptor() = SunmiInnerScannerPluginHal.contract.toPluginDescriptor(getCapabilities())

    private val registry by lazy {
        val routes = SunmiInnerScannerPluginHal.routes.implement(
            dev.duma.android.hal.interfaces.barcodeScanner, SunmiInnerScannerPluginHal.aliases, emptySet()
        )
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = false,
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
    @HalCommand("trigger", "Start barcode scan. Result delivered via barcode event.", output = TriggerOutput::class)
    @HalExample("Example", "{}", "{\"status\":\"scanning\"}")
    internal suspend fun handleTrigger(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            scanner.scan(); CommandResult.Success("""{"status":"scanning"}""")
        }

    @HalImplements("barcodeScanner.stop")
    @HalCommand("stop", "Stop active barcode scan.")
    @HalExample("Example", "{}")
    internal suspend fun handleStop(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            scanner.stop(); CommandResult.Success()
        }

    @HalCommand("sendCommand", "Send a raw configuration command to the scanner service.", input = SendCommandInput::class)
    @HalExample("Example", "{\"command\":\"{\\\"EXTRA_SCAN_POWER\\\":1}\"}")
    internal suspend fun handleSendCommand(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(json.getString("command")); CommandResult.Success()
        }

    @HalCommand("sendQuery", "Query scanner configuration. Returns typed response.", input = SendQueryInput::class, output = SendQueryOutput::class)
    @HalExample("Example", "{\"query\":\"sunmi001000\"}", "{\"type\":\"ServiceSetting\",\"data\":{}}")
    internal suspend fun handleSendQuery(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            querySetting(scanner, json.getString("query"))
        }

    @HalCommand("sendKeyEvent", "Simulate a hardware key event on the scanner.", input = SendKeyEventInput::class)
    @HalExample("Example", "{\"action\":0,\"keyCode\":0}")
    internal suspend fun handleSendKeyEvent(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendKeyEvent(KeyEvent(json.optInt("action", KeyEvent.ACTION_DOWN), json.optInt("keyCode", KeyEvent.KEYCODE_UNKNOWN)))
            CommandResult.Success()
        }

    @HalCommand("clearConfig", "Reset scanner configuration to defaults.")
    @HalExample("Example", "{}")
    internal suspend fun handleClearConfig(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            scanner.clearConfig(); CommandResult.Success()
        }

    @HalCommand("isServiceConnected", "Check if the scanner service is connected.", output = IsServiceConnectedOutput::class)
    @HalExample("Example", "{}", "{\"connected\":true}")
    internal suspend fun handleIsServiceConnected(input: JsonObject): CommandResult =
        guarded {
            CommandResult.Success(JSONObject().put("connected", ScannerServiceManager.isConnected()).toString())
        }

    @HalCommand("getScannerModel", "Get scanner model identifier and name.", output = GetScannerModelOutput::class)
    @HalExample("Example", "{}", "{\"id\":101,\"name\":\"SUPER_N1365_Y1825\"}")
    internal suspend fun handleGetScannerModel(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val id = scanner.getScannerModel()
            CommandResult.Success(JSONObject().put("id", id).put("name", ScannerService.scannerIdToName(id)).toString())
        }

    @HalCommand("setScannerModel", "Set the active scanner model identifier.", input = SetScannerModelInput::class)
    @HalExample("Example", "{\"model\":100}")
    internal suspend fun handleSetScannerModel(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.setScannerModel(json.getInt("model"))
            updateAvailability()
            CommandResult.Success()
        }

    @HalCommand("getOutputType", "Get output mode and related options.", output = GetOutputTypeOutput::class)
    @HalExample("Example", "{}", "{\"mode\":2,\"interval\":0,\"tab\":false,\"enter\":true,\"space\":false}")
    internal suspend fun handleGetOutputType(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(
                                    JSONObject()
                                        .put("mode", ss.mOutType)
                                        .put("interval", ss.mOutCharInterval)
                                        .put("tab", ss.mOutAutoAdd?.getOrNull(0)?.let { it == 1 })
                                        .put("enter", ss.mOutAutoAdd?.getOrNull(1)?.let { it == 1 })
                                        .put("asEvent", ss.mOutAutoAdd?.getOrNull(2)?.let { it == 1 })
                                        .put("space", ss.mOutAutoAdd?.getOrNull(3)?.let { it == 1 })
                                        .toString()
                                )
                            }
        }

    @HalCommand("setOutputType", "Set output mode and options.", input = SetOutputTypeInput::class)
    @HalExample("Example", "{\"mode\":2,\"enter\":true,\"tab\":false}")
    internal suspend fun handleSetOutputType(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setOutType(json.getInt("mode")))
            val tab = if (json.has("tab")) (if (json.getBoolean("tab")) 1 else 0) else -1
            val enter = if (json.has("enter")) (if (json.getBoolean("enter")) 1 else 0) else -1
            val asEvent = if (json.has("asEvent")) (if (json.getBoolean("asEvent")) 1 else 0) else -1
            val space = if (json.has("space")) (if (json.getBoolean("space")) 1 else 0) else -1
            scanner.sendCommand(SunmiHelper.setOutAutoAdd(intArrayOf(tab, enter, asEvent, space)))
            if (json.has("interval")) scanner.sendCommand(SunmiHelper.setOutCharInterval(json.getInt("interval")))
            CommandResult.Success()
        }

    @HalCommand("getOutputEncodingCode", "Get output character encoding.", output = GetOutputEncodingCodeOutput::class)
    @HalExample("Example", "{}", "{\"encoding\":0}")
    internal suspend fun handleGetOutputEncodingCode(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("encoding", ss.mOutCodeCharSet).toString())
                            }
        }

    @HalCommand("setOutputEncodingCode", "Set output character encoding.", input = SetOutputEncodingCodeInput::class)
    @HalExample("Example", "{\"encoding\":0}")
    internal suspend fun handleSetOutputEncodingCode(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setOutCode(json.getInt("encoding")))
            CommandResult.Success()
        }

    @HalCommand("getScanResultCodeID", "Get scan result code ID variant.", output = GetScanResultCodeIDOutput::class)
    @HalExample("Example", "{}", "{\"type\":0}")
    internal suspend fun handleGetScanResultCodeID(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("type", ss.mOutCodeID).toString())
                            }
        }

    @HalCommand("setScanResultCodeID", "Set scan result code ID variant.", input = SetScanResultCodeIDInput::class)
    @HalExample("Example", "{\"type\":1}")
    internal suspend fun handleSetScanResultCodeID(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setSetOutCodeID(json.getInt("type")))
            CommandResult.Success()
        }

    @HalCommand("isOutputBroadcastEnabled", "Check if output broadcast is enabled.", output = IsOutputBroadcastEnabledOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsOutputBroadcastEnabled(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mOutBroadcast == 1).toString())
                            }
        }

    @HalCommand("setOutputBroadcastEnabled", "Enable or disable output broadcast.", input = SetOutputBroadcastEnabledInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetOutputBroadcastEnabled(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setOutBroadcast(if (json.getBoolean("enabled")) 1 else 0))
            CommandResult.Success()
        }

    @HalCommand("getBroadcastConfiguration", "Get broadcast action and key configuration.", output = GetBroadcastConfigurationOutput::class)
    @HalExample("Example", "{}", "{\"action\":\"com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED\",\"dataKey\":\"data\",\"byteKey\":\"source_byte\"}")
    internal suspend fun handleGetBroadcastConfiguration(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(
                                    JSONObject()
                                        .put("action", ss.mBroadcastAction)
                                        .put("dataKey", ss.mDataKey)
                                        .put("byteKey", ss.mByteKey)
                                        .put("startAction", ss.mStartDecodeAction)
                                        .put("endAction", ss.mEndDecodeAction)
                                        .toString()
                                )
                            }
        }

    @HalCommand("setBroadcastConfiguration", "Set broadcast action and key configuration.", input = SetBroadcastConfigurationInput::class)
    @HalExample("Example", "{\"action\":\"com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED\",\"dataKey\":\"data\"}")
    internal suspend fun handleSetBroadcastConfiguration(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            if (json.has("action")) scanner.sendCommand(SunmiHelper.setOutBroadcastAction(json.getString("action")))
            if (json.has("dataKey")) scanner.sendCommand(SunmiHelper.setOutBroadcastDataKey(json.getString("dataKey")))
            if (json.has("byteKey")) scanner.sendCommand(SunmiHelper.setOutBroadcastByteKey(json.getString("byteKey")))
            if (json.has("startAction")) scanner.sendCommand(SunmiHelper.setStartDecodeBroadcastAction(json.getString("startAction").ifEmpty { " " }))
            if (json.has("endAction")) scanner.sendCommand(SunmiHelper.setEndDecodeBroadcastAction(json.getString("endAction").ifEmpty { " " }))
            CommandResult.Success()
        }

    @HalCommand("getTriggerMethod", "Get trigger mode, timeout, and sleep interval.", output = GetTriggerMethodOutput::class)
    @HalExample("Example", "{}", "{\"mode\":0,\"timeout\":5000,\"sleep\":500}")
    internal suspend fun handleGetTriggerMethod(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(
                                    JSONObject()
                                        .put("mode", ss.mTriggerMethod)
                                        .put("timeout", ss.mTriggerTimeOut)
                                        .put("sleep", ss.mContinuousTime)
                                        .toString()
                                )
                            }
        }

    @HalCommand("setTriggerMethod", "Set trigger mode, timeout, and sleep interval.", input = SetTriggerMethodInput::class)
    @HalExample("Example", "{\"mode\":0,\"timeout\":5000}")
    internal suspend fun handleSetTriggerMethod(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            val mode = json.getInt("mode")
            scanner.sendCommand(SunmiHelper.setTriggerMethod(mode))
            scanner.sendCommand(SunmiHelper.setScanTriggerModel(mode))
            if (json.has("timeout")) {
                val timeout = json.getInt("timeout")
                scanner.sendCommand(SunmiHelper.setScanTriggerTimeOut(timeout))
                scanner.sendCommand(SunmiHelper.setTriggerOverTime(if (mode == 2) timeout else 5000))
            }
            if (json.has("sleep")) scanner.sendCommand(SunmiHelper.setTriggerContinuousTime(json.getInt("sleep")))
            CommandResult.Success()
        }

    @HalCommand("setTrigger", "Enable or disable the physical trigger button.", input = SetTriggerInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetTrigger(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            val enabled = json.optBoolean("enabled", true)
            appContext?.sendBroadcast(android.content.Intent("com.sunmi.scanner.ACTION_TRIGGER_CONTROL").putExtra("enable", enabled))
            CommandResult.Success()
        }

    @HalCommand("isBeep", "Check if beep on scan is enabled.", output = IsBeepOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsBeep(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mTips?.getOrNull(0)?.let { it == 1 } ?: true).toString())
                            }
        }

    @HalCommand("setBeep", "Enable or disable beep on scan.", input = SetBeepInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetBeep(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            queryServiceSettingDirect { ss ->
                val vibrate = ss.mTips?.getOrNull(1) ?: 1
                scanner.sendCommand(SunmiHelper.setTips(intArrayOf(if (json.getBoolean("enabled")) 1 else 0, vibrate)))
            }
            CommandResult.Success()
        }

    @HalCommand("isVibrate", "Check if vibration on scan is enabled.", output = IsVibrateOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsVibrate(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mTips?.getOrNull(1)?.let { it == 1 } ?: true).toString())
                            }
        }

    @HalCommand("setVibrate", "Enable or disable vibration on scan.", input = SetVibrateInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetVibrate(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            queryServiceSettingDirect { ss ->
                val beepVal = ss.mTips?.getOrNull(0) ?: 1
                scanner.sendCommand(SunmiHelper.setTips(intArrayOf(beepVal, if (json.getBoolean("enabled")) 1 else 0)))
            }
            CommandResult.Success()
        }

    @HalCommand("beep", "Play a beep sound.")
    @HalExample("Example", "{}")
    internal suspend fun handleBeep(input: JsonObject): CommandResult =
        guarded {
            beeper?.beep(); CommandResult.Success()
        }

    @HalCommand("vibrate", "Trigger a short vibration.")
    @HalExample("Example", "{}")
    internal suspend fun handleVibrate(input: JsonObject): CommandResult =
        guarded {
            beeper?.vibrate(); CommandResult.Success()
        }

    @HalCommand("isFlash", "Check if illumination flash is enabled.", output = IsFlashOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":true}")
    internal suspend fun handleIsFlash(input: JsonObject): CommandResult =
        guarded {
            queryResultSetting(SunmiHelper.SET_FLASH_CONTROL) { value ->
                                CommandResult.Success(JSONObject().put("enabled", value == "1" || value == "true").toString())
                            }
        }

    @HalCommand("setFlash", "Enable or disable illumination flash.", input = SetFlashInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetFlash(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setFlashControl(if (json.getBoolean("enabled")) 1 else 0))
            CommandResult.Success()
        }

    @HalCommand("getCenterFlagScan", "Get center decoding mode (0=disabled, 1=centerOnly, 2=centerFirst).", output = GetCenterFlagScanOutput::class)
    @HalExample("Example", "{}", "{\"mode\":0}")
    internal suspend fun handleGetCenterFlagScan(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("mode", ss.mCenterFlagScan).toString())
                            }
        }

    @HalCommand("setCenterFlagScan", "Set center decoding mode.", input = SetCenterFlagScanInput::class)
    @HalExample("Example", "{\"mode\":1}")
    internal suspend fun handleSetCenterFlagScan(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setCenterFlagScan(json.getInt("mode")))
            CommandResult.Success()
        }

    @HalCommand("getScene", "Get active specific scene optimization.", output = GetSceneOutput::class)
    @HalExample("Example", "{}", "{\"scene\":0}")
    internal suspend fun handleGetScene(input: JsonObject): CommandResult =
        guarded {
            queryResultSetting(SunmiHelper.SET_SCAN_SPECIFIC_SCENE) { value ->
                                CommandResult.Success(JSONObject().put("scene", try { value.toInt() } catch (_: Exception) { 0 }).toString())
                            }
        }

    @HalCommand("setScene", "Set specific scene optimization.", input = SetSceneInput::class)
    @HalExample("Example", "{\"scene\":1}")
    internal suspend fun handleSetScene(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setSetScanSpecificScene(json.getInt("scene")))
            CommandResult.Success()
        }

    @HalCommand("switchSpecialScene", "Switch scanner to a special scene mode via SDK.", input = SwitchSpecialSceneInput::class)
    @HalExample("Example", "{\"scene\":1}")
    internal suspend fun handleSwitchSpecialScene(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.switchSpecialScene(json.getInt("scene"))
            CommandResult.Success()
        }

    @HalCommand("isVirtualFloatingScanButton", "Check if the virtual floating scan button is visible.", output = IsVirtualFloatingScanButtonOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":false}")
    internal suspend fun handleIsVirtualFloatingScanButton(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mTrigger?.getOrNull(0)?.let { it == 1 } ?: false).toString())
                            }
        }

    @HalCommand("setVirtualFloatingScanButton", "Show or hide the virtual floating scan button.", input = SetVirtualFloatingScanButtonInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetVirtualFloatingScanButton(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setScanTrigger(intArrayOf(if (json.getBoolean("enabled")) 1 else 0)))
            CommandResult.Success()
        }

    @HalCommand("getPrefix", "Get the current scan result prefix.", output = GetPrefixOutput::class)
    @HalExample("Example", "{}", "{\"content\":\"PRE-\"}")
    internal suspend fun handleGetPrefix(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(
                                    JSONObject()
                                        .put("content", if (ss.mPrefix == 1) ss.mPrefixContext else JSONObject.NULL)
                                        .toString()
                                )
                            }
        }

    @HalCommand("setPrefix", "Set or clear the scan result prefix.", input = SetPrefixInput::class)
    @HalExample("Example", "{\"content\":\"PRE-\"}")
    internal suspend fun handleSetPrefix(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            val content = json.optString("content", "").ifEmpty { null }
            scanner.sendCommand(SunmiHelper.setPrefix(if (content != null) 1 else 0))
            scanner.sendCommand(SunmiHelper.setPrefixContext(content ?: ScannerService.FIX_NULL))
            CommandResult.Success()
        }

    @HalCommand("getSuffix", "Get the current scan result suffix.", output = GetSuffixOutput::class)
    @HalExample("Example", "{}", "{\"content\":\"-SUF\"}")
    internal suspend fun handleGetSuffix(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(
                                    JSONObject()
                                        .put("content", if (ss.mSuffix == 1) ss.mSuffixContext else JSONObject.NULL)
                                        .toString()
                                )
                            }
        }

    @HalCommand("setSuffix", "Set or clear the scan result suffix.", input = SetSuffixInput::class)
    @HalExample("Example", "{\"content\":\"-SUF\"}")
    internal suspend fun handleSetSuffix(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            val content = json.optString("content", "").ifEmpty { null }
            scanner.sendCommand(SunmiHelper.setSuffix(if (content != null) 1 else 0))
            scanner.sendCommand(SunmiHelper.setSuffixContext(content ?: ScannerService.FIX_NULL))
            CommandResult.Success()
        }

    @HalCommand("getPrefixCharactersRemoved", "Get number of prefix characters removed from scan result.", output = GetPrefixCharactersRemovedOutput::class)
    @HalExample("Example", "{}", "{\"length\":0}")
    internal suspend fun handleGetPrefixCharactersRemoved(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("length", ss.mPrefixCount).toString())
                            }
        }

    @HalCommand("setPrefixCharactersRemoved", "Set number of prefix characters to remove (0-20).", input = SetPrefixCharactersRemovedInput::class)
    @HalExample("Example", "{\"length\":2}")
    internal suspend fun handleSetPrefixCharactersRemoved(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setPrefixCount(json.getInt("length")))
            CommandResult.Success()
        }

    @HalCommand("getSuffixCharactersRemoved", "Get number of suffix characters removed from scan result.", output = GetSuffixCharactersRemovedOutput::class)
    @HalExample("Example", "{}", "{\"length\":0}")
    internal suspend fun handleGetSuffixCharactersRemoved(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("length", ss.mSuffixCount).toString())
                            }
        }

    @HalCommand("setSuffixCharactersRemoved", "Set number of suffix characters to remove (0-20).", input = SetSuffixCharactersRemovedInput::class)
    @HalExample("Example", "{\"length\":2}")
    internal suspend fun handleSetSuffixCharactersRemoved(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setSuffixCount(json.getInt("length")))
            CommandResult.Success()
        }

    @HalCommand("isRemoveGroupSeparator", "Check if group separator removal is enabled.", output = IsRemoveGroupSeparatorOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":false}")
    internal suspend fun handleIsRemoveGroupSeparator(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mRemoveGroupChar == 1).toString())
                            }
        }

    @HalCommand("setRemoveGroupSeparator", "Enable or disable group separator removal.", input = SetRemoveGroupSeparatorInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetRemoveGroupSeparator(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setRemoveGroupChar(if (json.getBoolean("enabled")) 1 else 0))
            CommandResult.Success()
        }

    @HalCommand("isAdvancedFormatEnabled", "Check if advanced formatting is enabled.", output = IsAdvancedFormatEnabledOutput::class)
    @HalExample("Example", "{}", "{\"enabled\":false}")
    internal suspend fun handleIsAdvancedFormatEnabled(input: JsonObject): CommandResult =
        guarded {
            queryServiceSetting { ss ->
                                CommandResult.Success(JSONObject().put("enabled", ss.mAdvancedFormat == 1).toString())
                            }
        }

    @HalCommand("setAdvancedFormatEnabled", "Enable or disable advanced formatting.", input = SetAdvancedFormatEnabledInput::class)
    @HalExample("Example", "{\"enabled\":true}")
    internal suspend fun handleSetAdvancedFormatEnabled(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setAdvancedFormat(if (json.getBoolean("enabled")) 1 else 0))
            CommandResult.Success()
        }

    @HalCommand("getAdvancedFormats", "Get all advanced format search/replace pairs.", output = GetAdvancedFormatsOutput::class)
    @HalExample("Example", "{}", "{\"formats\":{\"search1\":\"replace1\"}}")
    internal suspend fun handleGetAdvancedFormats(input: JsonObject): CommandResult =
        guarded {
            queryAdvancedFormats()
        }

    @HalCommand("setAdvancedFormats", "Replace all advanced format pairs.", input = SetAdvancedFormatsInput::class)
    @HalExample("Example", "{\"formats\":{\"old\":\"new\"}}")
    internal suspend fun handleSetAdvancedFormats(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setAdvancedFormatClear(1))
            val formats = json.getJSONObject("formats")
            formats.keys().forEach { key ->
                scanner.sendCommand(SunmiHelper.setAdvancedFormatAdd(arrayOf(key, formats.getString(key))))
            }
            CommandResult.Success()
        }

    @HalCommand("addAdvancedFormat", "Add an advanced format search/replace pair.", input = AddAdvancedFormatInput::class)
    @HalExample("Example", "{\"search\":\"old\",\"replacement\":\"new\"}")
    internal suspend fun handleAddAdvancedFormat(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setAdvancedFormatAdd(arrayOf(json.getString("search"), json.getString("replacement"))))
            CommandResult.Success()
        }

    @HalCommand("removeAdvancedFormat", "Remove an advanced format pair by search key.", input = RemoveAdvancedFormatInput::class)
    @HalExample("Example", "{\"search\":\"old\"}")
    internal suspend fun handleRemoveAdvancedFormat(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            scanner.sendCommand(SunmiHelper.setAdvancedFormatRemove(json.getString("search")))
            CommandResult.Success()
        }

    @HalCommand("clearAdvancedFormats", "Remove all advanced format pairs.")
    @HalExample("Example", "{}")
    internal suspend fun handleClearAdvancedFormats(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            scanner.sendCommand(SunmiHelper.setAdvancedFormatClear(1))
            CommandResult.Success()
        }

    @HalCommand("getBarcodesList", "Get all barcode symbologies with enabled/disabled status.", output = GetBarcodesListOutput::class)
    @HalExample("Example", "{}", "{\"barcodes\":[{\"name\":\"QR Code\",\"enabled\":true}]}")
    internal suspend fun handleGetBarcodesList(input: JsonObject): CommandResult =
        guarded {
            queryBarcodesList()
        }

    @HalCommand("getBarcode", "Get enabled/disabled status of a specific barcode type.", input = GetBarcodeInput::class, output = GetBarcodeOutput::class)
    @HalExample("Example", "{\"name\":\"QR Code\"}", "{\"name\":\"QR Code\",\"enabled\":true}")
    internal suspend fun handleGetBarcode(input: JsonObject): CommandResult =
        guarded {
            val json = JSONObject(input.toString())
            queryBarcode(json.getString("name"))
        }

    @HalCommand("setBarcode", "Enable or disable a specific barcode type.", input = SetBarcodeInput::class)
    @HalExample("Example", "{\"name\":\"QR Code\",\"enabled\":true}")
    internal suspend fun handleSetBarcode(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            val cmd = SunmiHelper.setCodeEnable(json.getString("name"), json.getBoolean("enabled"))
            if (cmd.isNullOrEmpty()) CommandResult.badRequest("Unknown barcode type: ${json.getString("name")}")
            else { scanner.sendCommand(cmd); CommandResult.Success() }
        }

    @HalCommand("getBarcodeConfig", "Get detailed configuration for a barcode symbology.", input = GetBarcodeConfigInput::class, output = GetBarcodeConfigOutput::class)
    @HalExample("Example", "{\"name\":\"Code 128\"}", "{\"name\":\"Code 128\",\"minLen\":0,\"maxLen\":255}")
    internal suspend fun handleGetBarcodeConfig(input: JsonObject): CommandResult =
        guarded {
            val json = JSONObject(input.toString())
            queryBarcodeConfig(json.getString("name"))
        }

    @HalCommand("setBarcodeConfig", "Set configuration fields for a barcode symbology.", input = SetBarcodeConfigInput::class)
    @HalExample("Example", "{\"name\":\"Code 128\",\"minLen\":4,\"maxLen\":40}")
    internal suspend fun handleSetBarcodeConfig(input: JsonObject): CommandResult =
        guarded {
            val scanner = InnerScanner.getInstance()
            val json = JSONObject(input.toString())
            setBarcodeConfig(scanner, json)
        }

    @HalEvent("barcode", "Fired when a barcode is successfully scanned.", payload = BarcodePayload::class)
    @HalEventExample("Example", "{\"data\":\"5901234123457\",\"format\":\"EAN13\"}")
    private fun emitBarcode(data: String) = emitEvent(EVENT_BARCODE, data)

    @HalEvent("scanStart", "Fired when scanning starts.", payload = ScanStartPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitScanStart(data: String) = emitEvent(EVENT_SCAN_START, data)

    @HalEvent("scanStop", "Fired when scanning stops.", payload = ScanStopPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitScanStop(data: String) = emitEvent(EVENT_SCAN_STOP, data)

    @HalEvent("serviceConnected", "Fired when the scanner service becomes available.", payload = ServiceConnectedPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitServiceConnected(data: String) = emitEvent(EVENT_SERVICE_CONNECTED, data)

    @HalEvent("serviceDisconnected", "Fired when the scanner service disconnects.", payload = ServiceDisconnectedPayload::class)
    @HalEventExample("Example", "{}")
    private fun emitServiceDisconnected(data: String) = emitEvent(EVENT_SERVICE_DISCONNECTED, data)


    // --- Query helpers ---

    private suspend fun querySetting(scanner: InnerScanner, query: String): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        scanner.sendQuery(query, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                deferred.complete(serializeEntity(entity))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryServiceSetting(transform: (ServiceSetting) -> CommandResult): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(SunmiHelper.QUERY_ALL_SETTING_INFO, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                if (bean is ServiceSetting) deferred.complete(transform(bean))
                else deferred.complete(CommandResult.internalError("Expected ServiceSetting"))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryServiceSettingDirect(action: (ServiceSetting) -> Unit) {
        val deferred = CompletableDeferred<ServiceSetting?>()
        InnerScanner.getInstance().sendQuery(SunmiHelper.QUERY_ALL_SETTING_INFO, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                deferred.complete(entity?.bean as? ServiceSetting)
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(null)
            }
        })
        withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }?.let(action)
    }

    private suspend fun queryResultSetting(queryString: String, transform: (String) -> CommandResult): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(queryString, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                if (bean is Result) {
                    val raw = bean.result ?: ""
                    val value = raw.substringAfterLast("=", raw)
                    deferred.complete(transform(value))
                } else deferred.complete(CommandResult.internalError("Expected Result"))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryAdvancedFormats(): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(SunmiHelper.QUERY_ADVANCED_FORMAT, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                val formats = JSONObject()
                if (bean is java.util.ArrayList<*>) {
                    for (item in bean) {
                        if (item is Pair) formats.put(item.first ?: "", item.second ?: "")
                    }
                }
                deferred.complete(CommandResult.Success(JSONObject().put("formats", formats).toString()))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryBarcodesList(): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(SunmiHelper.QUERY_ALL_ENABLE_CODE, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                if (bean is CodeEnable) {
                    val barcodes = JSONArray()
                    bean.codes?.forEachIndexed { i, code ->
                        barcodes.put(JSONObject().put("name", code).put("enabled", bean.enable?.getOrNull(i) ?: false))
                    }
                    deferred.complete(CommandResult.Success(JSONObject().put("barcodes", barcodes).toString()))
                } else deferred.complete(CommandResult.internalError("Expected CodeEnable"))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryBarcode(name: String): CommandResult {
        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(SunmiHelper.QUERY_ALL_ENABLE_CODE, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                if (bean is CodeEnable) {
                    val idx = bean.codes?.indexOf(name) ?: -1
                    if (idx >= 0) {
                        deferred.complete(CommandResult.Success(JSONObject().put("name", name).put("enabled", bean.enable?.getOrNull(idx) ?: false).toString()))
                    } else deferred.complete(CommandResult.badRequest("Barcode type not found: $name"))
                } else deferred.complete(CommandResult.internalError("Expected CodeEnable"))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun queryBarcodeConfig(name: String): CommandResult {
        val queryCmd = SunmiHelper.queryCodeSetting(name)
        if (queryCmd.isNullOrEmpty()) return CommandResult.badRequest("Unknown barcode type: $name")

        val deferred = CompletableDeferred<CommandResult>()
        InnerScanner.getInstance().sendQuery(queryCmd, object : QueryCallback() {
            override fun onSuccess(entity: Entity<*>?) {
                val bean = entity?.bean
                if (bean is CodeSetting) {
                    deferred.complete(CommandResult.Success(JSONObject().put("name", name)
                        .put("minLen", bean.minLen).put("maxLen", bean.maxLen)
                        .put("checkCharType", bean.checkCharType).put("checkCharMode", bean.checkCharMode)
                        .put("isStartEndType", bean.isStartEndType).put("startEndFormat", bean.startEndFormat)
                        .put("isExtendCode1", bean.isExtendCode1).put("isExtendCode2", bean.isExtendCode2)
                        .put("isSystemCharZero", bean.isSystemCharZero).put("isExtendToCode", bean.isExtendToCode)
                        .put("doubleCode", bean.doubleCode).put("isMicroCode", bean.isMicroCode)
                        .put("inverseCode", bean.inverseCode).put("formatCode", bean.formatCode)
                        .toString()))
                } else deferred.complete(CommandResult.internalError("Expected CodeSetting"))
            }
            override fun onFiled(errorCode: Int) {
                deferred.complete(CommandResult.internalError("Query failed with code $errorCode"))
            }
        })
        return withTimeout(QUERY_TIMEOUT_MS) { deferred.await() }
    }

    private fun setBarcodeConfig(scanner: InnerScanner, json: JSONObject): CommandResult {
        val name = json.getString("name")
        if (json.has("minLen") || json.has("maxLen")) {
            val minLen = json.optInt("minLen", 0)
            val maxLen = json.optInt("maxLen", 255)
            scanner.sendCommand(SunmiHelper.setCodeReadRange(name, intArrayOf(minLen, maxLen)))
        }
        if (json.has("checkCharType")) scanner.sendCommand(SunmiHelper.setCodeCheckCharType(name, json.getInt("checkCharType")))
        if (json.has("checkCharMode")) scanner.sendCommand(SunmiHelper.setCodeCheckMode(name, json.getInt("checkCharMode")))
        if (json.has("isStartEndType")) scanner.sendCommand(SunmiHelper.setCodeStartEndType(name, json.getBoolean("isStartEndType")))
        if (json.has("startEndFormat")) scanner.sendCommand(SunmiHelper.setCodeStartEndFormat(name, json.getInt("startEndFormat")))
        if (json.has("isExtendCode1")) scanner.sendCommand(SunmiHelper.setCodeExtendRead1(name, json.getBoolean("isExtendCode1")))
        if (json.has("isExtendCode2")) scanner.sendCommand(SunmiHelper.setCodeExtendRead2(name, json.getBoolean("isExtendCode2")))
        if (json.has("isSystemCharZero")) scanner.sendCommand(SunmiHelper.setCodeSystemCharZero(name, json.getBoolean("isSystemCharZero")))
        if (json.has("isExtendToCode")) scanner.sendCommand(SunmiHelper.setCodeExtendToCode(name, json.getBoolean("isExtendToCode")))
        if (json.has("doubleCode")) scanner.sendCommand(SunmiHelper.setCodeReadDouble(name, json.getInt("doubleCode")))
        if (json.has("isMicroCode")) scanner.sendCommand(SunmiHelper.setCodeReadMicro(name, json.getBoolean("isMicroCode")))
        if (json.has("inverseCode")) scanner.sendCommand(SunmiHelper.setCodeReadInverse(name, json.getInt("inverseCode")))
        if (json.has("formatCode")) scanner.sendCommand(SunmiHelper.setCodeFormatMode(name, json.getInt("formatCode")))
        return CommandResult.Success()
    }

    // --- Entity serialization ---

    private fun serializeEntity(entity: Entity<*>?): CommandResult {
        if (entity == null) return CommandResult.internalError("No data returned")
        val bean = entity.bean ?: return CommandResult.internalError("No data in entity")
        val result = JSONObject()

        when (bean) {
            is ServiceSetting -> {
                val data = JSONObject()
                data.put("outCodeCharSet", bean.mOutCodeCharSet)
                data.put("outBroadcast", bean.mOutBroadcast)
                data.put("outType", bean.mOutType)
                data.put("outCharInterval", bean.mOutCharInterval)
                data.put("prefix", bean.mPrefix)
                data.put("suffix", bean.mSuffix)
                data.put("prefixContext", bean.mPrefixContext)
                data.put("suffixContext", bean.mSuffixContext)
                data.put("advancedFormat", bean.mAdvancedFormat)
                data.put("triggerMethod", bean.mTriggerMethod)
                data.put("triggerTimeOut", bean.mTriggerTimeOut)
                data.put("continuousTime", bean.mContinuousTime)
                data.put("outCodeID", bean.mOutCodeID)
                data.put("centerFlagScan", bean.mCenterFlagScan)
                data.put("broadcastAction", bean.mBroadcastAction)
                data.put("dataKey", bean.mDataKey)
                data.put("byteKey", bean.mByteKey)
                data.put("startDecodeAction", bean.mStartDecodeAction)
                data.put("endDecodeAction", bean.mEndDecodeAction)
                data.put("prefixCount", bean.mPrefixCount)
                data.put("suffixCount", bean.mSuffixCount)
                data.put("removeGroupChar", bean.mRemoveGroupChar)
                result.put("type", "ServiceSetting").put("data", data)
            }
            is CodeEnable -> {
                val data = JSONObject()
                val codes = JSONArray(); val enables = JSONArray()
                bean.codes?.forEachIndexed { i, code -> codes.put(code); enables.put(bean.enable?.getOrNull(i) ?: false) }
                data.put("codes", codes).put("enable", enables)
                result.put("type", "CodeEnable").put("data", data)
            }
            is CodeSetting -> {
                val data = JSONObject()
                data.put("minLen", bean.minLen).put("maxLen", bean.maxLen)
                data.put("checkCharType", bean.checkCharType).put("isStartEndType", bean.isStartEndType)
                data.put("startEndFormat", bean.startEndFormat).put("isExtendCode1", bean.isExtendCode1)
                data.put("isExtendCode2", bean.isExtendCode2).put("isSystemCharZero", bean.isSystemCharZero)
                data.put("isExtendToCode", bean.isExtendToCode).put("checkCharMode", bean.checkCharMode)
                data.put("doubleCode", bean.doubleCode).put("isMicroCode", bean.isMicroCode)
                data.put("inverseCode", bean.inverseCode).put("formatCode", bean.formatCode)
                result.put("type", "CodeSetting").put("data", data)
            }
            is Result -> result.put("type", "Result").put("data", bean.result)
            is Pair -> result.put("type", "Pair").put("data", JSONObject().put("first", bean.first).put("second", bean.second))
            is java.util.ArrayList<*> -> {
                val arr = JSONArray()
                for (item in bean) { if (item is Pair) arr.put(JSONObject().put("first", item.first).put("second", item.second)) }
                result.put("type", "PairList").put("data", arr)
            }
            else -> result.put("type", bean.javaClass.simpleName).put("data", bean.toString())
        }
        return CommandResult.Success(result.toString())
    }

    // --- Helpers ---

    private fun emitEvent(event: String, data: String) {
        eventCallback?.onEvent(event, data)
    }

    // --- Descriptor builders ---
}
