package dev.duma.android.hal.service.plugin

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.InitializationObserver
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.service.config.PluginSettingsConfig

/**
 * Per-initialize implementation of [PluginContext]. Each plugin gets a context carrying its
 * instance and initialize generation; [ownerPluginId] is still used for EventBus loop protection.
 * Enables inter-plugin communication (execute, events) without auth — internal calls are trusted.
 */
class PluginContextImpl(
    private val ownerPluginId: String,
    private val registry: PluginRegistry,
    private val eventBus: EventBus,
    override val applicationContext: Context,
    private val ownerPlugin: HalPlugin? = null,
    private val initializeGeneration: Long? = null
) : PluginContext, InitializationObserver {

    private fun isCurrent(): Boolean = registry.isContextCurrent(
        ownerPluginId,
        ownerPlugin,
        initializeGeneration
    )

    override suspend fun execute(method: String, params: String): CommandResult {
        return registry.executeOnPlugin(method, params)
    }

    override fun getAvailableCapabilities(): List<String> {
        return registry.allCapabilities()
    }

    override fun hasCapability(capability: String): Boolean {
        return capability in registry.allCapabilities()
    }

    override fun emitEvent(eventName: String, jsonData: String) {
        val identity = registry.currentEmitterIdentity(ownerPluginId, ownerPlugin, initializeGeneration) ?: return
        eventBus.emit(eventName, jsonData, ownerPluginId, identity.sourceId, identity.buildVersionCode)
    }

    override fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit) {
        if (!isCurrent()) return
        val plugin = ownerPlugin
        val generation = initializeGeneration
        eventBus.addPluginListener(
            listenerPluginId = ownerPluginId,
            pattern = pattern,
            // EventBus intentionally has no unregister operation. Gate the callback at delivery
            // time so a listener retained by an old initialize generation cannot receive events for
            // the replacement instance.
            callback = { eventName, jsonData ->
                if (registry.isContextCurrent(ownerPluginId, plugin, generation)) {
                    callback(eventName, jsonData)
                }
            }
        )
    }

    override fun getBooleanSetting(key: String, default: Boolean): Boolean =
        PluginSettingsConfig(applicationContext).getBoolean(ownerPluginId, key, default)

    override fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String): Boolean {
        if (!isCurrent()) return true
        val coordinator = registry.permissions ?: return false
        initializeGeneration?.let { coordinator.usb(ownerPluginId, it, deviceKey, state, attempt) }
        return true
    }

    override suspend fun ensureRuntimePermission(permission: String): PermissionState {
        if (!isCurrent()) return PermissionState.Restricted
        val coordinator = registry.permissions ?: return PermissionState.Unknown
        val generation = initializeGeneration ?: return PermissionState.Restricted
        return coordinator.ensure(ownerPluginId, generation, permission)
    }

    override fun setPluginAvailable(available: Boolean) = setPluginAvailability(
        available, if (available) UnavailableReason.None else UnavailableReason.DeviceNotAttached
    )

    override fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String?) {
        initializeGeneration?.let { registry.permissions?.reason(ownerPluginId, it, if (available) UnavailableReason.None else reason) }
        registry.setPluginAvailability(
            ownerPluginId,
            available,
            ownerPlugin,
            initializeGeneration
        )
    }

    /**
     * How the provider's initialize ended (`IPluginContext.onInitialized`, a Binder thread). Only a
     * failure acts: see [PluginRegistry.onInitializationResult].
     */
    override fun onInitializationResult(success: Boolean, error: String?) {
        registry.onInitializationResult(ownerPluginId, ownerPlugin, initializeGeneration, success, error)
    }

    override suspend fun executeInterface(
        interfaceId: String,
        providerPluginId: String?,
        method: String,
        params: String
    ): CommandResult {
        return registry.executeInterface(interfaceId, providerPluginId, method, params)
    }

    override fun getInterfaceProviders(interfaceId: String): List<String> {
        return registry.getInterfaceProviders(interfaceId).map { it.pluginId }
    }
}
