package dev.duma.android.hal.plugins.newland.cem200.driver

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.common.usbscanner.UsbScannerLifecycle
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsPrefsSnapshotStore
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key

/** The CEM200 as the plugin sees it: found, permitted, opened, prepared, read and handed back. */
internal class Cem200Driver(context: Context, private val listener: Listener) {
    enum class State { DISCONNECTED, WAITING_FOR_PERMISSION, CONNECTING, IDLE, SCANNING, ERROR }

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onBarcode(raw: ByteArray, terminator: ByteArray)
        fun onError(code: String, message: String) {}
    }

    private class Connection(
        override val device: UsbDevice,
        val link: Cem200Link,
        val controller: NlsController,
        val info: NlsController.DeviceInfo,
    ) :
        UsbScannerLifecycle.Connection

    private val app = context.applicationContext
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var stateValue = State.DISCONNECTED
    /** The controller [UsbScannerLifecycle.Connector.connect] is preparing. */
    @Volatile private var connecting: NlsController? = null
    val state: State get() = stateValue

    /** Keep the scanner's own beep off: the device beeps instead. Takes effect on the next connection. */
    @Volatile var muteScannerBeep = true

    val deviceInfo: NlsController.DeviceInfo? get() = lifecycle.connection?.info

    private val lifecycle: UsbScannerLifecycle<Connection> = UsbScannerLifecycle(
        app, TAG, Cem200UsbLink::isScanner,
        object : UsbScannerLifecycle.Connector<Connection> {
            override suspend fun connect(device: UsbDevice): Connection {
                var controller: NlsController? = null
                val link = Cem200UsbLink.open(usb, device, onMessage = { controller?.onMessage(it) }, onFramingError = { error("hid_framing", it) })
                controller = NlsController(link, Cem200Profile(link), NlsPrefsSnapshotStore(prefs, device), controllerEvents)
                connecting = controller
                return try {
                    Connection(device, link, controller, controller.initialize(muteScannerBeep))
                } catch (e: Throwable) {
                    controller.release()
                    throw e
                } finally {
                    connecting = null
                }
            }

            override suspend fun disconnect(connection: Connection, reason: UsbScannerLifecycle.Release) = when (reason) {
                UsbScannerLifecycle.Release.CLOSE -> connection.controller.release()
                UsbScannerLifecycle.Release.DETACHED -> connection.link.close()
            }

            override fun detached(connection: Connection) = connection.controller.detached()

            override fun detachedWhileConnecting(device: UsbDevice) {
                connecting?.detached()
            }
        },
        object : UsbScannerLifecycle.Listener {
            override fun onLink(link: UsbScannerLifecycle.Link) = publish(
                when (link) {
                    UsbScannerLifecycle.Link.DISCONNECTED -> State.DISCONNECTED
                    UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION -> State.WAITING_FOR_PERMISSION
                    UsbScannerLifecycle.Link.CONNECTING -> State.CONNECTING
                    UsbScannerLifecycle.Link.CONNECTED -> State.IDLE
                    UsbScannerLifecycle.Link.ERROR -> State.ERROR
                },
            )

            override fun onError(code: String, message: String) = listener.onError(code, message)
        },
    )

    private val controllerEvents: NlsController.Events = object : NlsController.Events {
        override fun onBarcode(raw: ByteArray) {
            val terminator = lifecycle.connection?.controller?.terminator ?: byteArrayOf()
            main.post { listener.onBarcode(raw, terminator) }
        }

        override fun onSessionEnded() = publish(State.IDLE)

        override fun onTimeout() {
            lifecycle.connection?.let { lifecycle.invalidate(it) }
            error("command_timeout", "The scanner did not answer; reconnecting")
        }
    }

    fun open() = lifecycle.open()

    fun close() = lifecycle.close()

    suspend fun start(single: Boolean) {
        val controller = requireController()
        // Before the trigger: a code decoded at once ends the session (IDLE) before start() returns.
        publish(State.SCANNING)
        try {
            controller.start(single)
        } catch (e: Throwable) {
            if (controller.session == NlsController.Session.NONE) publish(State.IDLE)
            throw e
        }
    }

    suspend fun stop() {
        val controller = requireController()
        controller.stop()
        publish(State.IDLE)
    }

    suspend fun read(keys: List<Key>): Map<String, String> = requireController().read(keys)

    suspend fun write(values: Map<Key, Int>) {
        val controller = requireController()
        if (controller.session != NlsController.Session.NONE) throw ScannerException("invalid_state", "Settings may only be changed while the scanner is idle")
        controller.write(values)
    }

    suspend fun beep(error: Boolean) = requireController().beep(error)

    /** See [NlsController.writtenValue]. */
    fun writtenValue(key: Key): Int? = lifecycle.connection?.controller?.writtenValue(key)

    suspend fun productInfo(): NlsController.DeviceInfo = requireController().productInfo()

    private fun requireController(): NlsController = lifecycle.connection?.controller
        ?: throw ScannerException("not_connected", "The scanner is not connected")

    private fun publish(state: State) {
        if (stateValue == state) return
        Log.i(TAG, "State $stateValue -> $state")
        stateValue = state
        main.post { listener.onStateChanged(state) }
    }

    private fun error(code: String, message: String) = main.post { listener.onError(code, message) }

    companion object {
        private const val TAG = "CEM200"
        private const val PREFS = "newland_cem200_snapshot"
    }
}
