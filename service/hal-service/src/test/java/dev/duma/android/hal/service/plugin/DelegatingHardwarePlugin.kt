package dev.duma.android.hal.service.plugin

import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.IPluginEventCallback

/**
 * A Binder that forwards every transaction to [inner] (a real `PluginServiceWrapper`), so a test can
 * observe or alter exactly the transactions it cares about: override the one method, call `super`.
 * It stands for "the provider process" as the registry's real binding sees it.
 */
open class DelegatingHardwarePlugin(protected val inner: IHardwarePlugin) : IHardwarePlugin.Stub() {
    override fun getPermissionController(): dev.duma.android.hal.contract.IPermissionController? = inner.permissionController
    override fun getPluginId(): String = inner.pluginId
    override fun getVersion(): Int = inner.version
    override fun isSupported(): Boolean = inner.isSupported
    override fun getCapabilities(): List<String> = inner.capabilities
    override fun execute(method: String, jsonParams: String): CommandResult = inner.execute(method, jsonParams)
    override fun getDescriptorJson(): String = inner.descriptorJson
    override fun registerEventCallback(callback: IPluginEventCallback) = inner.registerEventCallback(callback)
    override fun unregisterEventCallback(callback: IPluginEventCallback) = inner.unregisterEventCallback(callback)
    override fun initialize(context: IPluginContext) = inner.initialize(context)
    override fun getSettingsJson(): String? = inner.settingsJson
    override fun onSettingChanged(key: String, value: Boolean) = inner.onSettingChanged(key, value)
    override fun getKeyboardFilterRulesJson(): String? = inner.keyboardFilterRulesJson
    override fun getMetadataJson(): String? = inner.metadataJson
    override fun getContractVersion(): Int = inner.contractVersion
    override fun executePayload(method: String, params: HalPayload?): HalResponse = inner.executePayload(method, params)
    override fun releaseForHandover(timeoutMs: Long): Int = inner.releaseForHandover(timeoutMs)
}
