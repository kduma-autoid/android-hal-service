package dev.duma.android.hal.plugins.sunmi.printerx.drawer

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler.CashDrawerApiHandler
import dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler.CashDrawerApiHandlerHal
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.BasePrinterXPlugin
import kotlinx.serialization.json.JsonObject

class SunmiPrinterXDrawerPlugin(context: Context? = null) : BasePrinterXPlugin(context) {
    private val spec = CashDrawerApiHandlerHal.contract
    override val pluginId = spec.id
    override val version = spec.version
    override fun getCapabilities() = listOf(pluginId)

    private val router by lazy {
        Registry(CashDrawerApiHandler(), CashDrawerApiHandlerHal.routes,
            { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            defaultPolicy = ExecutionPolicy { guardedExecute(it) },
            policies = mapOf("direct" to ExecutionPolicy.direct()))
    }

    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities())

    override suspend fun handleExecute(method: String, json: JsonObject): CommandResult =
        router.dispatch(method, json)
}
