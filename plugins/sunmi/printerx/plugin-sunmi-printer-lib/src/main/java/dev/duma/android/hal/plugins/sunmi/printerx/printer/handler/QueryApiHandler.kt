package dev.duma.android.hal.plugins.sunmi.printerx.printer.handler

import com.sunmi.printerx.enums.PrinterInfo
import com.sunmi.printerx.enums.PrinterParam
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.*

@HalHandler(SunmiPrinterXPrinterPlugin::class)
internal class QueryApiHandler {

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("query.getStatus", "Gets real-time printer status. Blocking — runs on IO thread.", group = "Query API", input = QueryGetStatusInput::class, output = QueryGetStatusOutput::class)
    @HalExample("Example", "{\"printerId\":\"\"}", "{\"result\":\"NORMAL\"}")
    suspend fun getStatus(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val query = printer!!.queryApi()
        return withContext(Dispatchers.IO) {
                        CommandResult.Success(JSONObject().put("result", query.status.name).toString())
                    }
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("query.getInfo", "Gets printer info.", group = "Query API", input = QueryGetInfoInput::class, output = QueryGetInfoOutput::class)
    @HalExample("Example", "{\"info\":\"NAME\"}", "{\"result\":\"Sunmi T2\"}")
    suspend fun getInfo(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val query = printer!!.queryApi()
        val infoKey = json.getString("info")
        val info = PrinterInfo.valueOf(infoKey)
        return CommandResult.Success(JSONObject().put("result", query.getInfo(info)).toString())
    }

    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("query.getParam", "Gets printer runtime parameter.", group = "Query API", input = QueryGetParamInput::class, output = QueryGetParamOutput::class)
    @HalExample("Example", "{\"param\":\"RUNTIME_ADC\"}", "{\"result\":\"1024\"}")
    suspend fun getParam(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val query = printer!!.queryApi()
        val paramKey = json.getString("param")
        val param = PrinterParam.valueOf(paramKey)
        return CommandResult.Success(JSONObject().put("result", query.getParam(param)).toString())
    }
}
