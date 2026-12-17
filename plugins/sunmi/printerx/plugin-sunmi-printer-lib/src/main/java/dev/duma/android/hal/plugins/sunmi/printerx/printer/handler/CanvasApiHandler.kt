package dev.duma.android.hal.plugins.sunmi.printerx.printer.handler

import com.sunmi.printerx.enums.Shape
import com.sunmi.printerx.style.AreaStyle
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.awaitPrintResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.base64ToBitmap
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.*

@HalHandler(SunmiPrinterXPrinterPlugin::class)
internal class CanvasApiHandler {

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.initCanvas", "Initializes canvas.", group = "Canvas API", input = CanvasInitCanvasInput::class)
    @HalExample("Example", "{\"width\":330,\"height\":330,\"posX\":0,\"posY\":0,\"label\":false}")
    suspend fun initCanvas(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val style = if (json.has("label") && json.getBoolean("label")) {
            buildLabelStyle(json)
        } else {
            buildBaseStyle(json)
        }
        canvas.initCanvas(style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.renderText", "Draws text on canvas.", group = "Canvas API", input = CanvasRenderTextInput::class)
    @HalExample("Example", "{\"text\":\"Hello\",\"style\":{\"posX\":0,\"posY\":0,\"textSize\":24}}")
    suspend fun renderText(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val text = json.getString("text")
        val style = if (json.has("style")) buildTextStyle(json.getJSONObject("style")) else buildTextStyle(JSONObject())
        canvas.renderText(text, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.renderBarCode", "Draws barcode on canvas.", group = "Canvas API", input = CanvasRenderBarCodeInput::class)
    @HalExample("Example", "{\"code\":\"1234567890\",\"style\":{\"posX\":0,\"posY\":0,\"symbology\":\"CODE128\"}}")
    suspend fun renderBarCode(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val code = json.getString("code")
        val style = if (json.has("style")) buildBarcodeStyle(json.getJSONObject("style")) else buildBarcodeStyle(JSONObject())
        canvas.renderBarCode(code, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.renderQrCode", "Draws QR code on canvas.", group = "Canvas API", input = CanvasRenderQrCodeInput::class)
    @HalExample("Example", "{\"code\":\"https://example.com\",\"style\":{\"posX\":0,\"posY\":0,\"dot\":4}}")
    suspend fun renderQrCode(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val code = json.getString("code")
        val style = if (json.has("style")) buildQrStyle(json.getJSONObject("style")) else buildQrStyle(JSONObject())
        canvas.renderQrCode(code, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.renderBitmap", "Draws image on canvas.", group = "Canvas API", input = CanvasRenderBitmapInput::class)
    @HalExample("Example", "{\"bitmap\":\"iVBOR...\",\"style\":{\"posX\":0,\"posY\":0}}")
    suspend fun renderBitmap(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val bitmap = base64ToBitmap(json.getString("bitmap"))
        val style = if (json.has("style")) buildBitmapStyle(json.getJSONObject("style")) else buildBitmapStyle(JSONObject())
        canvas.renderBitmap(bitmap, style)
        return CommandResult.Success()
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.renderArea", "Draws shape on canvas.", group = "Canvas API", input = CanvasRenderAreaInput::class)
    @HalExample("Example", "{\"style\":{\"shape\":\"BOX\",\"posX\":0,\"posY\":0,\"width\":50,\"height\":50,\"thick\":1}}")
    suspend fun renderArea(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val styleJson = json.optJSONObject("style") ?: json
        val areaStyle = AreaStyle.getStyle()
        if (styleJson.has("shape")) areaStyle.setStyle(Shape.valueOf(styleJson.getString("shape")))
        if (styleJson.has("posX")) areaStyle.setPosX(styleJson.getInt("posX"))
        if (styleJson.has("posY")) areaStyle.setPosY(styleJson.getInt("posY"))
        if (styleJson.has("width")) areaStyle.setWidth(styleJson.getInt("width"))
        if (styleJson.has("height")) areaStyle.setHeight(styleJson.getInt("height"))
        if (styleJson.has("endX")) areaStyle.setEndX(styleJson.getInt("endX"))
        if (styleJson.has("endY")) areaStyle.setEndY(styleJson.getInt("endY"))
        if (styleJson.has("thick")) areaStyle.setThick(styleJson.getInt("thick"))
        canvas.renderArea(areaStyle)
        return CommandResult.Success()
    }

    @HalExecution("async")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("canvas.printCanvas", "Prints canvas content. Synchronous — waits for print result.", group = "Canvas API", input = CanvasPrintCanvasInput::class, output = CanvasPrintCanvasOutput::class)
    @HalExample("Example", "{\"count\":1}", "{\"resultCode\":0,\"message\":\"\"}")
    suspend fun printCanvas(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val canvas = printer!!.canvasApi()
        val count = json.optInt("count", 1)
        // Synchronous: wait for PrintResult
        return awaitPrintResult { result ->
            canvas.printCanvas(count, result)
        }
    }
}
