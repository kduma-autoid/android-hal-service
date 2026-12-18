package dev.duma.android.hal.contract

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    private val onRequestFailed: () -> Unit = {},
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

    private data class Request(val generation: Int, val attempt: String, val started: Long = SystemClock.uptimeMillis())

    // A standalone embedded app or an old HAL has no coordinator. Serialize its local prompts
    // within this process and yield to the next reader before retrying an unanswered request.
    private var localTurn: Runnable? = null

    private fun enqueueLocal(retryOf: Request? = null) {
        if (localTurn != null) return
        val turn = object : Runnable {
            override fun run() = pollLocal(this, retryOf)
        }
        localTurn = turn
        if (LocalUsbQueue.add(turn)) turn.run()
    }

    private fun stopLocal() {
        val turn = localTurn ?: return
        localTurn = null
        LocalUsbQueue.remove(turn)
    }

    @Synchronized
    private fun pollLocal(turn: Runnable, retryOf: Request?) {
        if (localTurn !== turn) return
        val key = current?.deviceName ?: return
        // Until our next turn, a late refusal still belongs to the last unanswered prompt.
        if (pending === retryOf) pending = null
        val outstanding = pending
        if (outstanding == null) {
            if (!request(key, "")) return
        } else {
            refresh(key)
            if (localTurn !== turn) return
            if (SystemClock.uptimeMillis() - outstanding.started >= LOCAL_TIMEOUT_MS) {
                stopLocal()
                if (owner?.reportUsbPermission(key, state) != true) enqueueLocal(outstanding)
                return
            }
        }
        if (localTurn === turn) LocalUsbQueue.pollLater(turn)
    }

    /** Keep a visible dialog across a change of host, but never send the old host's attempt id. */
    @Synchronized
    fun hostChanged(managed: Boolean) {
        val key = current?.deviceName ?: return
        stopLocal()
        pending = pending?.copy(attempt = "")
        refresh(key)
        if (!managed && state == PermissionState.Missing && owner?.reportUsbPermission(key, state) != true) {
            enqueueLocal()
        }
    }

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
                enqueueLocal()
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
        if (attempt.isNotEmpty()) stopLocal()
        val outstanding = pending
        if (outstanding?.attempt == attempt) return true
        if (outstanding != null && outstanding.attempt.isEmpty() &&
            SystemClock.uptimeMillis() - outstanding.started < LOCAL_TIMEOUT_MS
        ) {
            // A new coordinator can adopt the existing local dialog instead of opening a second.
            pending = outstanding.copy(attempt = attempt)
            return true
        }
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
            stopLocal()
            state = PermissionState.Restricted
            owner?.setPluginAvailability(false, UnavailableReason.DriverError)
            onRequestFailed()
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
            stopLocal()
            state = PermissionState.Denied
            owner?.setPluginAvailability(false, UnavailableReason.UsbPermissionDenied)
            owner?.reportUsbPermission(device.deviceName, state, request.attempt)
            onDenied()
        }
    }

    private fun granted(device: UsbDevice, attempt: String = pending?.attempt.orEmpty()): Boolean {
        if (state == PermissionState.Granted) return false
        pending = null
        stopLocal()
        state = PermissionState.Granted
        owner?.reportUsbPermission(device.deviceName, state, attempt)
        return true
    }

    @Synchronized
    fun reset(device: UsbDevice? = null) {
        val previous = current ?: return
        if (device != null && !matches(device)) return
        stopLocal()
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
        private const val LOCAL_TIMEOUT_MS = 60_000L
        private val nextGeneration = AtomicInteger()
    }
}

/** Queue operations never call another gate under a lock. The next gate runs on the main loop. */
private object LocalUsbQueue {
    private val main = Handler(Looper.getMainLooper())
    private val turns = linkedSetOf<Runnable>()

    @Synchronized
    fun add(turn: Runnable): Boolean = turns.add(turn) && turns.size == 1

    @Synchronized
    fun remove(turn: Runnable) {
        main.removeCallbacks(turn)
        val active = turns.firstOrNull() === turn
        turns.remove(turn)
        if (active) turns.firstOrNull()?.let { main.post(it) }
    }

    fun pollLater(turn: Runnable) {
        main.postDelayed(turn, 2_000L)
    }
}
