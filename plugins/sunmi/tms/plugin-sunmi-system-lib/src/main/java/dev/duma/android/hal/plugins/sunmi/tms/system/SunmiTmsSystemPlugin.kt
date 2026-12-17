package dev.duma.android.hal.plugins.sunmi.tms.system

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.tms.system.handler.*
import dev.duma.android.hal.plugins.sunmi.tms.base.BaseTmsPlugin

@HalPluginSpec("sunmi.tms.system", "Sunmi: TMS (System)", "System settings, system UI and OTA update events through the Sunmi TMS service.", devices = ["sunmi"], experimental = true)
class SunmiTmsSystemPlugin(context: Context? = null) : BaseTmsPlugin(context) {

    override val pluginId = "sunmi.tms.system"
    override val version = 1

    private val systemHandler by lazy { SystemManagerHandler(tmsApi, ::emitEvent) }
    private val systemUiHandler by lazy { SystemUiManagerHandler(tmsApi) }

    override fun getCapabilities() = listOf("sunmi.tms.system")

    private val registry by lazy {
        Registry(this, nativeRoutes(), { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, development = BuildConfig.WITH_EXPERIMENTAL,
            report = { java.util.logging.Logger.getLogger(pluginId).warning(it.toString()) },
            defaultPolicy = ExecutionPolicy { guardedExecute(it) })
    }

    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities()).let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    companion object {
        private fun <H> Registration<H, CommandResult>.bind(
            receiver: SunmiTmsSystemPlugin.() -> H
        ) = Registration<SunmiTmsSystemPlugin, CommandResult>(command, group) { plugin, input ->
            invoke(plugin.receiver(), input)
        }

        private fun nativeRoutes() =
            SystemManagerHandlerHal.routes.map { it.bind { systemHandler } } +
            SystemUiManagerHandlerHal.routes.map { it.bind { systemUiHandler } }

        internal val spec = SunmiTmsSystemPluginHal.contract.copy(
            methods = nativeRoutes().map { it.command },
            events = SystemManagerHandlerHal.contract.events
        )
    }
}
