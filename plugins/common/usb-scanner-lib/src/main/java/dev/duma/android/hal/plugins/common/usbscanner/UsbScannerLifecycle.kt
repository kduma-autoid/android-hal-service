package dev.duma.android.hal.plugins.common.usbscanner

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A scanner error with a stable [code]; [ScannerEvents.failure] types it for clients. */
open class ScannerException(val code: String, message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Thrown by [UsbScannerLifecycle.Connector.connect] when the scanner is leaving the bus to come back under another identity
 * (a USB mode switch): not an error. The lifecycle reports CONNECTING meanwhile and looks for it again on its return, or
 * after [timeoutMs].
 */
class Reenumerating(val timeoutMs: Long) : ScannerException("reenumerating", "The scanner is changing its USB identity")

/**
 * Thrown by [UsbScannerLifecycle.Connector.connect] for a failure its owner has already reported: the lifecycle reports
 * ERROR, but no second error event.
 */
class ReportedFailure(cause: Throwable) :
    ScannerException((cause as? ScannerException)?.code ?: "connect_failed", cause.message ?: "Could not open the scanner", cause)

internal enum class PermissionDisposition { STALE, DENIED, GRANTED }

/** A permission broadcast counts only for the request and device it answers. */
internal fun evaluatePermissionResult(
    expectedGeneration: Int,
    expectedDeviceId: Int,
    expectedDeviceName: String,
    resultGeneration: Int,
    resultDeviceId: Int,
    resultDeviceName: String,
    isScanner: Boolean,
    granted: Boolean,
    hasPermission: Boolean,
): PermissionDisposition = when {
    resultGeneration != expectedGeneration || resultDeviceId != expectedDeviceId ||
        resultDeviceName != expectedDeviceName || !isScanner -> PermissionDisposition.STALE
    !granted || !hasPermission -> PermissionDisposition.DENIED
    else -> PermissionDisposition.GRANTED
}

/**
 * Finds the one USB scanner [matches] accepts, asks for permission, opens it through [connector], follows hot-plug and
 * closes it again. One scanner at a time: two attached are reported, not guessed between.
 *
 * Closing restores the scanner in the background, so the caller (often the main thread) waits at most
 * [CLOSE_WAIT_MS]. The next lifecycle with the same [name] waits for that before it opens the scanner: a plugin
 * replaced by its bundle copy must not talk to the scanner while the old one is still handing it back.
 *
 * A failed connect is retried with a back-off if [retryFailedConnect]; otherwise the scanner waits for the next attach.
 */
class UsbScannerLifecycle<C : UsbScannerLifecycle.Connection>(
    context: Context,
    private val name: String,
    private val matches: (UsbDevice) -> Boolean,
    private val connector: Connector<C>,
    private val listener: Listener,
    private val retryFailedConnect: Boolean = true,
) {
    enum class Link { DISCONNECTED, WAITING_FOR_PERMISSION, CONNECTING, CONNECTED, ERROR }

    /** Why a connection is let go. */
    enum class Release {
        /** HAL closes: hand the scanner back. */
        CLOSE,

        /** The scanner left the bus: no more USB I/O, only release what is held. */
        DETACHED,
    }

    /** An open scanner. */
    interface Connection {
        val device: UsbDevice
    }

    interface Connector<C : Connection> {
        /**
         * Opens and prepares [device]; throws [ScannerException], [Reenumerating] or [ReportedFailure]. Runs on an IO
         * thread, under the lifecycle's lock.
         */
        suspend fun connect(device: UsbDevice): C

        /** Lets [connection] go as [reason] says. Must not throw. */
        suspend fun disconnect(connection: C, reason: Release)

        /** [connection]'s scanner left the bus. Called on the main thread at once, before [disconnect] with DETACHED. */
        fun detached(connection: C) {}

        /** [device] left the bus while [connect] was preparing it: make that connect fail now. Main thread. */
        fun detachedWhileConnecting(device: UsbDevice) {}

        /** [close] has begun, before it waits for a connect in progress: a chance to abort it. */
        suspend fun closing() {}

        /** [close] has finished: nothing is open any more. */
        fun closed() {}
    }

    interface Listener {
        /** Called at once on the thread that changed the link, so it stays in order with the connector's own reports. */
        fun onLink(link: Link) {}

        /** Called on the main thread. */
        fun onError(code: String, message: String) {}
    }

    private data class PermissionRequest(val generation: Int, val deviceId: Int, val deviceName: String)

    private val app = context.applicationContext
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wantOpen = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)
    private val permissionGeneration = AtomicInteger(0)
    private val generation = AtomicLong(0)
    private val permissionAction = "${app.packageName}.$name.USB_PERMISSION.${hashCode()}"
    private val connectMutex = Mutex()
    private val receiverLock = Any()

    @Volatile private var active: C? = null
    /** The device [Connector.connect] is preparing. */
    @Volatile private var connecting: UsbDevice? = null
    @Volatile private var pendingPermission: PermissionRequest? = null
    @Volatile private var receiversRegistered = false
    @Volatile private var closed = false
    @Volatile private var linkValue = Link.DISCONNECTED
    /** Consecutive failed connects, for the retry back-off. */
    @Volatile private var failures = 0
    /** Until this uptime, the scanner leaving the bus is an expected re-enumeration: report CONNECTING, not DISCONNECTED. */
    @Volatile private var reenumerationUntilMs = 0L
    /** A connection dropped after a failure waits for this device to leave the bus before connecting again. */
    @Volatile private var replugDeviceName: String? = null

    val link: Link get() = linkValue

    /** The open scanner, if any. */
    val connection: C? get() = active

    fun open() {
        if (closing.get() || closed) {
            publishError("closing", "This driver instance is closing and cannot be reopened")
            return
        }
        if (!wantOpen.compareAndSet(false, true)) return
        generation.incrementAndGet()
        registerReceivers()
        scope.launch { discoverAndConnect() }
    }

    /** Runs [block] while no connect or close can start, with the current connection. */
    suspend fun <R> exclusive(block: suspend (C?) -> R): R = connectMutex.withLock { block(active) }

    /**
     * [connection] can no longer be trusted (a command timed out) and is handed back through the connector; the scanner is
     * looked for again after [retryAfterMs].
     */
    fun invalidate(connection: C, retryAfterMs: Long = 1_000) {
        scope.launch {
            connectMutex.withLock {
                if (active !== connection) return@withLock
                active = null
                generation.incrementAndGet()
                connector.disconnect(connection, Release.CLOSE)
                publish(Link.ERROR)
            }
            delay(retryAfterMs)
            discoverAndConnect()
        }
    }

    /**
     * Its owner has already let go of [device] after a failure (also while connecting it): nothing connects until the scanner
     * leaves the bus, by a replug or its own re-enumeration.
     */
    fun awaitReplug(device: UsbDevice) {
        val deviceName = device.deviceName
        // A late call for a scanner already gone (or re-enumerated) must not cut short the next connect.
        val dropped = active?.takeIf { it.device.deviceName == deviceName }?.also { active = null } != null
        if (dropped || connecting?.deviceName == deviceName) generation.incrementAndGet()
        replugDeviceName = deviceName
        if (usb.deviceList.values.none { it.deviceName == deviceName }) {
            replugDeviceName = null
            publish(Link.DISCONNECTED)
        }
    }

    /**
     * [connection]'s scanner is switching its USB identity (its owner told it to): it is forgotten without I/O, CONNECTING
     * is reported until it returns or [timeoutMs] passes, and the scanner is then looked for again.
     */
    fun reenumerating(connection: C, timeoutMs: Long) {
        if (active === connection) {
            active = null
            generation.incrementAndGet()
        }
        expectReenumeration(timeoutMs)
    }

    /**
     * The scanner is about to leave the bus to come back under another identity: report CONNECTING, not DISCONNECTED,
     * for up to [timeoutMs], then look for it again.
     */
    fun expectReenumeration(timeoutMs: Long) {
        reenumerationUntilMs = SystemClock.elapsedRealtime() + timeoutMs
        publish(Link.CONNECTING)
        main.postDelayed({
            if (reenumerationUntilMs != 0L && SystemClock.elapsedRealtime() >= reenumerationUntilMs) {
                reenumerationUntilMs = 0L
                if (active == null && wantOpen.get() && !closing.get()) scope.launch { discoverAndConnect() }
            }
        }, timeoutMs + 50)
    }

    /** The re-enumeration announced by [expectReenumeration] is not coming after all. */
    fun cancelReenumeration() {
        reenumerationUntilMs = 0L
    }

    fun close() {
        if (closed || !closing.compareAndSet(false, true)) return
        wantOpen.set(false)
        generation.incrementAndGet()
        permissionGeneration.incrementAndGet()
        pendingPermission = null
        val cleanup = chain(name) {
            try {
                connector.closing()
                withTimeoutOrNull(CONNECT_BARRIER_TIMEOUT_MS) { connectMutex.withLock { } }
                active?.let { connector.disconnect(it, Release.CLOSE) }
            } finally {
                active = null
                unregisterReceivers()
                linkValue = Link.DISCONNECTED
                closed = true
                runCatching { connector.closed() }
                runCatching { listener.onLink(Link.DISCONNECTED) }
                scope.cancel()
            }
        }
        // Usually done well within that; the scanner may answer only after typing out a code, and the caller is
        // the main thread: finish in the background then.
        runBlocking(Dispatchers.IO) { withTimeoutOrNull(CLOSE_WAIT_MS) { cleanup.join() } }
    }

    private suspend fun discoverAndConnect() {
        lastClose[name]?.join()
        connectMutex.withLock {
            if (!wantOpen.get() || closing.get() || replugDeviceName != null) return@withLock
            val found = usb.deviceList.values.filter(matches)
            when (found.size) {
                0 -> if (active == null) publish(Link.DISCONNECTED)
                1 -> if (active == null && pendingPermission == null) connectLocked(found.single())
                else -> {
                    // Also when one is open already: which of them HAL talks to must not depend on plug order.
                    permissionGeneration.incrementAndGet()
                    pendingPermission = null
                    generation.incrementAndGet()
                    active?.let {
                        active = null
                        connector.disconnect(it, Release.CLOSE)
                    }
                    publish(Link.ERROR)
                    publishError("ambiguous_device", "More than one scanner of this kind is attached")
                }
            }
        }
    }

    private suspend fun connectLocked(device: UsbDevice) {
        if (!usb.hasPermission(device)) {
            requestPermission(device)
            return
        }
        val myGeneration = generation.incrementAndGet()
        publish(Link.CONNECTING)
        connecting = device
        val opened = try {
            connector.connect(device)
        } catch (e: Reenumerating) {
            if (wantOpen.get() && !closing.get()) expectReenumeration(e.timeoutMs)
            return
        } catch (e: Throwable) {
            if (myGeneration == generation.get() && wantOpen.get() && !closing.get()) {
                publish(Link.ERROR)
                if (e !is ReportedFailure) {
                    publishError((e as? ScannerException)?.code ?: "usb_open_failed", e.message ?: "Could not open the scanner")
                }
                if (retryFailedConnect) {
                    // A scanner that is still attached is tried again, less and less often.
                    val wait = (RETRY_BASE_MS shl failures.coerceAtMost(5)).coerceAtMost(RETRY_MAX_MS)
                    failures++
                    scope.launch {
                        delay(wait)
                        if (myGeneration == generation.get()) discoverAndConnect()
                    }
                }
            }
            return
        } finally {
            connecting = null
        }
        if (myGeneration != generation.get() || !wantOpen.get() || closing.get()) {
            connector.disconnect(opened, Release.CLOSE)
            return
        }
        active = opened
        failures = 0
        publish(Link.CONNECTED)
    }

    private fun requestPermission(device: UsbDevice) {
        val request = permissionGeneration.incrementAndGet()
        pendingPermission = PermissionRequest(request, device.deviceId, device.deviceName)
        publish(Link.WAITING_FOR_PERMISSION)
        val intent = Intent(permissionAction).setPackage(app.packageName).putExtra(EXTRA_GENERATION, request)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(device, PendingIntent.getBroadcast(app, request, intent, flags))
    }

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val request = pendingPermission ?: return
            val device = intent.usbDevice() ?: return
            when (
                evaluatePermissionResult(
                    request.generation, request.deviceId, request.deviceName,
                    intent.getIntExtra(EXTRA_GENERATION, -1), device.deviceId, device.deviceName, matches(device),
                    intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false), usb.hasPermission(device),
                )
            ) {
                PermissionDisposition.STALE -> return
                PermissionDisposition.DENIED -> {
                    pendingPermission = null
                    publish(Link.DISCONNECTED)
                    publishError("permission_denied", "USB permission was denied")
                    return
                }
                PermissionDisposition.GRANTED -> pendingPermission = null
            }
            scope.launch { discoverAndConnect() }
        }
    }

    private val hotplugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.usbDevice() ?: return
            if (!matches(device)) return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> handleDetach(device)
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> if (wantOpen.get()) scope.launch { discoverAndConnect() }
            }
        }
    }

    private fun handleDetach(device: UsbDevice) {
        val current = active
        generation.incrementAndGet()
        var lost = false
        if (current != null && current.device.deviceName == device.deviceName) {
            active = null
            lost = true
            connector.detached(current)
            scope.launch { connector.disconnect(current, Release.DETACHED) }
        }
        connecting?.takeIf { it.deviceName == device.deviceName }?.let { connector.detachedWhileConnecting(it) }
        if (replugDeviceName == device.deviceName) {
            replugDeviceName = null
            lost = true
        }
        pendingPermission?.takeIf { it.deviceId == device.deviceId && it.deviceName == device.deviceName }?.let { pendingPermission = null }
        // Anything else is settled by looking again: another scanner may be left, or none.
        if (lost) publish(Link.DISCONNECTED)
        if (wantOpen.get() && !closing.get()) scope.launch { discoverAndConnect() }
    }

    private fun registerReceivers() = synchronized(receiverLock) {
        if (receiversRegistered) return
        ContextCompat.registerReceiver(app, permissionReceiver, IntentFilter(permissionAction), ContextCompat.RECEIVER_NOT_EXPORTED)
        val hotplug = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, hotplugReceiver, hotplug, ContextCompat.RECEIVER_EXPORTED)
        receiversRegistered = true
    }

    private fun unregisterReceivers() = synchronized(receiverLock) {
        if (!receiversRegistered) return
        runCatching { app.unregisterReceiver(permissionReceiver) }
        runCatching { app.unregisterReceiver(hotplugReceiver) }
        receiversRegistered = false
    }

    private fun publish(link: Link) {
        if (closed) return
        if (link == Link.DISCONNECTED && SystemClock.elapsedRealtime() < reenumerationUntilMs) return
        if (link == Link.CONNECTED || link == Link.ERROR) reenumerationUntilMs = 0L
        if (linkValue == link) return
        Log.i(name, "Link $linkValue -> $link")
        linkValue = link
        listener.onLink(link)
    }

    private fun publishError(code: String, message: String) {
        main.post {
            if (!closed) {
                Log.w(name, "$code: $message")
                listener.onError(code, message)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.usbDevice(): UsbDevice? = getParcelableExtra(UsbManager.EXTRA_DEVICE)

    companion object {
        private const val EXTRA_GENERATION = "generation"
        private const val CONNECT_BARRIER_TIMEOUT_MS = 3_500L
        private const val RETRY_BASE_MS = 1_000L
        private const val RETRY_MAX_MS = 30_000L

        /** Longest [close] keeps its caller waiting. */
        const val CLOSE_WAIT_MS = 500L

        private val closingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The latest close per lifecycle name; each waits for the one before. */
        internal val lastClose = ConcurrentHashMap<String, Job>()

        @Synchronized
        private fun chain(name: String, cleanup: suspend () -> Unit): Job {
            val previous = lastClose[name]
            return closingScope.launch {
                previous?.join()
                cleanup()
            }.also { lastClose[name] = it }
        }
    }
}
