package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import android.content.Context
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.PluginContext

/**
 * [PluginContext] of one plugin for one initialize generation. Once the plugin is disposed (or re-initialized
 * with a newer generation) every mutating call becomes a no-op and execute calls fail with `unavailable`, so a
 * plugin that kept a stale context around cannot affect the replacement instance.
 */
internal class EmbeddedPluginContext(
    private val host: EmbeddedPluginHost,
    private val entry: HostedEntry,
    private val generation: Long,
) : PluginContext {

    override val applicationContext: Context get() = host.appContext

    private fun isCurrent() = entry.activeGeneration == generation

    override suspend fun execute(method: String, params: String): CommandResult {
        if (!isCurrent()) return stale()
        return host.dispatch(method, params, null, CallerRef(entry, generation)).result
    }

    override suspend fun executeInterface(
        interfaceId: String,
        providerPluginId: String?,
        method: String,
        params: String,
    ): CommandResult {
        if (!isCurrent()) return stale()
        // Same path as execute(): the interface is implied by the method, but a caller naming an interface the
        // method does not belong to is a caller error, as it would be to HAL.
        val owner = host.interfaceOfMethod(method)
        if (owner != null && owner != interfaceId) {
            return CommandResult.badRequest("Method '$method' belongs to interface '$owner', not '$interfaceId'")
        }
        return host.dispatchInterface(interfaceId, providerPluginId, method, params, CallerRef(entry, generation)).result
    }

    override fun getAvailableCapabilities(): List<String> = host.availableCapabilities()

    override fun hasCapability(capability: String): Boolean = capability in host.availableCapabilities()

    override fun emitEvent(eventName: String, jsonData: String) = host.emitEvent(entry, generation, eventName, jsonData)

    override fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit) =
        host.addListener(entry, generation, pattern, callback)

    override fun setPluginAvailable(available: Boolean) = setPluginAvailability(
        available, if (available) UnavailableReason.None else UnavailableReason.DeviceNotAttached,
    )

    override fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String?) {
        host.setAvailabilityFrom(entry, generation, available)
        synchronized(entry.usbStates) {
            if (!isCurrent()) return
            entry.reason = reason
            entry.permissions?.availability(available, reason, message)
        }
    }

    override fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String): Boolean {
        synchronized(entry.usbStates) {
            if (!isCurrent()) return true
            if (state == PermissionState.NotApplicable) entry.usbStates.remove(deviceKey)
            else entry.usbStates[deviceKey] = state
            val observer = entry.permissions ?: return false
            observer.usb(deviceKey, state, attempt)
            return true
        }
    }

    override suspend fun ensureRuntimePermission(permission: String): PermissionState {
        if (!isCurrent()) return PermissionState.Restricted
        return entry.permissions?.ensure(permission) ?: PermissionState.Unknown
    }

    override fun getBooleanSetting(key: String, default: Boolean): Boolean = host.booleanSetting(entry.pluginId, key, default)

    override fun getInterfaceProviders(interfaceId: String): List<String> = host.interfaceProviderIds(interfaceId)

    private fun stale() = CommandResult.unavailable("Plugin context of '${entry.pluginId}' is no longer active")
}
