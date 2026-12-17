package dev.duma.android.hal.plugins.sunmi.printerx.lcd.handler

import com.sunmi.printerx.enums.Command
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.base64ToBitmap
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.lcd.*

@HalHandler(SunmiPrinterXLcdPlugin::class)
internal class LcdApiHandler {

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("config", "Controls LCD state.", input = ConfigInput::class)
    @HalExample("Example", "{\"command\":\"WAKE\"}")
    suspend fun config(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val lcd = printer!!.lcdApi()
        val command = Command.valueOf(json.getString("command"))
        lcd.config(command)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("showText", "Shows text on 128x40 LCD. Call config(WAKE) first.", input = ShowTextInput::class)
    @HalExample("Example", "{\"text\":\"Hello\",\"size\":32,\"fill\":false}")
    suspend fun showText(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val lcd = printer!!.lcdApi()
        val text = json.getString("text")
        val size = json.optInt("size", 32)
        val fill = json.optBoolean("fill", false)
        lcd.showText(text, size, fill)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("showTexts", "Shows multiline text on 128x40 LCD.", input = ShowTextsInput::class)
    @HalExample("Example", "{\"texts\":[\"Total\",\"12.99\"],\"align\":[1,2]}")
    suspend fun showTexts(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val lcd = printer!!.lcdApi()
        val textsArr = json.getJSONArray("texts")
        val alignArr = json.getJSONArray("align")
        val texts = Array(textsArr.length()) { textsArr.getString(it) }
        val align = IntArray(alignArr.length()) { alignArr.getInt(it) }
        lcd.showTexts(texts, align)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("showBitmap", "Shows bitmap on 128x40 LCD.", input = ShowBitmapInput::class)
    @HalExample("Example", "{\"bitmap\":\"iVBOR...\"}")
    suspend fun showBitmap(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val lcd = printer!!.lcdApi()
        val bitmap = base64ToBitmap(json.getString("bitmap"))
        lcd.showBitmap(bitmap)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("showDigital", "Shows price on segment LCD (D3 MINI/D3 PRO). Max 7 chars.", experimental = true, input = ShowDigitalInput::class)
    @HalExample("Example", "{\"digital\":\"12.99\"}")
    suspend fun showDigital(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val lcd = printer!!.lcdApi()
        val digital = json.getString("digital")
        lcd.showDigital(digital)
        return CommandResult.Success()
    }
}
