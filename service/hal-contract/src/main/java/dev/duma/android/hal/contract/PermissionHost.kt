package dev.duma.android.hal.contract

import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * HAL side, scoped to one initialize. A first-use request waits for user input asynchronously,
 * never occupying a Binder thread. Cancelling a scan removes only its own waiter.
 */
internal class PermissionHost(private val context: PluginContext) : IPermissionHost.Stub() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = ConcurrentHashMap<IBinder, Job>()

    override fun setPluginAvailability(available: Boolean, reason: String, message: String?) {
        val decoded = UnavailableReason.entries.firstOrNull { it.name == reason } ?: UnavailableReason.DriverError
        context.setPluginAvailability(available, decoded, message)
    }

    override fun reportUsbPermission(deviceKey: String, state: String, attempt: String): Boolean =
        context.reportUsbPermission(deviceKey, PermissionState.fromWire(state), attempt)

    override fun ensureRuntimePermission(permission: String, callback: IPermissionResult) {
        val key = callback.asBinder()
        val request = scope.launch(start = CoroutineStart.LAZY) {
            val result = try {
                context.ensureRuntimePermission(permission)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PermissionState.Restricted
            }
            runCatching { callback.complete(result.name) }
        }
        requests.put(key, request)?.cancel()
        request.invokeOnCompletion { cause ->
            requests.remove(key, request)
            if (cause != null) runCatching { callback.complete(PermissionState.Missing.name) }
        }
        request.start()
    }

    override fun cancelRuntimePermission(callback: IPermissionResult) {
        requests.remove(callback.asBinder())?.cancel()
    }

    fun close() = scope.cancel()
}
