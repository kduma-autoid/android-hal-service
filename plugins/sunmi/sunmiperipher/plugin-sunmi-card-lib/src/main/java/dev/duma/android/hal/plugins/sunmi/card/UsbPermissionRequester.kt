package dev.duma.android.hal.plugins.sunmi.card

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * USB permission handling for the card reader (one USB device).
 *
 * - **Unanswered requests.** When several plugins ask at the same moment, the system shows one dialog
 *   and the other requests never get an answer. While a request is out, this polls the permission every
 *   [pollMs], reports a grant whatever produced it, and asks again after [retryMs] without an answer.
 * - **Refusal.** An explicit "no" is not repeated until the device is re-attached ([reset]).
 * - **Startup.** Built-in plugins initialize before plugin bundles are discovered, and a bundle serving
 *   the same plugin displaces the built-in a moment later. [requestAfterStartup] waits [startupDelayMs]
 *   first, so the displaced copy does not leave a permission dialog for its app on screen.
 *
 * The plugin keeps its own receiver for [action] and passes the result to [onResult]. [onGranted] may
 * run more than once for one grant (from the broadcast and from polling), so it must be idempotent.
 */
internal class UsbPermissionRequester(
    private val context: Context,
    /** Broadcast action of the permission result; unique per plugin. */
    val action: String,
    private val scope: CoroutineScope,
    private val tag: String,
    private val findDevice: () -> UsbDevice?,
    private val pollMs: Long = 2_000L,
    private val retryMs: Long = 60_000L,
    private val startupDelayMs: Long = 5_000L,
    private val onGranted: () -> Unit,
) {
    private val usbManager: UsbManager?
        get() = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val lock = Any()
    /** Guarded by [lock]. */
    private var watch: Job? = null
    @Volatile private var pending = false
    @Volatile private var requestedAt = 0L
    @Volatile private var closed = false

    /** The user refused; not asked again automatically until [reset]. */
    @Volatile var denied = false
        private set

    fun hasPermission(): Boolean = findDevice()?.let { usbManager?.hasPermission(it) } == true


    /** Automatic request: skipped while one is out or after a refusal. */
    fun request(dev: UsbDevice) {
        val usb = usbManager ?: return
        if (closed || denied || pending) return
        pending = true
        requestedAt = SystemClock.elapsedRealtime()
        Log.i(tag, "requesting USB permission for ${dev.deviceName}")
        val intent = Intent(action).setPackage(context.packageName)
        // The system fills in EXTRA_DEVICE / EXTRA_PERMISSION_GRANTED, so the intent must be mutable.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(dev, PendingIntent.getBroadcast(context, 0, intent, flags))
        watch()
    }

    /** Requests after [startupDelayMs] if the device is still there without permission; see the class doc. */
    fun requestAfterStartup() {
        scope.launch {
            delay(startupDelayMs)
            val dev = findDevice() ?: return@launch
            if (usbManager?.hasPermission(dev) == true) onGranted() else request(dev)
        }
    }


    /** Result broadcast for [action]. */
    fun onResult(granted: Boolean) {
        pending = false
        if (granted) {
            Log.i(tag, "USB permission granted")
            onGranted()
        } else {
            Log.i(tag, "USB permission denied; not asking again until the device is re-attached")
            denied = true
        }
    }

    /** Device detached: forget the refusal and stop watching. */
    fun reset() {
        cancelWatch()
        pending = false
        denied = false
    }

    fun close() {
        closed = true
        cancelWatch()
    }

    private fun cancelWatch() {
        synchronized(lock) {
            watch?.cancel()
            watch = null
        }
    }

    private fun watch() {
        synchronized(lock) {
            if (closed || watch?.isActive == true) return
            watch = scope.launch {
                while (isActive) {
                    delay(pollMs)
                    val dev = findDevice() ?: break
                    if (usbManager?.hasPermission(dev) == true) {
                        pending = false
                        onGranted()
                        break
                    }
                    if (denied) break
                    if (pending && SystemClock.elapsedRealtime() - requestedAt >= retryMs) {
                        Log.w(tag, "USB permission request got no answer; asking again")
                        pending = false
                        request(dev)
                    }
                }
            }
        }
    }
}
