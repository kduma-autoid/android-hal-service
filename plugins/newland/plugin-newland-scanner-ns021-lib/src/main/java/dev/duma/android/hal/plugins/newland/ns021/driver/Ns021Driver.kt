package dev.duma.android.hal.plugins.newland.ns021.driver

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.common.usbscanner.UsbScannerLifecycle
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsHidPosLink
import dev.duma.android.hal.plugins.newland.nls.NlsPrefsSnapshotStore
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key

/**
 * The NS021 as the plugin sees it: found, permitted, opened, prepared, read and handed back. In HID POS mode it is
 * fully controlled; in USB keyboard mode it is only read ([Mode.KEYBOARD]).
 */
internal class Ns021Driver(context: Context, private val listener: Listener) {
    enum class State { DISCONNECTED, WAITING_FOR_PERMISSION, CONNECTING, IDLE, SCANNING, ERROR }

    /** How the scanner is attached; null while none is open. */
    enum class Mode { HID_POS, KEYBOARD }

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onModeChanged(mode: Mode?) {}
        fun onBarcode(raw: ByteArray, terminator: ByteArray)
        fun onError(code: String, message: String) {}
    }

    private sealed interface Connection : UsbScannerLifecycle.Connection

    private class HidPos(
        override val device: UsbDevice,
        val link: NlsHidPosLink,
        val controller: NlsController,
        val info: NlsController.DeviceInfo,
    ) : Connection

    private class Keyboard(override val device: UsbDevice, val link: Ns021KeyboardLink) : Connection

    private val app = context.applicationContext
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var stateValue = State.DISCONNECTED
    @Volatile private var modeValue: Mode? = null
    /** The controller [UsbScannerLifecycle.Connector.connect] is preparing. */
    @Volatile private var connecting: NlsController? = null
    val state: State get() = stateValue
    val mode: Mode? get() = modeValue


    /** Keep the scanner's own beep off: the device beeps instead. Takes effect on the next connection. */
    @Volatile var muteScannerBeep = true

    /** Known in HID POS mode only. */
    val deviceInfo: NlsController.DeviceInfo? get() = (lifecycle.connection as? HidPos)?.info

    /** The serial number Android read when the scanner enumerated; also known in keyboard mode. */
    val serialNumber: String? get() = lifecycle.connection?.device?.let { runCatching { it.serialNumber }.getOrNull() }

    private val lifecycle: UsbScannerLifecycle<Connection> = UsbScannerLifecycle(
        app, TAG, Ns021Usb::isScanner,
        object : UsbScannerLifecycle.Connector<Connection> {
            override suspend fun connect(device: UsbDevice): Connection =
                if (Ns021Usb.isKeyboard(device)) connectKeyboard(device) else connectHidPos(device)

            override suspend fun disconnect(connection: Connection, reason: UsbScannerLifecycle.Release) {
                when (connection) {
                    is HidPos -> when (reason) {
                        UsbScannerLifecycle.Release.CLOSE -> connection.controller.release()
                        UsbScannerLifecycle.Release.DETACHED -> connection.link.close()
                    }
                    is Keyboard -> connection.link.close()
                }
                setMode(null)
            }

            override fun detached(connection: Connection) {
                if (connection is HidPos) connection.controller.detached()
            }

            override fun detachedWhileConnecting(device: UsbDevice) {
                connecting?.detached()
            }
        },
        object : UsbScannerLifecycle.Listener {
            override fun onLink(link: UsbScannerLifecycle.Link) {
                // No scanner open any more: the mode goes before the state, so a listener never sees a stale one.
                if (link == UsbScannerLifecycle.Link.DISCONNECTED || link == UsbScannerLifecycle.Link.ERROR) setMode(null)
                publish(
                    when (link) {
                        UsbScannerLifecycle.Link.DISCONNECTED -> State.DISCONNECTED
                        UsbScannerLifecycle.Link.WAITING_FOR_PERMISSION -> State.WAITING_FOR_PERMISSION
                        UsbScannerLifecycle.Link.CONNECTING -> State.CONNECTING
                        UsbScannerLifecycle.Link.CONNECTED -> State.IDLE
                        UsbScannerLifecycle.Link.ERROR -> State.ERROR
                    },
                )
            }

            override fun onError(code: String, message: String) = listener.onError(code, message)
        },
    )

    private fun connectKeyboard(device: UsbDevice): Connection {
        val link = Ns021KeyboardLink.open(usb, device) { code ->
            // The keyboard's terminator is Enter (CR); without one the code ended by going quiet.
            val terminator = if (code.lastOrNull() == KeystrokeAssembler.CR) byteArrayOf(KeystrokeAssembler.CR) else byteArrayOf()
            main.post { listener.onBarcode(code, terminator) }
        }
        setMode(Mode.KEYBOARD)
        return Keyboard(device, link)
    }

    private suspend fun connectHidPos(device: UsbDevice): Connection {
        var controller: NlsController? = null
        val link = NlsHidPosLink.open(
            usb, device, onMessage = { controller?.onMessage(it) }, onFramingError = { error("hid_framing", it) }, threadName = "ns021-usb-reader",
        )
        controller = NlsController(link, Ns021Profile, NlsPrefsSnapshotStore(prefs, device), controllerEvents)
        connecting = controller
        return try {
            HidPos(device, link, controller, controller.initialize(muteScannerBeep)).also { setMode(Mode.HID_POS) }
        } catch (e: Throwable) {
            controller.release()
            throw e
        } finally {
            connecting = null
        }
    }

    private val controllerEvents: NlsController.Events = object : NlsController.Events {
        override fun onBarcode(raw: ByteArray) {
            val terminator = (lifecycle.connection as? HidPos)?.controller?.terminator ?: byteArrayOf()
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

    /**
     * Puts an idle scanner in HID POS mode into its between-sessions state ([Ns021Profile.idle]); does nothing in
     * keyboard mode, which cannot be told anything.
     */
    suspend fun idle(readWhenIdle: Boolean) {
        val controller = (lifecycle.connection as? HidPos)?.controller ?: return
        if (controller.session != NlsController.Session.NONE) return
        controller.write(Ns021Profile.idle(readWhenIdle, controller::originalValue))
    }

    /** See [NlsController.writtenValue]. */
    fun writtenValue(key: Key): Int? = (lifecycle.connection as? HidPos)?.controller?.writtenValue(key)

    suspend fun productInfo(): NlsController.DeviceInfo = requireController().productInfo()

    /** The controller of a scanner in HID POS mode; in keyboard mode nothing can be sent to it. */
    private fun requireController(): NlsController = when (val connection = lifecycle.connection) {
        is HidPos -> connection.controller
        is Keyboard -> throw ScannerException(
            "keyboard_mode",
            "The scanner is in USB keyboard mode: HAL can only receive its codes. Scan its HID POS setup code to control it.",
        )
        null -> throw ScannerException("not_connected", "The scanner is not connected")
    }

    private fun publish(state: State) {
        if (stateValue == state) return
        Log.i(TAG, "State $stateValue -> $state")
        stateValue = state
        main.post { listener.onStateChanged(state) }
    }

    private fun setMode(mode: Mode?) {
        if (modeValue == mode) return
        modeValue = mode
        main.post { listener.onModeChanged(mode) }
    }

    private fun error(code: String, message: String) = main.post { listener.onError(code, message) }

    companion object {
        private const val TAG = "NS021"
        private const val PREFS = "newland_ns021_snapshot"
    }
}
