package dev.duma.android.hal.plugins.generic

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.toInterfaceContract
import dev.duma.android.hal.interfaces.light
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/**
 * Definer for the `light` interface — the unified indicator-light control surface shared by the
 * built-in status light (`sunmi.tms.led`, CPad) and the external status light (`sunmi.statuslight`).
 *
 * This plugin only *registers* the contract (it provides no hardware and exposes no capabilities);
 * providers opt in via [dev.duma.android.hal.contract.InterfaceBinding]. Because the interface must
 * be explicitly registered, its methods are callable only while this definer is loaded.
 *
 * Mirrors the client-side `ILight` / `LightCapabilities` surface so a client can drive `light.*`
 * directly instead of hand-rolling a per-backend facade.
 */
class LightInterface : HalPlugin {

    override val pluginId = "interface.light"
    override val version = 1

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor(
        pluginId = pluginId,
        name = "[Interface] Light",
        version = version,
        capabilities = emptyList(),
        groups = emptyList(),
        definesInterfaces = listOf(LIGHT_CONTRACT)
    )

    override fun initialize(pluginContext: PluginContext) {}

    // Never routed here — interface methods run on the resolved provider plugin.
    override suspend fun execute(method: String, params: String): CommandResult =
        CommandResult.unsupportedMethod(method)

    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    companion object {
        val LIGHT_CONTRACT = light.toInterfaceContract()
    }
}
