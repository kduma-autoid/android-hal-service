package dev.duma.android.hal.contract.buildinfo.ok

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor

/** A plugin living next to the fake HalBuildInfo, so the default [buildInfo] resolves. */
class OkPlugin : HalPlugin {
    override val pluginId = "fake.plugin"
    override val version = 3
    override fun isSupported() = true
    override fun getCapabilities() = emptyList<String>()
    override fun getDescriptor() = PluginDescriptor(pluginId, "Fake", version, capabilities = emptyList(), groups = emptyList())
    override fun initialize(pluginContext: PluginContext) {}
    override suspend fun execute(method: String, params: String) = CommandResult.unsupportedMethod(method)
    override fun setEventCallback(callback: HalPluginEventCallback?) {}
}
