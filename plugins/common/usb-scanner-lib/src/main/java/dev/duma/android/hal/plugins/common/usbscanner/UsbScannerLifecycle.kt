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
 * Finds the one USB scanner [matches] accepts, asks for permission, opens it through [connector], follows hot-plug and
 * closes it again. One scanner at a time: two attached are reported, not guessed between.
 *
 * Closing restores the scanner in the background, so the caller (often the main thread) waits at most
 * [CLOSE_WAIT_MS]. The next lifecycle with the same [name] waits for that before it opens the scanner: a plugin
 * replaced by its bundle copy must not talk to the scanner while the old one is still handing it back.
 */
class UsbScannerLifecycle<C : UsbScannerLifecycle.Connection>(
    context: Context,
    private val name: String,
    private val matches: (UsbDevice) -> Boolean,
    private val connector: Connector<C>,
    private val listener: Listener,
) {
    enum class Link { DISCONNECTED, WAITING_FOR_PERMISSION, CONNECTING, CONNECTED, ERROR }

    /** An open scanner. */
    interface Connection {
        val device: UsbDevice
    }

    interface Connector<C : Connection> {
        /** Opens and prepares [device]; throws [ScannerException]. Runs on an IO thread. */
        suspend fun connect(device: UsbDevice): C

        /** Hands [connection] back (restores what it changed) and releases it. Must not throw. */
        suspend fun disconnect(connection: C)

        /** [connection]'s scanner left the bus: fail what waits on it, do no more USB I/O. */
        fun detached(connection: C)
    }

    interface Listener {
        fun onLink(link: Link) {}
        fun onError(code: String, message: String) {}
    }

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
    @Volatile private var pendingPermission: Pair<Int, String>? = null
    @Volatile private var receiversRegistered = false
    @Volatile private var closed = false
    @Volatile private var linkValue = Link.DISCONNECTED
    /** Consecutive failed connects, for the retry back-off. */
    @Volatile private var failures = 0

    val link: Link get() = linkValue

    /** The open scanner, if any. */
    val connection: C? get() = active

    fun open() {
        if (closing.get() || closed) return
        if (!wantOpen.compareAndSet(false, true)) return
        generation.incrementAndGet()
        registerReceivers()
        scope.launch { discoverAndConnect() }
    }

    /**
     * [connection] can no longer be trusted (a command timed out): it is handed back and released, and the scanner is
     * looked for again after [retryAfterMs].
     */
    fun invalidate(connection: C, retryAfterMs: Long = 1_000) {
        scope.launch {
            connectMutex.withLock {
                if (active !== connection) return@withLock
                active = null
                generation.incrementAndGet()
                connector.disconnect(connection)
                publish(Link.ERROR)
            }
            delay(retryAfterMs)
            discoverAndConnect()
        }
    }

    fun close() {
        if (closed || !closing.compareAndSet(false, true)) return
        wantOpen.set(false)
        generation.incrementAndGet()
        permissionGeneration.incrementAndGet()
        pendingPermission = null
        val cleanup = chain(name) {
            try {
                withTimeoutOrNull(CONNECT_BARRIER_TIMEOUT_MS) { connectMutex.withLock { } }
                active?.let { connector.disconnect(it) }
            } finally {
                active = null
                unregisterReceivers()
                linkValue = Link.DISCONNECTED
                closed = true
                main.post { listener.onLink(Link.DISCONNECTED) }
                scope.cancel()
            }
        }
        runBlocking(Dispatchers.IO) { withTimeoutOrNull(CLOSE_WAIT_MS) { cleanup.join() } }
    }

    private suspend fun discoverAndConnect() {
        lastClose[name]?.join()
        connectMutex.withLock {
            if (!wantOpen.get() || closing.get() || active != null || pendingPermission != null) return@withLock
            val found = usb.deviceList.values.filter(matches)
            when (found.size) {
                0 -> publish(Link.DISCONNECTED)
                1 -> connectLocked(found.single())
                else -> {
                    publish(Link.ERROR)
                    publishError("ambiguous_device", "More than one scanner of this kind is attached")
                }
            }
        }
    }

    private suspend fun connectLocked(device: UsbDevice) {
        if (!usb.hasPermission(device)) {
            val request = permissionGeneration.incrementAndGet()
            pendingPermission = request to device.deviceName
            publish(Link.WAITING_FOR_PERMISSION)
            val intent = Intent(permissionAction).setPackage(app.packageName).putExtra(EXTRA_GENERATION, request)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            usb.requestPermission(device, PendingIntent.getBroadcast(app, request, intent, flags))
            return
        }
        val myGeneration = generation.incrementAndGet()
        publish(Link.CONNECTING)
        val opened = try {
            connector.connect(device)
        } catch (e: Throwable) {
            if (myGeneration == generation.get() && wantOpen.get() && !closing.get()) {
                publish(Link.ERROR)
                publishError((e as? ScannerException)?.code ?: "usb_open_failed", e.message ?: "Could not open the scanner")
                // A scanner that is still attached is tried again, less and less often.
                val wait = (RETRY_BASE_MS shl failures.coerceAtMost(5)).coerceAtMost(RETRY_MAX_MS)
                failures++
                scope.launch {
                    delay(wait)
                    if (myGeneration == generation.get()) discoverAndConnect()
                }
            }
            return
        }
        if (myGeneration != generation.get() || !wantOpen.get() || closing.get()) {
            connector.disconnect(opened)
            return
        }
        active = opened
        failures = 0
        publish(Link.CONNECTED)
    }

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val (request, deviceName) = pendingPermission ?: return
            val device = intent.usbDevice() ?: return
            if (intent.getIntExtra(EXTRA_GENERATION, -1) != request || device.deviceName != deviceName) return
            pendingPermission = null
            if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) || !usb.hasPermission(device)) {
                publish(Link.DISCONNECTED)
                publishError("permission_denied", "USB permission was denied")
                return
            }
            scope.launch { discoverAndConnect() }
        }
    }

    private val hotplugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = intent.usbDevice() ?: return
            if (!matches(device)) return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val current = active
                    if (current != null && current.device.deviceName == device.deviceName) {
                        active = null
                        generation.incrementAndGet()
                        connector.detached(current)
                        scope.launch { connector.disconnect(current) }
                    }
                    if (pendingPermission?.second == device.deviceName) pendingPermission = null
                    publish(Link.DISCONNECTED)
                    if (wantOpen.get() && !closing.get()) scope.launch { discoverAndConnect() }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> if (wantOpen.get()) scope.launch { discoverAndConnect() }
            }
        }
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
        if (closed || linkValue == link) return
        Log.i(name, "Link $linkValue -> $link")
        linkValue = link
        val at = generation.get()
        main.post { if (!closed && at == generation.get()) listener.onLink(link) }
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
        private val lastClose = ConcurrentHashMap<String, Job>()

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
