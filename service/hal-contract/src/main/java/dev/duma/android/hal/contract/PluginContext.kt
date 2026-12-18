package dev.duma.android.hal.contract

import android.content.Context

/**
 * Context passed to in-process plugins during initialization.
 * Enables inter-plugin communication: executing commands on other plugins,
 * emitting events, and listening for events from other plugins.
 * Out-of-process (AIDL) plugins do not receive PluginContext.
 */
interface PluginContext {
    suspend fun execute(method: String, params: String): CommandResult
    fun getAvailableCapabilities(): List<String>
    fun hasCapability(capability: String): Boolean
    fun emitEvent(eventName: String, jsonData: String)
    fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit)
    val applicationContext: Context

    /**
     * Dynamically declares whether the owning plugin's capabilities are currently active
     * (routable and advertised in system.status / system.describe). Plugins that depend on
     * hot-pluggable or runtime-detected hardware call this from [HalPlugin.initialize] and from
     * hardware callbacks. Capabilities default to available once registered.
     *
     * In-process (built-in) and out-of-process (AIDL) plugins may use this. A host compiled against
     * the older AIDL contract may ignore the request, as may a dead host connection.
     */
    fun setPluginAvailable(available: Boolean) {}

    /** Keep availability and diagnostics separate. An old host still receives availability. */
    fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String? = null) =
        setPluginAvailable(available)

    /**
     * Report an attached device (its UsbDevice.deviceName), a result for [attempt], or removal
     * (NotApplicable). Only false authorizes the legacy, plugin-local permission flow.
     */
    fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String = ""): Boolean = false

    /** Await a declared permission on first use. Unknown means this host lacks the coordinator. */
    suspend fun ensureRuntimePermission(permission: String): PermissionState = PermissionState.Unknown

    /**
     * Executes a method of a registered [InterfaceContract], routing to a specific provider when
     * [providerPluginId] is given, otherwise to the interface's default provider. Fails if the
     * interface is not registered or has no available provider.
     *
     * Default falls back to [execute] (ignoring provider selection) for contexts that do not
     * support interface routing.
     */
    suspend fun executeInterface(
        interfaceId: String,
        providerPluginId: String?,
        method: String,
        params: String
    ): CommandResult = execute(method, params)

    /**
     * Stored value of one of the owning plugin's [HalPlugin.getSettings], or [default] when the user
     * never changed it (or the context doesn't persist settings).
     */
    fun getBooleanSetting(key: String, default: Boolean): Boolean = default

    /** Plugin ids currently providing [interfaceId], preferred first. Empty when unsupported. */
    fun getInterfaceProviders(interfaceId: String): List<String> = emptyList()
}
