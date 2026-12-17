package dev.duma.android.hal.plugins.sunmi.statuslight

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.sunmi.peripheralsdk.Color
import com.sunmi.peripheralsdk.StatusLightManager
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.interfaces.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * HAL plugin wrapping the Sunmi StatusLightManager SDK.
 * Controls the external RGB status light: a USB accessory sold separately for Sunmi CPad and
 * Sunmi FLEX 3. Its counterpart is the built-in light (`sunmi.tms.led`), currently only on CPad.
 *
 * Exposes the unified light control surface (`on` / `off` / `flash` / `multiFlash`) shared with the
 * CPad `sunmi.tms.led` plugin. Availability is dynamic: the plugin advertises its capability only
 * while the USB status-light dongle is connected (via [PluginContext.setPluginAvailable]).
 *
 * @param context Android Context needed to bind StatusLightManager service.
 *                Pass null only when constructing without a device (e.g. reflection-based
 *                registration via tryRegisterPlugin); the plugin will be non-functional
 *                until a Context is available.
 */
@HalPluginSpec("sunmi.statuslight", "Sunmi: Status Light (External)",
    "External USB status light for Sunmi CPad and FLEX 3.", family = "Sunmi Peripheral", devices = ["sunmi"])
@HalProvider("light", 100, ["multiFlash"])
class SunmiStatusLightPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.statuslight"
    override val version = 1

    private var callback: HalPluginEventCallback? = null
    private var pluginContext: PluginContext? = null
    private val mutex = Mutex()
    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            @Suppress("DEPRECATION")
            val dev = i.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            if (dev.vendorId != LIGHT_VID || dev.productId != LIGHT_PID) return
            val connected = when (i.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> true
                UsbManager.ACTION_USB_DEVICE_DETACHED -> false
                else -> return
            }
            // Advertise / retract the capability live as the dongle is plugged / unplugged.
            pluginContext?.setPluginAvailable(connected)
        }
    }

    companion object {
        // The external status light is a USB dongle (WCH CH9101UH serial bridge).
        private const val LIGHT_VID = 0x1A86 // 6790  – WCH
        private const val LIGHT_PID = 0x55D8 // 21976 – SD04 / CH9101UH
    }

    override fun isSupported(): Boolean {
        val ctx = context ?: return false
        val intent = Intent().setComponent(android.content.ComponentName(
            "com.sunmi.peripheralmanager",
            "com.sunmi.statuslightmanager.StatusLightService"
        ))
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    override fun getCapabilities(): List<String> = listOf("sunmi.statuslight")

    private val spec = SunmiStatusLightPluginHal.contract
    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities())

    private val router by lazy {
        val features = spec.bindings.single().features
        Registry(this, SunmiStatusLightPluginHal.routes.implement(light, SunmiStatusLightPluginHal.aliases, features),
            { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) }, ValidationMode.OBSERVE,
            { android.util.Log.w("HAL.StatusLight", it.toString()) }, features = features)
    }

    override fun initialize(pluginContext: PluginContext) {
        this.pluginContext = pluginContext
        this.context?.let { ctx ->
            StatusLightManager.init(ctx) { success ->
                if (success) StatusLightManager.openDevice()
            }
            // Watch USB attach/detach and toggle capability availability accordingly.
            val filter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(ctx, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
            // Reflect the current connection state immediately.
            pluginContext.setPluginAvailable(isStatusLightConnected())
        }
    }

    override fun dispose() {
        if (receiverRegistered) {
            try {
                context?.unregisterReceiver(usbReceiver)
            } catch (_: Exception) {
                // Receiver already unregistered
            }
            receiverRegistered = false
        }
    }

    // The status light has no auto-release, so a timeout must not be silently dropped (the light
    // would stay on). timeoutMs = 0 means "no timeout" and is accepted.
    private fun timeoutUnsupported() = CommandResult.badRequest(
        "timeoutMs is not supported by sunmi.statuslight (the light has no auto-release)"
    )

    @HalCommand("on", "Turn on a steady color.", input = ExternalSteady::class)
    @HalImplements("light.on")
    @HalExample("Default", """{"color":"red"}""")
    internal fun on(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        if (json.optLong("timeoutMs", 0) > 0) return timeoutUnsupported()
        val color = parseColor(json.getString("color"))
            ?: return CommandResult.badRequest("Unknown color value")
        StatusLightManager.setColor(color)
        return CommandResult.Success()
    }

    @HalCommand("off", "Turn off the light.")
    @HalImplements("light.off")
    @HalExample("Default", """{}""")
    internal fun off(): CommandResult {
        StatusLightManager.turnOff()
        return CommandResult.Success()
    }

    @HalCommand("flash", "Blink a single color.", input = ExternalFlash::class)
    @HalImplements("light.flash")
    @HalExample("Default", """{"color":"red","onMs":500,"offMs":500}""")
    internal fun flash(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        if (json.optLong("timeoutMs", 0) > 0) return timeoutUnsupported()
        val color = parseColor(json.getString("color"))
            ?: return CommandResult.badRequest("Unknown color value")
        val onMs = json.getInt("onMs")
        val offMs = json.getInt("offMs")
        StatusLightManager.setFlashing(color, onMs, offMs)
        return CommandResult.Success()
    }

    @HalCommand("multiFlash", "Cycle through multiple colors.", input = MultiFlash::class, examples = FlashExamples::class)
    @HalImplements("light.multiFlash")
    internal fun multiFlash(input: JsonObject): CommandResult {
        val json = JSONObject(input.toString())
        val colors: Array<Color>
        val onMsArr: IntArray
        val offMsArr: IntArray
        if (json.has("steps")) {
            val stepsArr = json.getJSONArray("steps")
            colors = Array(stepsArr.length()) {
                val step = stepsArr.getJSONObject(it)
                parseColor(step.getString("color"))
                    ?: return CommandResult.badRequest("Unknown color: ${step.getString("color")}")
            }
            onMsArr = IntArray(stepsArr.length()) { stepsArr.getJSONObject(it).getInt("onMs") }
            offMsArr = IntArray(stepsArr.length()) { stepsArr.getJSONObject(it).getInt("offMs") }
        } else {
            val colorsArr = json.getJSONArray("colors")
            val onMs = json.getInt("onMs")
            val offMs = json.getInt("offMs")
            colors = Array(colorsArr.length()) {
                parseColor(colorsArr.getString(it))
                    ?: return CommandResult.badRequest("Unknown color: ${colorsArr.getString(it)}")
            }
            onMsArr = IntArray(colorsArr.length()) { onMs }
            offMsArr = IntArray(colorsArr.length()) { offMs }
        }
        StatusLightManager.setMultiFlashing(colors, onMsArr, offMsArr)
        return CommandResult.Success()
    }

    override suspend fun onExecute(method: String, params: String): CommandResult = mutex.withLock {
        try {
            router.dispatch(method, Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject)
        } catch (e: IllegalStateException) {
            CommandResult.unavailable(e.message ?: "Device not initialized")
        } catch (e: IllegalArgumentException) {
            CommandResult.badRequest(e.message ?: "Invalid parameters")
        } catch (e: Exception) {
            CommandResult.internalError(e.message ?: "Unknown SDK error")
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    /**
     * The status light itself is a USB device (WCH CH9101UH). It can be hot-plugged, so this
     * reflects the live connection state rather than a one-time capability flag.
     */
    private fun isStatusLightConnected(): Boolean {
        val ctx = context ?: return false
        val usb = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
        return usb.deviceList.values.any { it.vendorId == LIGHT_VID && it.productId == LIGHT_PID }
    }

    private fun parseColor(name: String): Color? = when (name.lowercase()) {
        "red"     -> Color.Red
        "green"   -> Color.Green
        "blue"    -> Color.Blue
        "yellow"  -> Color.Yellow
        "magenta" -> Color.Magenta
        "cyan"    -> Color.Cyan
        "white"   -> Color.White
        else      -> null
    }

}
