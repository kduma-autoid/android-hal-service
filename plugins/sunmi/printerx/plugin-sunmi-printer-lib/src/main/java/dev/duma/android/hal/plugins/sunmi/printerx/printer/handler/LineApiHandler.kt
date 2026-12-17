package dev.duma.android.hal.plugins.sunmi.printerx.printer.handler

import com.sunmi.printerx.enums.DividingLine
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.awaitPrintResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.base64ToBitmap
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.*

@HalHandler(SunmiPrinterXPrinterPlugin::class)
internal class LineApiHandler {

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.initLine", "Initializes line style.", group = "Line API", input = LineInitLineInput::class)
    @HalExample("Example", "{\"align\":\"CENTER\",\"width\":0,\"height\":30,\"posX\":0}")
    suspend fun initLine(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val style = buildBaseStyle(json)
        line.initLine(style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.addText", "Adds text to buffer (no immediate print).", group = "Line API", input = LineAddTextInput::class)
    @HalExample("Example", "{\"text\":\"Hello World\",\"style\":{\"textSize\":24,\"bold\":true}}")
    suspend fun addText(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val text = json.getString("text")
        val style = if (json.has("style")) buildTextStyle(json.getJSONObject("style")) else buildTextStyle(JSONObject())
        line.addText(text, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printText", "Prints text immediately.", group = "Line API", input = LinePrintTextInput::class)
    @HalExample("Example", "{\"text\":\"Hello World\",\"style\":{\"textSize\":24}}")
    suspend fun printText(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val text = json.getString("text")
        val style = if (json.has("style")) buildTextStyle(json.getJSONObject("style")) else buildTextStyle(JSONObject())
        line.printText(text, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printTexts", "Prints columnar text.", group = "Line API", input = LinePrintTextsInput::class)
    @HalExample("Example", "{\"texts\":[\"Item\",\"12.99\"],\"colsWidth\":[1,1],\"styles\":[{},{}]}")
    suspend fun printTexts(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val textsArr = json.getJSONArray("texts")
        val colsWidthArr = json.getJSONArray("colsWidth")
        val stylesArr = json.optJSONArray("styles")

        val texts = Array(textsArr.length()) { textsArr.getString(it) }
        val colsWidth = IntArray(colsWidthArr.length()) { colsWidthArr.getInt(it) }
        val styles = if (stylesArr != null) {
            Array(stylesArr.length()) { buildTextStyle(stylesArr.getJSONObject(it)) }
        } else {
            Array(texts.size) { buildTextStyle(JSONObject()) }
        }
        line.printTexts(texts, colsWidth, styles)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printBarCode", "Prints barcode.", group = "Line API", input = LinePrintBarCodeInput::class)
    @HalExample("Example", "{\"code\":\"1234567890\",\"style\":{\"symbology\":\"CODE128\"}}")
    suspend fun printBarCode(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val code = json.getString("code")
        val style = if (json.has("style")) buildBarcodeStyle(json.getJSONObject("style")) else buildBarcodeStyle(JSONObject())
        line.printBarCode(code, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printQrCode", "Prints QR code.", group = "Line API", input = LinePrintQrCodeInput::class)
    @HalExample("Example", "{\"code\":\"https://example.com\",\"style\":{\"dot\":4,\"errorLevel\":\"L\"}}")
    suspend fun printQrCode(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val code = json.getString("code")
        val style = if (json.has("style")) buildQrStyle(json.getJSONObject("style")) else buildQrStyle(JSONObject())
        line.printQrCode(code, style)
        return CommandResult.Success()
    }

    @HalImplements("printer.printImage")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printBitmap", "Prints image.", group = "Line API", input = LinePrintBitmapInput::class)
    @HalExample("Example", "{\"bitmap\":\"iVBOR...\",\"style\":{\"algorithm\":\"BINARIZATION\",\"value\":200}}")
    suspend fun printBitmap(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val bitmap = base64ToBitmap(json.getString("bitmap"))
        val style = if (json.has("style")) buildBitmapStyle(json.getJSONObject("style")) else buildBitmapStyle(JSONObject())
        line.printBitmap(bitmap, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printDividingLine", "Prints dividing line.", group = "Line API", input = LinePrintDividingLineInput::class)
    @HalExample("Example", "{\"style\":\"SOLID\",\"offset\":30}")
    suspend fun printDividingLine(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        val dividingLine = DividingLine.valueOf(json.getString("style"))
        val offset = json.optInt("offset", 0)
        line.printDividingLine(dividingLine, offset)
        return CommandResult.Success()
    }

    @HalImplements("printer.cut")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.autoOut", "Feeds paper and cuts (if cutter present).", group = "Line API", input = LineAutoOutInput::class)
    @HalExample("Example", "{}")
    suspend fun autoOut(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        line.autoOut()
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.enableTransMode", "Enables/disables transaction mode.", group = "Line API", input = LineEnableTransModeInput::class)
    @HalExample("Example", "{\"enable\":true}")
    suspend fun enableTransMode(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        line.enableTransMode(json.getBoolean("enable"))
        return CommandResult.Success()
    }

    @HalExecution("async")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("line.printTrans", "Submits and prints transaction. Synchronous — waits for print result.", group = "Line API", input = LinePrintTransInput::class, output = LinePrintTransOutput::class)
    @HalExample("Example", "{}", "{\"resultCode\":0,\"message\":\"\"}")
    suspend fun printTrans(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val line = printer!!.lineApi()
        // Synchronous: wait for PrintResult
        return awaitPrintResult { result ->
            line.printTrans(result)
        }
    }
}
