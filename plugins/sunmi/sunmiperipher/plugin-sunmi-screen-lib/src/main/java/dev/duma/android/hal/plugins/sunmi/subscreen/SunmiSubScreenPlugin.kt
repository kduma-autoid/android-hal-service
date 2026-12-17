package dev.duma.android.hal.plugins.sunmi.subscreen

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.sunmi.peripheralsdk.SubScreenManager
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * HAL plugin for Sunmi USB customer screens (FLEX 3 and similar).
 *
 * State comes from what the Sunmi usbscreen service keeps in Settings.Global:
 * - `sub_display_device_info`: JSON array of the connected screens, rewritten on plug/unplug;
 * - `sunmi_subscreen_{power,touch,brightness,nickname}/<sn>`: each screen's settings, updated
 *   as soon as a parameter is set (verified on FLEX 3). Keys of unplugged screens stay.
 *
 * Changes go through `IUsbScreenInterface.setParameter(sn, OPTION, key, value, str)`.
 * A change to any of those settings sends `sunmi.screen.screensChanged` with the full list.
 */
@HalPluginSpec("sunmi.screen", "Sunmi: Customer Screen", "Sunmi USB customer screens: connection state and display settings, through the Sunmi USB screen service.", devices = ["sunmi"])
class SunmiSubScreenPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.screen"
    override val version = 1

    private var callback: HalPluginEventCallback? = null
    private val mutex = Mutex()

    /** Last list sent as screensChanged, to skip setting writes that change nothing. */
    @Volatile
    private var lastScreensJson: String? = null

    private val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // content://settings/global/<name>, where per-screen names contain "/<sn>".
            val name = uri?.path?.removePrefix("/global/") ?: return
            if (name != KEY_DEVICE_INFO && !name.startsWith(KEY_PREFIX)) return
            val json = try {
                screensJson()
            } catch (_: Exception) {
                return
            }
            if (json == lastScreensJson) return
            lastScreensJson = json
            callback?.onEvent(EVENT_SCREENS_CHANGED, json)
        }
    }

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent("com.sunmi.usbscreen.IUsbScreenInterface").setPackage("com.sunmi.usbscreen")
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun getCapabilities(): List<String> = listOf("sunmi.screen")

    override fun initialize(pluginContext: PluginContext) {
        val ctx = context ?: return
        // Binds the usbscreen service used by setParameter.
        SubScreenManager.init(ctx) { }
        try {
            lastScreensJson = screensJson()
        } catch (_: Exception) { }
        try {
            ctx.contentResolver.registerContentObserver(
                Settings.Global.CONTENT_URI, true, settingsObserver
            )
        } catch (_: Exception) { }
    }

    override fun getDescriptor() = SunmiSubScreenPluginHal.contract.toPluginDescriptor(getCapabilities())

    private val registry by lazy {
        val routes = SunmiSubScreenPluginHal.routes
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
        try {
            block()
        } catch (e: org.json.JSONException) {
            CommandResult.badRequest(e.message ?: "Invalid parameters")
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    @HalCommand("getScreens", "Get the connected customer screens with their details and settings (same body as sunmi.screen.screensChanged). A setting the Sunmi service has not saved yet is null.", output = GetScreensOutput::class)
    @HalExample("Example", "{}", "{\"screens\":[{\"sn\":\"MS02P43R40005\",\"model\":\"NP511\",\"nickname\":\"Customer display 1\",\"display\":{\"widthPx\":1280,\"heightPx\":800,\"sizeInch\":10.1},\"hasNfc\":true,\"firmware\":{\"app\":\"1.4.13\",\"fw\":\"1.4.13\",\"hw\":\"1.0\",\"resource\":\"1.1.1\",\"uboot\":\"1.2.9\"},\"settings\":{\"screenEnabled\":true,\"touchEnabled\":true,\"brightness\":100}}]}")
    internal suspend fun handleGetScreens(): CommandResult = guarded {
        CommandResult.Success(screensJson())
    }

    @HalCommand("setScreenEnabled", "Turn a connected screen's display on or off.", input = SetScreenEnabledInput::class)
    @HalExample("Example", "{\"sn\":\"MS02P43R40005\",\"enabled\":true}")
    internal suspend fun handleSetScreenEnabled(input: JsonObject): CommandResult = guarded {
        val json = JSONObject(input.toString())
        setOption(json, KEY_SCREEN_SWITCH, if (json.getBoolean("enabled")) 1 else 0)
    }

    @HalCommand("setTouchEnabled", "Turn a connected screen's touch panel on or off. Turning the display on does not turn touch back on.", input = SetTouchEnabledInput::class)
    @HalExample("Example", "{\"sn\":\"MS02P43R40005\",\"enabled\":true}")
    internal suspend fun handleSetTouchEnabled(input: JsonObject): CommandResult = guarded {
        val json = JSONObject(input.toString())
        setOption(json, KEY_TOUCH_SWITCH, if (json.getBoolean("enabled")) 1 else 0)
    }

    @HalCommand("setBrightness", "Set a connected screen's brightness, 1-100 (the screen turns 0 into 1).", input = SetBrightnessInput::class)
    @HalExample("Example", "{\"sn\":\"MS02P43R40005\",\"brightness\":80}")
    internal suspend fun handleSetBrightness(input: JsonObject): CommandResult = guarded {
        val json = JSONObject(input.toString())
        val brightness = json.getInt("brightness")
        if (brightness !in 1..100) {
            return@guarded CommandResult.badRequest("brightness must be 1-100")
        }
        setOption(json, KEY_BRIGHTNESS, brightness)
    }

    @HalCommand("setNickname", "Set a connected screen's name (shown on the screen when the Sunmi name display is on).", input = SetNicknameInput::class)
    @HalExample("Example", "{\"sn\":\"MS02P43R40005\",\"nickname\":\"Customer display 1\"}")
    internal suspend fun handleSetNickname(input: JsonObject): CommandResult = guarded {
        val json = JSONObject(input.toString())
        val nickname = json.getString("nickname")
        if (nickname.isBlank()) {
            return@guarded CommandResult.badRequest("nickname must not be empty")
        }
        setOption(json, KEY_NICKNAME, 0, nickname)
    }


    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    override fun dispose() {
        try {
            context?.contentResolver?.unregisterContentObserver(settingsObserver)
        } catch (_: Exception) { }
    }

    private fun setOption(params: JSONObject, key: Int, value: Int, str: String = ""): CommandResult {
        val sn = params.getString("sn")
        if (connectedScreens().none { it.optString("sn") == sn }) {
            return CommandResult.badRequest("Screen $sn is not connected")
        }
        val service = SubScreenManager.checkServiceAvailable()
            ?: return CommandResult.unavailable("Sunmi usbscreen service not bound yet")
        service.setParameter(sn, TYPE_OPTION, key, value, str)
        return CommandResult.Success()
    }

    private fun connectedScreens(): List<JSONObject> {
        val raw = context?.contentResolver?.let { Settings.Global.getString(it, KEY_DEVICE_INFO) }
        if (raw.isNullOrBlank()) return emptyList()
        val arr = JSONArray(raw)
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    @HalEvent("screensChanged", "Fired with the full list when a screen is plugged in or unplugged or a screen setting changes (also when the Sunmi service changes it itself).", payload = ScreensChangedPayload::class)
    @HalEventExample("Example", "{\"screens\":[{\"sn\":\"MS02P43R40005\",\"model\":\"NP511\",\"nickname\":\"Customer display 1\",\"display\":{\"widthPx\":1280,\"heightPx\":800,\"sizeInch\":10.1},\"hasNfc\":true,\"firmware\":{\"app\":\"1.4.13\",\"fw\":\"1.4.13\",\"hw\":\"1.0\",\"resource\":\"1.1.1\",\"uboot\":\"1.2.9\"},\"settings\":{\"screenEnabled\":true,\"touchEnabled\":true,\"brightness\":100}}]}")
    private fun screensJson(): String {
        val screens = JSONArray()
        connectedScreens().forEach { screens.put(screenJson(it)) }
        return JSONObject().apply { put("screens", screens) }.toString()
    }

    private fun screenJson(info: JSONObject): JSONObject {
        val sn = info.optString("sn")
        val resolver = context?.contentResolver
        fun read(key: String): String? = resolver?.let { Settings.Global.getString(it, "$key/$sn") }
        fun readInt(key: String): Int? = read(key)?.trim()?.toIntOrNull()
        fun opt(key: String): Any = if (info.has(key) && !info.isNull(key)) info.get(key) else JSONObject.NULL
        return JSONObject().apply {
            put("sn", sn)
            put("model", opt("model"))
            put("nickname", read(KEY_NICKNAME_SETTING) ?: JSONObject.NULL)
            put("display", JSONObject().apply {
                put("widthPx", opt("width"))
                put("heightPx", opt("height"))
                put("sizeInch", info.optString("screen_size").toDoubleOrNull() ?: JSONObject.NULL)
            })
            put("hasNfc", info.optInt("nfc_type", -1) != -1)
            put("firmware", JSONObject().apply {
                put("app", opt("ver_app"))
                put("fw", opt("ver_fw"))
                put("hw", opt("ver_hw"))
                put("resource", opt("ver_resource"))
                put("uboot", opt("ver_uboot"))
            })
            put("settings", JSONObject().apply {
                put("screenEnabled", readInt(KEY_POWER)?.let { it != 0 } ?: JSONObject.NULL)
                put("touchEnabled", readInt(KEY_TOUCH)?.let { it != 0 } ?: JSONObject.NULL)
                put("brightness", readInt(KEY_BRIGHTNESS_SETTING) ?: JSONObject.NULL)
            })
        }
    }

    companion object {
        private const val EVENT_SCREENS_CHANGED = "sunmi.screen.screensChanged"

        private const val KEY_DEVICE_INFO = "sub_display_device_info"
        private const val KEY_PREFIX = "sunmi_subscreen_"
        private const val KEY_POWER = "sunmi_subscreen_power"
        private const val KEY_TOUCH = "sunmi_subscreen_touch"
        private const val KEY_BRIGHTNESS_SETTING = "sunmi_subscreen_brightness"
        private const val KEY_NICKNAME_SETTING = "sunmi_subscreen_nickname"

        /** `setParameter` type OPTION and its parameter ids (l2.a$a$a in usbscreen 2.8.13). */
        private const val TYPE_OPTION = 1
        private const val KEY_BRIGHTNESS = 0
        private const val KEY_SCREEN_SWITCH = 2
        private const val KEY_TOUCH_SWITCH = 7
        private const val KEY_NICKNAME = 18

        private const val SCREENS_EXAMPLE = """{"screens": [{"sn": "MS02P43R40005", "model": "NP511", """ +
            """"nickname": "Customer display 1", "display": {"widthPx": 1280, "heightPx": 800, "sizeInch": 10.1}, """ +
            """"hasNfc": true, "firmware": {"app": "1.4.13", "fw": "1.4.13", "hw": "1.0", "resource": "1.1.1", """ +
            """"uboot": "1.2.9"}, "settings": {"screenEnabled": true, "touchEnabled": true, "brightness": 100}}]}"""
    }
}
