package dev.duma.android.hal.plugins.sunmi.printerx.manager

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.BasePrinterXPlugin
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.SharedPrinterManager
import org.json.JSONArray
import org.json.JSONObject

@HalPluginSpec("sunmi.printerx.manager", "Sunmi: Printer Manager", "Lists the printers available through the Sunmi printer service and reports when they change.", devices = ["sunmi"])
class SunmiPrinterXManagerPlugin(context: Context? = null) : BasePrinterXPlugin(context) {

    override val pluginId = "sunmi.printerx.manager"
    override val version = 1

    private val discoveryListener = SharedPrinterManager.DiscoveryListener { defaultPrinterId, allPrinterIds ->
        val arr = JSONArray().apply { allPrinterIds.forEach { put(it) } }

        emitPrintersUpdated(JSONObject().put("printers", arr).toString())
        emitDefaultPrinterChanged(JSONObject().put("printerId", defaultPrinterId ?: JSONObject.NULL).toString())
    }

    override fun initialize(pluginContext: PluginContext) {
        super.initialize(pluginContext)
        SharedPrinterManager.addDiscoveryListener(discoveryListener)
    }

    override fun getCapabilities() = listOf("sunmi.printerx.manager")

    override fun getDescriptor() = SunmiPrinterXManagerPluginHal.contract.toPluginDescriptor(getCapabilities())

    private val registry by lazy {
        Registry(this, SunmiPrinterXManagerPluginHal.routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) })
    }

    @HalCommand("getPrinters", "Gets list of available printers and default printer ID.", output = GetPrintersOutput::class)
    @HalExample("Example", "{}", "{\"printers\":[\"printer1\",\"printer2\"],\"defaultPrinter\":\"printer1\"}")
    internal fun getPrinters(): CommandResult = SharedPrinterManager.buildGetPrintersResponse()

    @HalEvent("defaultPrinterChanged", "Default printer updated.", payload = DefaultPrinterChangedPayload::class)
    @HalEventExample("Example", "{\"printerId\":\"printer1\"}")
    private fun emitDefaultPrinterChanged(body: String) = emitEvent("sunmi.printerx.manager.defaultPrinterChanged", body)

    @HalEvent("printersUpdated", "Printer list updated.", payload = PrintersUpdatedPayload::class)
    @HalEventExample("Example", "{\"printers\":[\"printer1\",\"printer2\"]}")
    private fun emitPrintersUpdated(body: String) = emitEvent("sunmi.printerx.manager.printersUpdated", body)

    override suspend fun handleExecute(method: String, params: String, json: JSONObject): CommandResult =
        registry.dispatch(method, Json.parseToJsonElement(json.toString()).jsonObject)
}
