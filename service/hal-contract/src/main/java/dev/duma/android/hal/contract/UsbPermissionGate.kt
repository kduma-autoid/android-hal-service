package dev.duma.android.hal.contract

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * One active USB device per plugin. The host schedules dialogs across packages, but only the
 * owning package can launch one or check its grant. A legacy host leaves scheduling to us.
 * The host lists missing grants and dispatches a request when the operator selects the device.
 */
class UsbPermissionGate(
    private val context: Context,
    private val owner: PluginContext?,
    private val action: String,
    private val findDevice: () -> UsbDevice?,
    private val onWaiting: () -> Unit = {},
    private val onDenied: () -> Unit = {},
    private val onGranted: () -> Unit,
) {
    private val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val session = UUID.randomUUID().toString()
    private var current: UsbDevice? = null
    private var state = PermissionState.NotApplicable
    private var pending: Request? = null
    private var closed = false

    val blocked: Boolean
        @Synchronized get() = current != null && state != PermissionState.Granted

    private data class Request(val generation: Int, val attempt: String)

    private fun matches(device: UsbDevice): Boolean =
        current?.deviceName == device.deviceName && current?.deviceId == device.deviceId

    /** True if the caller can open the device immediately. Duplicate discoveries do not re-prompt. */
    @Synchronized
    fun observe(device: UsbDevice): Boolean {
        if (closed) return false
        if (!matches(device)) {
            reset()
            current = device
        }
        if (usb.hasPermission(device)) {
            granted(device)
            return true
        }
        if (state == PermissionState.NotApplicable || state == PermissionState.Granted) {
            waiting()
            if (owner?.reportUsbPermission(device.deviceName, state) != true) {
                request(device.deviceName, "")
            }
        }
        return false
    }

    private fun waiting() {
        state = PermissionState.Missing
        onWaiting()
        owner?.setPluginAvailability(false, UnavailableReason.UsbPermissionPending)
    }

    /** An explicit retry supersedes the unanswered attempt. Never reuse its PendingIntent. */
    @Synchronized
    fun request(deviceKey: String, attempt: String): Boolean {
        val device = attached(deviceKey) ?: return false
        if (usb.hasPermission(device)) {
            // A grant may have arrived between dispatch and this call. Always finish this turn.
            if (granted(device, attempt)) onGranted()
            else owner?.reportUsbPermission(deviceKey, PermissionState.Granted, attempt)
            return true
        }
        if (pending?.attempt == attempt) return true
        val request = Request(nextGeneration.incrementAndGet(), attempt)
        pending = request
        if (state != PermissionState.Missing) waiting()
        val intent = Intent(action).setPackage(context.packageName)
            .putExtra("session", session).putExtra("generation", request.generation)
        // The system fills in EXTRA_DEVICE and EXTRA_PERMISSION_GRANTED.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return try {
            usb.requestPermission(device, PendingIntent.getBroadcast(context, request.generation, intent, flags))
            true
        } catch (_: RuntimeException) {
            pending = null
            state = PermissionState.Restricted
            owner?.setPluginAvailability(false, UnavailableReason.DriverError)
            false
        }
    }

    /** Reconcile an external grant or a missing broadcast without opening another dialog. */
    @Synchronized
    fun refresh(deviceKey: String) {
        val device = attached(deviceKey) ?: return
        if (usb.hasPermission(device)) {
            if (granted(device)) onGranted()
        } else if (state == PermissionState.Granted) {
            observe(device)
        }
    }

    private fun attached(key: String): UsbDevice? {
        if (closed || current?.deviceName != key) return null
        val device = findDevice()
        if (device == null || !matches(device)) {
            reset()
            return null
        }
        return device
    }

    @Synchronized
    fun onResult(device: UsbDevice, intent: Intent) {
        val request = pending ?: return
        if (intent.action != action || intent.getStringExtra("session") != session ||
            intent.getIntExtra("generation", -1) != request.generation || !matches(device)
        ) return
        val attached = attached(device.deviceName) ?: return
        if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && usb.hasPermission(attached)) {
            if (granted(attached)) onGranted()
        } else {
            pending = null
            state = PermissionState.Denied
            owner?.setPluginAvailability(false, UnavailableReason.UsbPermissionDenied)
            owner?.reportUsbPermission(device.deviceName, state, request.attempt)
            onDenied()
        }
    }

    private fun granted(device: UsbDevice, attempt: String = pending?.attempt.orEmpty()): Boolean {
        if (state == PermissionState.Granted) return false
        pending = null
        state = PermissionState.Granted
        owner?.reportUsbPermission(device.deviceName, state, attempt)
        return true
    }

    @Synchronized
    fun reset(device: UsbDevice? = null) {
        val previous = current ?: return
        if (device != null && !matches(device)) return
        current = null
        pending = null
        state = PermissionState.NotApplicable
        owner?.reportUsbPermission(previous.deviceName, state)
        owner?.setPluginAvailability(false, UnavailableReason.DeviceNotAttached)
    }

    @Synchronized
    fun close() {
        closed = true
        reset()
    }

    companion object {
        private val nextGeneration = AtomicInteger()
    }
}
