package dev.duma.android.hal.plugins.generic.demo

import dev.duma.android.hal.contract.toInterfaceContract
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/**
 * Definer for a hardware-free `demo` interface used to exercise the interface layer end-to-end
 * (multiple providers, provider selection/order/enable, methods AND events) without any device.
 * Providers: [DemoAlphaPlugin] and [DemoBetaPlugin], both always available.
 */
class DemoInterface : HalPlugin {

    override val pluginId = "interface.demo"
    override val version = 1

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor(
        pluginId = pluginId,
        name = "[Interface] Demo",
        version = version,
        capabilities = emptyList(),
        groups = emptyList(),
        definesInterfaces = listOf(DEMO_CONTRACT)
    )

    override fun initialize(pluginContext: PluginContext) {}

    override suspend fun execute(method: String, params: String): CommandResult =
        CommandResult.unsupportedMethod(method)

    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    companion object {
        val DEMO_CONTRACT = BaseDemoPluginHal.contract.toInterfaceContract()
    }
}
