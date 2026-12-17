package dev.duma.android.hal.plugins.generic

import dev.duma.android.hal.contract.toInterfaceContract
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/**
 * Definer for the `printer` interface — the unified printing surface that replaces the hardcoded
 * generic printer wrapper. Providers (e.g. `sunmi.printerx.printer`) opt in via
 * [dev.duma.android.hal.contract.InterfaceBinding] and advertise, per feature, which command formats
 * they actually support.
 *
 * This plugin only *registers* the contract (no hardware, no capabilities); its methods are callable
 * only while this definer is loaded.
 */
class PrinterInterface : HalPlugin {

    override val pluginId = "interface.printer"
    override val version = 1

    override fun isSupported(): Boolean = true

    override fun getCapabilities(): List<String> = emptyList()

    override fun getDescriptor(): PluginDescriptor = PluginDescriptor(
        pluginId = pluginId,
        name = "[Interface] Printer",
        version = version,
        capabilities = emptyList(),
        groups = emptyList(),
        definesInterfaces = listOf(PRINTER_CONTRACT)
    )

    override fun initialize(pluginContext: PluginContext) {}

    // Never routed here — interface methods run on the resolved provider plugin.
    override suspend fun execute(method: String, params: String): CommandResult =
        CommandResult.unsupportedMethod(method)

    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    companion object {
        val PRINTER_CONTRACT = dev.duma.android.hal.interfaces.printer.toInterfaceContract()
    }
}
