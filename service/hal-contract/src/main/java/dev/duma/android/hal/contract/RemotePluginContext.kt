package dev.duma.android.hal.contract

import android.content.Context
import android.os.RemoteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * PluginContext implementation for out-of-process plugins.
 * Delegates execute/capability queries to IPluginContext binder (IPC back to hal-service).
 * Event methods (emitEvent/onEvent) are no-ops — not supported in remote context.
 * applicationContext is from the local (bundle APK) process.
 */
class RemotePluginContext(
    private val binder: IPluginContext,
    override val applicationContext: Context
) : PluginContext {

    override suspend fun execute(method: String, params: String): CommandResult {
        return withContext(Dispatchers.IO) {
            try {
                binder.execute(method, params)
            } catch (e: RemoteException) {
                CommandResult.unavailable("hal-service connection lost")
            }
        }
    }

    override fun getAvailableCapabilities(): List<String> {
        return try {
            binder.availableCapabilities
        } catch (e: RemoteException) {
            emptyList()
        }
    }

    override fun hasCapability(capability: String): Boolean {
        return try {
            binder.hasCapability(capability)
        } catch (e: RemoteException) {
            false
        }
    }

    override fun setPluginAvailable(available: Boolean) {
        try {
            // Appended to the AIDL interface: a host built against the previous interface may
            // reject the transaction. Availability is advisory, so that degrades to a no-op.
            binder.setPluginAvailable(available)
        } catch (e: Exception) {
            // hal-service gone or too old to support availability — it then treats us as available.
            // Some old Binder implementations surface an unsupported transaction as a runtime exception.
        }
    }

    /**
     * Tells HAL how this initialize ended (see [InitializationObserver]). Call it at most once per
     * initialize, and never from a lock a Binder call back into this process could need. A failure is
     * reported BEFORE any `setPluginAvailable(false)`: an older HAL ignores the unknown transaction and
     * then still gets today's availability signal. Advisory like [setPluginAvailable]: a HAL that is gone
     * or too old to know the transaction makes it a no-op.
     */
    fun reportInitialized(success: Boolean, error: String?) {
        try {
            binder.onInitialized(success, error)
        } catch (e: Exception) {
            // hal-service gone or built before onInitialized: it counts the plugin as initialized.
        }
    }

    override fun getBooleanSetting(key: String, default: Boolean): Boolean = try {
        binder.getSetting(key)?.toBooleanStrictOrNull() ?: default
    } catch (e: Exception) {
        default
    }

    override fun setNotices(notices: List<PluginNotice>) {
        try {
            // Appended to the AIDL interface: a host built before notices rejects or ignores it.
            binder.setNoticesJson(Json.encodeToString(notices))
        } catch (e: Exception) {
            // hal-service gone or too old to show notices.
        }
    }

    override fun emitEvent(eventName: String, jsonData: String) {
        // Not supported in remote context
    }

    override fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit) {
        // Not supported in remote context
    }
}
