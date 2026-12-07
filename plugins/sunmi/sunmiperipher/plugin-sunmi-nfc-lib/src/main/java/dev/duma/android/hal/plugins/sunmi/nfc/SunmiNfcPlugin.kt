package dev.duma.android.hal.plugins.sunmi.nfc

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import com.sunmi.nfc.INfcListener
import com.sunmi.nfc.Nfc
import com.sunmi.peripheralsdk.NfcManager
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * HAL plugin wrapping the Sunmi NfcManager/NfcManager SDK.
 * Controls NFC modules (under-screen + external) on SUNMI FLEX 3.
 *
 * Emits event: sunmi.nfc.modulesChanged — when available NFC modules list changes.
 * The last list is cached, so `sunmi.nfc.getModules` answers without waiting for a change.
 *
 * @param context Android Context needed to bind NfcManager service.
 *                Pass null only when constructing without a device (e.g. reflection-based
 *                registration via tryRegisterPlugin); the plugin will be non-functional
 *                until a Context is available.
 */
class SunmiNfcPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.nfc"
    override val version = 1

    private var callback: HalPluginEventCallback? = null
    private var pluginContext: PluginContext? = null
    private val mutex = Mutex()

    /** Last list from the SDK listener, which delivers it right after registration and on every change. */
    @Volatile
    private var lastModulesJson: String? = null

    private val nfcListener = object : INfcListener.Stub() {
        override fun onNfcListChanged(nfcList: MutableList<Nfc>?) {
            val json = buildNfcListJson(nfcList)
            lastModulesJson = json
            callback?.onEvent("sunmi.nfc.modulesChanged", json)
        }
    }

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent("com.sunmi.nfc.ctrl").setPackage("com.sunmi.peripheralmanager")
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun getCapabilities(): List<String> = listOf("sunmi.nfc")

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor.withFlatLists(
        pluginId = pluginId,
        name = "Sunmi: NFC",
        version = version,
        capabilities = getCapabilities(),
        methods = listOf(
            MethodDescriptor(
                "sunmi.nfc.getModules",
                "Get the current NFC modules (same shape as sunmi.nfc.modulesChanged). " +
                    "Fails with unavailable until the Sunmi service has reported the list.",
                "sunmi.nfc",
                exampleParameters = "{}",
                exampleOutput = MODULES_EXAMPLE
            ),
            MethodDescriptor(
                "sunmi.nfc.switchModule",
                "Switch active NFC module by serial number.",
                "sunmi.nfc",
                exampleParameters = """{"sn": "NFC-001"}""",
                exampleOutput = """{}"""
            ),
            MethodDescriptor(
                "sunmi.nfc.setWatermarkAlpha",
                "Set NFC watermark transparency (0-100). One value shared by every module with a " +
                    "watermark; set while an accessory is active, it is applied when switching back. " +
                    "Fails with unavailable while the NFC adapter is off (a few seconds after switchModule).",
                "sunmi.nfc",
                exampleParameters = """{"alpha": 100}""",
                exampleOutput = """{}"""
            )
        ),
        events = listOf(
            EventDescriptor(
                "sunmi.nfc.modulesChanged",
                "Fired with the full snapshot when NFC modules, the active module or the watermark change. " +
                    "type: host (built-in), ext (legacy external), accessory (external NFC reader), " +
                    "subScreen (NFC in external screen), unknown. hasWatermark: the module shows a watermark. " +
                    "watermarkAlpha: the shared watermark value (0-100), null when no module has a watermark.",
                "sunmi.nfc",
                exampleEvent = MODULES_EXAMPLE
            )
        )
    )

    override fun initialize(pluginContext: PluginContext) {
        this.pluginContext = pluginContext
        this.context?.let { ctx ->
            NfcManager.init(ctx) { success ->
                if (success) NfcManager.registerNfcListener(nfcListener)
            }
        }
    }

    override suspend fun onExecute(method: String, params: String): CommandResult = mutex.withLock {
        return@withLock try {
            when (method) {
                "sunmi.nfc.getModules" -> {
                    val json = lastModulesJson
                        ?: return@withLock CommandResult.unavailable("NFC module list not received yet")
                    CommandResult.Success(json)
                }
                "sunmi.nfc.switchModule" -> {
                    val json = JSONObject(params)
                    val sn = json.optString("sn", "").ifEmpty {
                        getDeviceSerialNo()
                            ?: return@withLock CommandResult.badRequest("No SN provided and device serial unavailable")
                    }
                    NfcManager.switchNfc(sn)
                    CommandResult.Success()
                }
                "sunmi.nfc.setWatermarkAlpha" -> {
                    val alpha = JSONObject(params).getInt("alpha")
                    if (alpha < 0 || alpha > 100) {
                        return@withLock CommandResult.badRequest("alpha must be 0-100")
                    }
                    // While switching modules the Sunmi service restarts the NFC adapter for a few
                    // seconds and drops watermark calls ("setWaterMark but nfc adapter closed!")
                    // without saving them, so report that instead of a false success.
                    if (isNfcAdapterOff()) {
                        return@withLock CommandResult.unavailable(
                            "NFC adapter is off (switching modules?), retry when it is on"
                        )
                    }
                    NfcManager.setNfcWaterMarkAlpha(alpha)
                    CommandResult.Success()
                }
                else -> CommandResult.unsupportedMethod(method)
            }
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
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

    private fun buildNfcListJson(nfcList: MutableList<Nfc>?): String {
        val modules = nfcList.orEmpty()
        val arr = JSONArray()
        modules.forEach { nfc ->
            arr.put(JSONObject().apply {
                put("sn", nfc.sn)
                put("type", moduleType(nfc.type))
                put("selected", nfc.isSelect)
                put("hasWatermark", hasWatermark(nfc))
            })
        }
        // The SDK repeats one shared value on every module that has a watermark.
        val alpha = modules.firstOrNull { hasWatermark(it) }?.waterMarkAlpha
        return JSONObject().apply {
            put("watermarkAlpha", alpha ?: JSONObject.NULL)
            put("modules", arr)
        }.toString()
    }

    /** peripheralmanager reports `waterMarkAlpha = -1` for a module without a watermark (seen on an accessory). */
    private fun hasWatermark(nfc: Nfc): Boolean = nfc.waterMarkAlpha >= 0

    /**
     * Maps `Nfc.type`, which peripheralmanager fills with `com.sunmi.nfc.NfcType.ordinal()`
     * (verified on OrderPAD 3: host=0, accessory=2, subScreen=3).
     */
    private fun moduleType(sdkType: Int): String = when (sdkType) {
        0 -> "host"
        1 -> "ext"
        2 -> "accessory"
        3 -> "subScreen"
        else -> "unknown"
    }

    private companion object {
        const val MODULES_EXAMPLE =
            """{"watermarkAlpha": 100, "modules": [""" +
                """{"sn": "NFC-001", "type": "host", "selected": true, "hasWatermark": true}, """ +
                """{"sn": "NFC-002", "type": "accessory", "selected": false, "hasWatermark": false}]}"""
    }

    /**
     * Resolve device serial number. Priority:
     * 1. sunmi.tms.device plugin (if available) — most reliable on Sunmi devices
     * 2. Build.getSerial() / Build.SERIAL — requires READ_PHONE_STATE on API 26+
     * 3. ANDROID_ID — last resort fallback
     */
    private suspend fun getDeviceSerialNo(): String? {
        // Try sunmi.tms.device plugin first
        pluginContext?.let { ctx ->
            if (ctx.hasCapability("sunmi.tms.device")) {
                try {
                    val result = ctx.execute("sunmi.tms.device.device_info.getSerialNo", "{}")
                    val body = (result as? CommandResult.Success)?.body ?: ""
                    val serialNo = JSONObject(body).optString("result", "")
                    if (serialNo.isNotEmpty()) return serialNo
                } catch (_: Exception) { }
            }
        }

        // Fallback to Android APIs
        try {
            val serial = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.os.Build.getSerial()
            } else {
                @Suppress("DEPRECATION")
                android.os.Build.SERIAL
            }
            if (serial != android.os.Build.UNKNOWN) return serial
        } catch (_: SecurityException) { }

        // Last resort
        return android.provider.Settings.Secure.getString(
            context?.contentResolver, android.provider.Settings.Secure.ANDROID_ID
        )
    }

}
