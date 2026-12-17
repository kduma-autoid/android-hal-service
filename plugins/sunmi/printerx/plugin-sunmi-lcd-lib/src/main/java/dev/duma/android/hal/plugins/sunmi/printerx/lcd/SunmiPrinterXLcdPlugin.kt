package dev.duma.android.hal.plugins.sunmi.printerx.lcd

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.printerx.lcd.handler.*
import dev.duma.android.hal.plugins.sunmi.printerx.sdk.BasePrinterXPlugin
import org.json.JSONObject

@HalPluginSpec("sunmi.printerx.lcd", "Sunmi: LCD", "Shows text on the small customer LCD of Sunmi devices that have one.", devices = ["sunmi"])
class SunmiPrinterXLcdPlugin(context: Context? = null) : BasePrinterXPlugin(context) {

    override val pluginId = "sunmi.printerx.lcd"
    override val version = 1

    private val lcdHandler by lazy { LcdApiHandler() }

    override fun getCapabilities() = listOf("sunmi.printerx.lcd")


    private val registry by lazy {
        val routes = nativeRoutes()
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = BuildConfig.WITH_EXPERIMENTAL,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) },
            defaultPolicy = ExecutionPolicy { guardedExecute(it) },
            policies = mapOf("async" to ExecutionPolicy.direct()))
    }

    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    companion object {
        private fun <H> Registration<H, CommandResult>.bind(
            receiver: SunmiPrinterXLcdPlugin.() -> H
        ) = Registration<SunmiPrinterXLcdPlugin, CommandResult>(command, group) { plugin, params ->
            invoke(plugin.receiver(), params)
        }

        private fun nativeRoutes() =
            LcdApiHandlerHal.routes.map { it.bind { lcdHandler } }

        internal val spec = SunmiPrinterXLcdPluginHal.contract.copy(methods = nativeRoutes().map { it.command })
    }

    override suspend fun handleExecute(method: String, params: String, json: JSONObject): CommandResult =
        registry.dispatch(method, Json.parseToJsonElement(json.toString()).jsonObject)
}
