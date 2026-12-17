package dev.duma.android.hal.plugins.sunmi.printerx.printer.handler

import android.util.Base64
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import org.json.JSONObject

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import dev.duma.android.hal.plugins.sunmi.printerx.printer.*

@HalHandler(SunmiPrinterXPrinterPlugin::class)
internal class CommandApiHandler {

    @HalImplements("printer.printEscPos")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("command.sendEscCommand", "Sends raw ESC/POS bytes (base64).", group = "Command API", input = CommandSendEscCommandInput::class)
    @HalExample("Example", "{\"data\":\"G0A=\"}")
    suspend fun sendEscCommand(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val data = Base64.decode(json.getString("data"), Base64.DEFAULT)
        printer!!.commandApi().sendEscCommand(data)
        return CommandResult.Success()
    }

    @HalImplements("printer.printTspl")
    @HalError("printer_not_found", "UNAVAILABLE", "No matching printer is available.")
    @HalCommand("command.sendTsplCommand", "Sends raw TSPL bytes (base64).", group = "Command API", input = CommandSendTsplCommandInput::class)
    @HalExample("Example", "{\"data\":\"U0laRSA0LDM=\"}")
    suspend fun sendTsplCommand(params: JsonObject): CommandResult {
        val json = JSONObject(params.toString())
        val (printer, err) = requirePrinter(json)
        if (err != null) return err
        val data = Base64.decode(json.getString("data"), Base64.DEFAULT)
        printer!!.commandApi().sendTsplCommand(data)
        return CommandResult.Success()
    }
}
