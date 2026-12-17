package dev.duma.android.hal.plugins.sunmi.tms.led.handler

import com.sunmi.tms.api.TMSApi
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.interfaces.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

/**
 * Handler for the CPad built-in RGB LED indicator.
 *
 * Wraps the [com.sunmi.tmsmaster.aidl.devicemanager.IDeviceManager] RGB LED methods
 * (`isSupportRgbLed`, `openRgbLed`, `closeRgbLed`) exposed by the Sunmi Customer API SDK
 * (>= 1.3.48). Currently compatible with CPad running Android 14.
 */
@HalPluginSpec("sunmi.tms.led", "Sunmi: Status Light (Built-in)",
    "Built-in RGB indicator controlled by the Sunmi Customer API on CPad.", family = "TMS", devices = ["sunmi"])
@HalProvider("light", 50, ["timeout"])
internal class RgbLedHandler(private val api: TMSApi) {

    @HalCommand("on", "Turn on a preset color by name or number (1–7).", group = "RGB LED", input = RgbSteady::class)
    @HalImplements("light.on")
    @HalExample("Green", """{"color":"green","timeoutMs":0}""")
    internal fun on(input: JsonObject): CommandResult = set(input, false)

    @HalCommand("flash", "Blink a preset color.", group = "RGB LED", input = RgbFlash::class)
    @HalImplements("light.flash")
    @HalExample("Green pulse", """{"color":"green","onMs":500,"offMs":500,"timeoutMs":0}""")
    internal fun flash(input: JsonObject): CommandResult = set(input, true)

    @HalCommand("off", "Turn off the built-in light.", group = "RGB LED")
    @HalImplements("light.off")
    @HalExample("Off")
    internal fun off(): CommandResult = mapResult(api.deviceManager.closeRgbLed())

    private fun set(input: JsonObject, blink: Boolean): CommandResult {
        val json = JSONObject(input.toString())
        val rgb = parseColor(json.opt("color"))
            ?: return CommandResult.badRequest("Invalid or missing 'color' (expected 1-7 or a color name)")
        return mapResult(api.deviceManager.openRgbLed(rgb, if (blink) 1 else 0,
            if (blink) json.optInt("onMs", 0) else 0, if (blink) json.optInt("offMs", 0) else 0,
            json.optLong("timeoutMs", 0L)))
    }

    /**
     * Resolves a preset color index (1-7) from either an integer or a color name.
     * Order per Sunmi CPad docs: 1=Red, 2=Green, 3=Blue, 4=Yellow, 5=Cyan, 6=Magenta, 7=White.
     */
    private fun parseColor(value: Any?): Int? = when (value) {
        is Int -> value.takeIf { it in 1..7 }
        is Number -> value.toInt().takeIf { it in 1..7 }
        is String -> value.toIntOrNull()?.takeIf { it in 1..7 } ?: when (value.lowercase()) {
            "red"     -> 1
            "green"   -> 2
            "blue"    -> 3
            "yellow"  -> 4
            "cyan"    -> 5
            "magenta" -> 6
            "white"   -> 7
            else      -> null
        }
        else -> null
    }

    /**
     * Maps the SDK return code to a [CommandResult].
     *  0   -> success
     * -1   -> invalid parameters / call failed
     * -40  -> interface not supported on current device or ROM
     * -41  -> system service not found
     */
    private fun mapResult(code: Int): CommandResult = when (code) {
        0 -> CommandResult.Success()
        -1 -> CommandResult.badRequest("LED call failed (invalid parameters)")
        -40 -> CommandResult.unavailable("RGB LED interface not supported on this device or ROM")
        -41 -> CommandResult.unavailable("System service not found; please contact the device supplier")
        else -> CommandResult.internalError("Unexpected LED error code: $code")
    }
}
