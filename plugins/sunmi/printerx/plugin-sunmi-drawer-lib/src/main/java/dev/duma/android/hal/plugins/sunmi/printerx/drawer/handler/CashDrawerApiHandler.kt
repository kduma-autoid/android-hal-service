package dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler

import com.sunmi.printerx.PrinterSdk
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.awaitPrintResult
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.requirePrinter
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

private const val PRINTER_ID = "Printer identifier. Omit or leave blank to use the default printer."
private const val MISSING = "No matching printer is available."

@HalPluginSpec(
    id = "sunmi.printerx.drawer", name = "Sunmi: Cash Drawer",
    description = "Opens the cash drawer connected to a Sunmi printer and reports whether it is open.",
    family = "PrinterX", devices = ["sunmi"]
)
internal class CashDrawerApiHandler {
    private suspend fun withPrinter(params: JsonObject, block: suspend (PrinterSdk.Printer) -> CommandResult): CommandResult {
        val (printer, error) = requirePrinter(JSONObject(params.toString()))
        return error ?: block(requireNotNull(printer))
    }

    @HalCommand("open", "Opens the cash drawer and waits for hardware confirmation.")
    @HalInput("printerId", Kind.STRING, PRINTER_ID, required = false)
    @HalOutput("resultCode", Kind.INTEGER, "Result code reported by the printer.")
    @HalOutput("message", Kind.STRING, "Message returned by the printer, or an empty string.")
    @HalExample("Default printer", output = """{"resultCode":0,"message":""}""")
    @HalError("printer_not_found", "UNAVAILABLE", MISSING)
    @HalExecution("direct")
    suspend fun open(params: JsonObject): CommandResult = withPrinter(params) { printer ->
        awaitPrintResult { printer.cashDrawerApi().open(it) }
    }

    @HalCommand("isOpen", "Checks whether the cash drawer is open.")
    @HalInput("printerId", Kind.STRING, PRINTER_ID, required = false)
    @HalOutput("result", Kind.BOOLEAN, "True when the drawer is open.")
    @HalExample("Closed drawer", """{"printerId":""}""", """{"result":false}""")
    @HalExample("Open drawer", "{}", """{"result":true}""")
    @HalError("printer_not_found", "UNAVAILABLE", MISSING)
    suspend fun isOpen(params: JsonObject): CommandResult = withPrinter(params) { printer ->
        CommandResult.Success(JSONObject().put("result", printer.cashDrawerApi().isOpen()).toString())
    }
}
