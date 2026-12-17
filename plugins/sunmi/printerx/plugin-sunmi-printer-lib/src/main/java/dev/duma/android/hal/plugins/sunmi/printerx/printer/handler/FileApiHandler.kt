package dev.duma.android.hal.plugins.sunmi.printerx.printer.handler

import com.sunmi.printerx.enums.FileDuplex
import com.sunmi.printerx.enums.Rotate
import com.sunmi.printerx.style.FileStyle
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.awaitPrintResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.*

@HalHandler(SunmiPrinterXPrinterPlugin::class)
internal class FileApiHandler {

    @HalExecution("async")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("file.printFile", "Prints file with style options. Synchronous.", group = "File API", experimental = true, input = FilePrintFileInput::class, output = FilePrintFileOutput::class)
    @HalExample("Example", "{\"path\":\"/sdcard/file.pdf\",\"copies\":1,\"duplex\":\"SINGLE\",\"rotate\":\"ROTATE_0\",\"collate\":true,\"pageStart\":0,\"pageEnd\":0}", "{\"resultCode\":0,\"message\":\"\"}")
    suspend fun printFile(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val file = printer!!.fileApi()
        val path = json.getString("path")
        val fileStyle = FileStyle.getStyle()
        if (json.has("copies")) fileStyle.setFileCopies(json.getInt("copies"))
        if (json.has("duplex")) fileStyle.setFileDuplex(FileDuplex.valueOf(json.getString("duplex")))
        if (json.has("rotate")) fileStyle.setFileRotate(Rotate.valueOf(json.getString("rotate")))
        if (json.has("collate")) fileStyle.setFileCollate(json.getBoolean("collate"))
        if (json.has("pageStart")) fileStyle.setFileStart(json.getInt("pageStart"))
        if (json.has("pageEnd")) fileStyle.setFileEnd(json.getInt("pageEnd"))

        // Synchronous: wait for PrintResult
        return awaitPrintResult { result ->
            file.printFile(path, fileStyle, result)
        }
    }

    @HalExecution("async")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("file.printFileSimple", "Prints file without style options. Synchronous.", group = "File API", experimental = true, input = FilePrintFileSimpleInput::class, output = FilePrintFileSimpleOutput::class)
    @HalExample("Example", "{\"path\":\"/sdcard/file.pdf\"}", "{\"resultCode\":0,\"message\":\"\"}")
    suspend fun printFileSimple(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val file = printer!!.fileApi()
        val path = json.getString("path")
        // Synchronous: wait for PrintResult, no FileStyle
        return awaitPrintResult { result ->
            file.printFile(path, result)
        }
    }
}
