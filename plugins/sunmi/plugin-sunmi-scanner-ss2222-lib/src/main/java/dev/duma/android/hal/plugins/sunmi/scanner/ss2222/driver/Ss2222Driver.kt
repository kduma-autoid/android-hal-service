package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.common.usbscanner.Reenumerating
import dev.duma.android.hal.plugins.common.usbscanner.ReportedFailure
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.common.usbscanner.UsbScannerLifecycle
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.BuildConfig
import dev.duma.android.hal.plugins.sunmi.scanner.ss2222.Ss2222Parameters
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** How the scanner presents itself on USB (`F2 01`); see docs/spec/sunmi-ss2222-protocol.md. */
enum class UsbMode {
    /** `324F:0113`: HID keyboard (types every code) + vendor HID carrying SSI. Factory mode. */
    KEYBOARD_HID,

    /** `AF99:8001` TTDATA: vendor bulk carrying bare SSI and raw codes, no keyboard. Reads faster. */
    DATA,
}

/**
 * The SS2222 as the plugin sees it. Finding, permission, hot-plug and closing are [UsbScannerLifecycle]'s; this adds the
 * SSI session ([Ss2222Controller]) and the scanner's two USB identities.
 */
class Ss2222Driver(
    context: Context,
    private val listener: Listener,
) {
    enum class State {
        DISCONNECTED,
        WAITING_FOR_PERMISSION,
        CONNECTING,
        IDLE,
        STARTING,
        SCANNING,
        STOPPING,
        ERROR,
    }

    data class DeviceInfo(
        val model: String,
        val productId: String,
        val hardwareVersion: String,
        val firmwareVersion: String,
    )

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onBarcode(raw: ByteArray)
        fun onError(code: String, message: String) {}
    }

    class DriverException(
        code: String,
        message: String,
        cause: Throwable? = null,
    ) : ScannerException(code, message, cause)

    private class Connection(
        override val device: UsbDevice,
        val transport: AndroidUsbMessageTransport,
    ) : UsbScannerLifecycle.Connection

    private val app = context.applicationContext
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closing = AtomicBoolean(false)
    /** Changes with every transport opened or let go: a code posted for an older one is dropped. */
    private val transportGeneration = AtomicLong(0)

    @Volatile
    private var stateValue = State.DISCONNECTED
    @Volatile
    private var deviceInfoValue: DeviceInfo? = null
    /** The transport being prepared or open: set before [UsbScannerLifecycle] knows the connection. */
    @Volatile
    private var activeTransport: AndroidUsbMessageTransport? = null
        set(value) {
            field = value
            transportGeneration.incrementAndGet()
        }
    @Volatile
    private var closed = false

    val state: State get() = stateValue

    /**
     * Run the scanner in [UsbMode.DATA] (TTDATA: no keyboard, reads faster). On connect the driver
     * switches a scanner found in the other mode; changing this while connected switches it at once.
     * Closing the driver always hands the scanner back in [UsbMode.KEYBOARD_HID].
     */
    @Volatile
    var preferDataMode: Boolean = true
        set(value) {
            field = value
            if (!closed) scope.launch { applyPreferredUsbMode() }
        }

    /** The USB mode of the open scanner, or null when none is open. */
    val usbMode: UsbMode? get() = activeTransport?.mode

    /** See [Ss2222Controller.keepScanningEnabled]. */
    var keepScanningEnabled: Boolean
        get() = controller.keepScanningEnabled
        set(value) { controller.keepScanningEnabled = value }

    /** See [Ss2222Controller.muteGoodReadBeep]; takes effect on the next connect. */
    var muteGoodReadBeep: Boolean
        get() = controller.muteGoodReadBeep
        set(value) { controller.muteGoodReadBeep = value }
    val deviceInfo: DeviceInfo? get() = deviceInfoValue

    private val controller = Ss2222Controller(
        scope = scope,
        events = object : ControllerEvents {
            override fun onStateChanged(state: State) = publishState(state)

            override fun onBarcode(source: MessageTransport, raw: ByteArray) {
                val android = source as? AndroidUsbMessageTransport ?: return
                val generation = transportGeneration.get()
                if (activeTransport !== android) return
                main.post {
                    if (generation == transportGeneration.get() && activeTransport === android && !closed) {
                        listener.onBarcode(raw.copyOf())
                    }
                }
            }

            override fun onError(code: String, message: String) = publishError(code, message)

            override fun onDiagnostic(message: String) {
                if (BuildConfig.WITH_EXPERIMENTAL) {
                    // Keep logcat I/O off the barcode -> EA path. Capture event time now,
                    // since the main looper may flush this diagnostic message later.
                    val timestamp = SystemClock.elapsedRealtime()
                    main.post { Log.d(TAG, "tMs=$timestamp $message") }
                }
            }

            override fun onRevision(packet: SsiCodec.Packet) {
                val generation = transportGeneration.get()
                val info = parseRevision(packet.data)
                if (info.model != EXPECTED_MODEL) {
                    throw DriverException("unexpected_model", "Expected $EXPECTED_MODEL, got ${info.model}")
                }
                if (generation != transportGeneration.get() || activeTransport == null || closing.get()) {
                    throw DriverException("device_disconnected", "Scanner changed while reading revision")
                }
                deviceInfoValue = info
            }

            override fun onTransportInvalidated(transport: MessageTransport) {
                val android = transport as? AndroidUsbMessageTransport ?: return
                if (activeTransport === android) activeTransport = null
                // The SSI session is lost: wait for a replug (or the scanner's own re-enumeration out of data mode).
                lifecycle.awaitReplug(android.device)
            }
        },
    )

    private val lifecycle: UsbScannerLifecycle<Connection> = UsbScannerLifecycle(
        app, TAG, ::isScanner,
        object : UsbScannerLifecycle.Connector<Connection> {
            override suspend fun connect(device: UsbDevice): Connection {
                val transport = AndroidUsbMessageTransport.open(usb, device, usbCallbacks)
                activeTransport = transport
                val wanted = if (preferDataMode) UsbMode.DATA else UsbMode.KEYBOARD_HID
                val switchTo = if (transport.mode != wanted) usbModeValue(wanted) else null
                if (switchTo != null) lifecycle.expectReenumeration(MODE_SWITCH_TIMEOUT_MS)
                try {
                    controller.initialize(transport, switchTo)
                } catch (e: Throwable) {
                    lifecycle.cancelReenumeration()
                    if (activeTransport === transport) activeTransport = null
                    // A close in progress hands the scanner back through the controller, which still holds it.
                    if (!closing.get()) transport.close()
                    // The controller has reported it, or it was cut short by a detach, a close or an invalidation.
                    throw ReportedFailure(e)
                }
                if (switchTo != null) {
                    // The scanner is re-enumerating under its other identity; the attach broadcast opens it.
                    if (activeTransport === transport) activeTransport = null
                    transport.close()
                    throw Reenumerating(MODE_SWITCH_TIMEOUT_MS)
                }
                return Connection(device, transport)
            }

            override suspend fun disconnect(connection: Connection, reason: UsbScannerLifecycle.Release) {
                if (reason == UsbScannerLifecycle.Release.CLOSE) controller.controlledClose()
                if (activeTransport === connection.transport) activeTransport = null
                connection.transport.close()
            }

            override fun detached(connection: Connection) {
                if (activeTransport === connection.transport) activeTransport = null
                controller.onDetached(connection.transport)
            }

            // Fails the command initialize() waits on at once, instead of letting it time out and invalidate.
            override fun detachedWhileConnecting(device: UsbDevice) {
                val transport = activeTransport?.takeIf { it.device.deviceName == device.deviceName } ?: return
                activeTransport = null
                controller.onDetached(transport)
            }

            // Before close waits for a connect in progress: the controller aborts it and hands the scanner back.
            override suspend fun closing() = controller.controlledClose()

            override fun closed() {
                activeTransport = null
                deviceInfoValue = null
                stateValue = State.DISCONNECTED
                closed = true
                main.post { listener.onStateChanged(State.DISCONNECTED) }
                scope.cancel()
            }
        },
        object : UsbScannerLifecycle.Listener {
            override fun onLink(link: UsbScannerLifecycle.Link) = when (link) {
                UsbScannerLifecycle.Link.DISCONNECTED -> publishState(State.DISCONNECTED)
                UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION -> publishState(State.WAITING_FOR_PERMISSION)
                UsbScannerLifecycle.Link.CONNECTING -> publishState(State.CONNECTING)
                // The controller reports IDLE once the scanner is prepared, and the session states after it.
                UsbScannerLifecycle.Link.CONNECTED -> Unit
                UsbScannerLifecycle.Link.ERROR -> publishState(State.ERROR)
            }

            override fun onError(code: String, message: String) = publishError(code, message)
        },
        retryFailedConnect = false,
    )

    fun open(owner: PluginContext? = null) = lifecycle.open(owner)

    fun requestUsbPermission(deviceKey: String, attempt: String) = lifecycle.requestUsbPermission(deviceKey, attempt)

    fun onUsbPermissionHostChanged(managed: Boolean) = lifecycle.onUsbPermissionHostChanged(managed)

    fun refreshUsbPermission(deviceKey: String) = lifecycle.refreshUsbPermission(deviceKey)

    /** Starts a scan after the scanner acknowledges E9. Only one active scan is allowed. */
    suspend fun start(singleShot: Boolean) = controller.start(singleShot)

    /** Stops the current scan with EA. Calling it while idle is harmless. */
    suspend fun stop() = controller.stop()

    suspend fun beep(error: Boolean) = controller.beep(error)

    /** The value this driver last wrote to parameter [id] since the scanner connected, if any. */
    fun writtenValue(id: Int): Int? = controller.writtenValue(id)

    suspend fun readParam(id: Int): ByteArray = controller.readParam(
        validateParameter("read") { Ss2222Parameters.readable(id) },
    )

    /** Writes temporary (SSI status 00) one-byte values and verifies each with PARAM_REQUEST. */
    suspend fun writeParams(values: Map<Int, Int>) = controller.writeParams(
        validateParameter("write") { Ss2222Parameters.validateWrites(values) },
    )

    /** Returns the complete, checksum-validated SSI REPLY_REVISION packet. */
    suspend fun queryRevision(): ByteArray = controller.queryRevision()

    /**
     * Hands the scanner back (parameters restored, scanning enabled, keyboard mode) in the background; the caller waits
     * at most [UsbScannerLifecycle.CLOSE_WAIT_MS]. The next driver waits for all of it before it opens the scanner.
     */
    fun close() {
        if (!closing.compareAndSet(false, true)) return
        lifecycle.close()
    }

    private suspend fun applyPreferredUsbMode() = lifecycle.exclusive { connection ->
        val active = connection?.transport ?: return@exclusive
        val wanted = if (preferDataMode) UsbMode.DATA else UsbMode.KEYBOARD_HID
        if (active.mode == wanted || closing.get()) return@exclusive
        lifecycle.expectReenumeration(MODE_SWITCH_TIMEOUT_MS)
        try {
            controller.switchUsbMode(usbModeValue(wanted))
        } catch (e: Throwable) {
            lifecycle.cancelReenumeration()
            val driver = e as? DriverException
            publishError(driver?.code ?: "usb_mode_failed", e.message ?: "Could not switch the scanner's USB mode")
            return@exclusive
        }
        if (activeTransport === active) activeTransport = null
        lifecycle.reenumerating(connection, MODE_SWITCH_TIMEOUT_MS)
        active.close()
    }

    private val usbCallbacks = object : AndroidUsbMessageTransport.Callbacks {
        override fun onMessage(transport: AndroidUsbMessageTransport, message: ByteArray) {
            controller.onMessage(transport, message)
        }

        override fun onFramingError(transport: AndroidUsbMessageTransport, message: String) {
            if (activeTransport === transport) publishError("hid_framing", message)
        }
    }

    private fun publishState(newState: State) {
        if (closed) return
        if (stateValue == newState) return
        Log.i(TAG, "State $stateValue -> $newState")
        stateValue = newState
        main.post { if (!closed) listener.onStateChanged(newState) }
    }

    private fun publishError(code: String, message: String) {
        main.post {
            if (!closed) {
                Log.w(TAG, "$code: $message")
                listener.onError(code, message)
            }
        }
    }

    private inline fun <T> validateParameter(operation: String, block: () -> T): T = try {
        block()
    } catch (e: IllegalArgumentException) {
        throw DriverException("invalid_parameter", "Parameter $operation rejected: ${e.message}", e)
    }

    companion object {
        private const val TAG = "SS2222"
        const val VENDOR_ID = 0x324F
        const val PRODUCT_ID = 0x0113
        private const val EXPECTED_MODEL = "SS2222"
        private const val MODE_SWITCH_TIMEOUT_MS = 8_000L
        /** The scanner in TTDATA mode (`F2 01` = 0C): its engine maker's own USB identity. */
        const val DATA_VENDOR_ID = 0xAF99
        const val DATA_PRODUCT_ID = 0x8001

        fun isScanner(device: UsbDevice?): Boolean = usbModeOf(device) != null

        fun usbModeOf(device: UsbDevice?): UsbMode? = when {
            device == null -> null
            device.vendorId == VENDOR_ID && device.productId == PRODUCT_ID -> UsbMode.KEYBOARD_HID
            device.vendorId == DATA_VENDOR_ID && device.productId == DATA_PRODUCT_ID -> UsbMode.DATA
            else -> null
        }

        internal fun usbModeValue(mode: UsbMode): Int = when (mode) {
            UsbMode.KEYBOARD_HID -> AndroidUsbMessageTransport.USB_MODE_KEYBOARD_HID
            UsbMode.DATA -> AndroidUsbMessageTransport.USB_MODE_DATA
        }

        internal fun parseRevision(data: ByteArray): DeviceInfo {
            val text = data.toString(Charsets.US_ASCII)
            fun field(name: String, next: String?): String {
                val start = text.indexOf(name)
                if (start < 0) throw DriverException("invalid_revision", "Missing '$name' in revision reply")
                val valueStart = start + name.length
                val end = next?.let { text.indexOf(it, valueStart).takeIf { index -> index >= 0 } } ?: text.length
                return text.substring(valueStart, end).trim()
            }
            return DeviceInfo(
                model = field("Product Name:", "Product ID:"),
                productId = field("Product ID:", "Hardware version:"),
                hardwareVersion = field("Hardware version:", "Firmware version:"),
                firmwareVersion = field("Firmware version:", null),
            )
        }
    }
}

internal typealias DriverException = Ss2222Driver.DriverException
