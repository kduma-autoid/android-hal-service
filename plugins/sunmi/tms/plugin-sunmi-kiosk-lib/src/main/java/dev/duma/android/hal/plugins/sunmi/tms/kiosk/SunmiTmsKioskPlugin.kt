package dev.duma.android.hal.plugins.sunmi.tms.kiosk

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.sunmi.tms.kiosk.handler.*
import dev.duma.android.hal.plugins.sunmi.tms.base.BaseTmsPlugin

@HalPluginSpec("sunmi.tms.kiosk", "Sunmi: TMS (Kiosk)", "Kiosk mode and certificate management through the Sunmi TMS service.", devices = ["sunmi"], experimental = true)
class SunmiTmsKioskPlugin(context: Context? = null) : BaseTmsPlugin(context) {

    override val pluginId = "sunmi.tms.kiosk"
    override val version = 1

    private val kioskHandler by lazy { KioskManagerHandler(tmsApi) }
    private val certificateHandler by lazy { CertificateManagerHandler(tmsApi) }

    override fun getCapabilities() = listOf("sunmi.tms.kiosk")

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
            receiver: SunmiTmsKioskPlugin.() -> H
        ) = Registration<SunmiTmsKioskPlugin, CommandResult>(command, group) { plugin, input ->
            invoke(plugin.receiver(), input)
        }

        private fun nativeRoutes() =
            CertificateManagerHandlerHal.routes.map { it.bind { certificateHandler } } +
            KioskManagerHandlerHal.routes.map { it.bind { kioskHandler } }

        internal val spec = SunmiTmsKioskPluginHal.contract.copy(
            methods = nativeRoutes().map { it.command }
        )
    }
}
