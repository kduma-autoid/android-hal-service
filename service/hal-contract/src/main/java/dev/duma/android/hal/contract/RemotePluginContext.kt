package dev.duma.android.hal.contract

import android.content.Context
import android.os.IBinder
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    // Missing endpoint (old Binder replies null) is the only signal to fall back to a local
    // prompt. Losing contact with a coordinator must never start a second dialog.
    private val permissionHost by lazy {
        try {
            binder.permissionHost
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    /** An unavailable host is not a legacy host. Suppress uncoordinated prompts on IPC failure. */
    val supportsPermissions: Boolean
        get() = try { permissionHost != null } catch (_: Exception) { true }

    override fun setPluginAvailability(available: Boolean, reason: UnavailableReason, message: String?) {
        try {
            permissionHost?.setPluginAvailability(available, reason.name, message) ?: setPluginAvailable(available)
        } catch (_: Exception) {
            setPluginAvailable(available)
        }
    }

    override fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String): Boolean = try {
        permissionHost?.reportUsbPermission(deviceKey, state.name, attempt) ?: false
    } catch (_: Exception) {
        true
    }

    override suspend fun ensureRuntimePermission(permission: String): PermissionState = withContext(Dispatchers.IO) {
        val host = try {
            permissionHost ?: return@withContext PermissionState.Unknown
        } catch (_: Exception) {
            return@withContext PermissionState.Restricted
        }
        val result = CompletableDeferred<PermissionState>()
        val callback = object : IPermissionResult.Stub() {
            override fun complete(state: String?) {
                // Only a missing endpoint authorizes legacy local prompts. An unfamiliar v4+
                // reply must not let a camera plugin start a second Android dialog.
                val decoded = PermissionState.fromWire(state)
                result.complete(if (decoded == PermissionState.Unknown) PermissionState.Restricted else decoded)
            }
        }
        val endpoint = host.asBinder()
        val death = IBinder.DeathRecipient { result.complete(PermissionState.Restricted) }
        try {
            endpoint.linkToDeath(death, 0)
        } catch (_: RemoteException) {
            return@withContext PermissionState.Restricted
        }
        try {
            try {
                host.ensureRuntimePermission(permission, callback)
            } catch (_: Exception) {
                return@withContext PermissionState.Restricted
            }
            // The calling operation owns its timeout. Losing HAL ends the wait immediately.
            result.await()
        } finally {
            runCatching { endpoint.unlinkToDeath(death, 0) }
            if (!result.isCompleted) runCatching { host.cancelRuntimePermission(callback) }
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

    override fun emitEvent(eventName: String, jsonData: String) {
        // Not supported in remote context
    }

    override fun onEvent(pattern: String, callback: (eventName: String, jsonData: String) -> Unit) {
        // Not supported in remote context
    }
}
