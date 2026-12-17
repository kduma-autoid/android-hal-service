package dev.duma.android.hal.plugins.sunmi.tms.software

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.tms.software.handler.*
import dev.duma.android.hal.plugins.sunmi.tms.base.BaseTmsPlugin

@HalPluginSpec("sunmi.tms.software", "Sunmi: TMS (Software)", "Installs and uninstalls apps through the Sunmi TMS service.", devices = ["sunmi"], experimental = true)
class SunmiTmsSoftwarePlugin(context: Context? = null) : BaseTmsPlugin(context) {

    override val pluginId = "sunmi.tms.software"
    override val version = 1

    private val softwareHandler by lazy { SoftwareManagerHandler(tmsApi, ::emitEvent) }
    private val packageInfoHandler by lazy { PackageInfoHandler(tmsApi) }

    override fun getCapabilities() = listOf("sunmi.tms.software")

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
            receiver: SunmiTmsSoftwarePlugin.() -> H
        ) = Registration<SunmiTmsSoftwarePlugin, CommandResult>(command, group) { plugin, input ->
            invoke(plugin.receiver(), input)
        }

        private fun nativeRoutes() =
            PackageInfoHandlerHal.routes.map { it.bind { packageInfoHandler } } +
            SoftwareManagerHandlerHal.routes.map { it.bind { softwareHandler } }

        internal val spec = SunmiTmsSoftwarePluginHal.contract.copy(
            methods = nativeRoutes().map { it.command },
            events = SoftwareManagerHandlerHal.contract.events
        )
    }
}
