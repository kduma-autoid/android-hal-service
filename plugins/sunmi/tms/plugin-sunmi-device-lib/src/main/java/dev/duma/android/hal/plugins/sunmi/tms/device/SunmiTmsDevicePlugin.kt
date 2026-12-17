package dev.duma.android.hal.plugins.sunmi.tms.device

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.content.Context
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.plugins.sunmi.tms.device.handler.*
import dev.duma.android.hal.plugins.sunmi.tms.base.BaseTmsPlugin

@HalPluginSpec("sunmi.tms.device", "Sunmi: TMS (Device)", "Device information and management through the Sunmi TMS service, including location events. Needs a Sunmi device with TMS installed.", devices = ["sunmi"])
class SunmiTmsDevicePlugin(context: Context? = null) : BaseTmsPlugin(context) {

    override val pluginId = "sunmi.tms.device"
    override val version = 1

    private val deviceInfoHandler by lazy { DeviceInfoHandler(tmsApi) }
    private val deviceManagerHandler by lazy { DeviceManagerHandler(tmsApi) }
    private val deviceRunningInfoHandler by lazy { DeviceRunningInfoHandler(tmsApi, ::emitEvent) }

    override fun getCapabilities() = listOf("sunmi.tms.device")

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
            receiver: SunmiTmsDevicePlugin.() -> H
        ) = Registration<SunmiTmsDevicePlugin, CommandResult>(command, group) { plugin, input ->
            invoke(plugin.receiver(), input)
        }

        private fun nativeRoutes() =
            DeviceInfoHandlerHal.routes.map { it.bind { deviceInfoHandler } } +
            DeviceManagerHandlerHal.routes.map { it.bind { deviceManagerHandler } } +
            DeviceRunningInfoHandlerHal.routes.map { it.bind { deviceRunningInfoHandler } }

        internal val spec = SunmiTmsDevicePluginHal.contract.copy(
            methods = nativeRoutes().map { it.command },
            events = DeviceRunningInfoHandlerHal.contract.events
        )
    }
}
