package dev.duma.android.hal.plugins.sunmi.printerx.drawer

import android.content.Context
import android.util.Log
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler.CashDrawerApiHandler
import dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler.CashDrawerApiHandlerHal
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.BasePrinterXPlugin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject

class SunmiPrinterXDrawerPlugin(context: Context? = null) : BasePrinterXPlugin(context) {
    private val spec = CashDrawerApiHandlerHal.contract
    override val pluginId = spec.id
    override val version = spec.version
    override fun getCapabilities() = listOf(pluginId)

    private val router by lazy {
        Registry(CashDrawerApiHandler(), CashDrawerApiHandlerHal.routes,
            { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, report = { Log.w("HAL.Drawer", it.toString()) },
            defaultPolicy = ExecutionPolicy { guardedExecute(it) },
            policies = mapOf("direct" to ExecutionPolicy.direct()))
    }

    override fun getDescriptor() = PluginDescriptor.withFlatLists(
        pluginId = pluginId, name = spec.name, description = spec.description, version = version,
        capabilities = getCapabilities(),
        methods = spec.methods.map { m ->
            val example = m.examples.first()
            MethodDescriptor(m.name, m.description, m.requiredPermission, m.superRequired, m.experimental,
                example.input.toString(), example.output?.toString() ?: "{}")
        },
        events = emptyList()
    )

    override suspend fun handleExecute(method: String, params: String, json: JSONObject): CommandResult =
        router.dispatch(method, Json.parseToJsonElement(json.toString()).jsonObject)
}
