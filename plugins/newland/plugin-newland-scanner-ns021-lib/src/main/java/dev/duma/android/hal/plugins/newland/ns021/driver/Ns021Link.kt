package dev.duma.android.hal.plugins.newland.ns021.driver

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.Build
import android.os.SystemClock
import android.util.Log
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.ns021.Ns021Settings
import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import dev.duma.android.hal.plugins.newland.nls.NlsSettings
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The NS021's USB identities: one device per interface mode, chosen by setup code (docs/spec/newland-ns021.md). */
internal object Ns021Usb {
    const val VENDOR_ID = 0x324F
    /** Factory USB keyboard (`@INTERF3`): one boot keyboard interface, no way to send it commands. */
    const val PRODUCT_ID_KEYBOARD = 0x0041
    /** USB HID POS (`@INTERF5`): codes in input report 02, commands in output report 04. */
    const val PRODUCT_ID_HID_POS = 0x0043

    fun isScanner(device: UsbDevice): Boolean =
        device.vendorId == VENDOR_ID && (device.productId == PRODUCT_ID_KEYBOARD || device.productId == PRODUCT_ID_HID_POS)

    fun isKeyboard(device: UsbDevice): Boolean = device.productId == PRODUCT_ID_KEYBOARD
}

/**
 * The NS021's part of [NlsController]. Its HID POS mode needs nothing to open the command channel, and it answers
 * `@KEY*` with the flash value: what HAL changed is put back from there, so a session that was killed before handing
 * the scanner back (HAL crashed) is put right by the next one, which writes the stored values left in its snapshot.
 */
internal object Ns021Profile : NlsController.Profile {
    override val settings: NlsSettings get() = Ns021Settings

    override val readsFlash: Boolean get() = true

    override suspend fun openChannel(store: NlsController.SnapshotStore): Boolean = store.load().isNotEmpty()

    override fun checkModel(info: NlsController.DeviceInfo) {
        if (info.model != MODEL) throw ScannerException("unexpected_model", "Expected $MODEL, got ${info.model}")
    }

    /**
     * AIM ids on, no session time limit, the beep off if [muteBeep]. The scan mode stays the user's: a handheld reads
     * when its trigger is pulled, and in its stand the NS021 switches itself to Sense mode, whatever was written.
     */
    override fun setup(muteBeep: Boolean): Map<Key, Int> = linkedMapOf(
        NlsControl.AIM_ID to 1, NlsControl.SESSION_TIMEOUT to NlsControl.NO_TIMEOUT,
    ).apply { if (muteBeep) put(NlsControl.GOOD_READ_BEEP, 0) }

    /** Reading may be off between sessions ([idle]). */
    override fun singleRead(): Map<Key, Int> = linkedMapOf(NlsControl.READING to 1, NlsControl.SCAN_MODE to NlsControl.MODE_LEVEL)

    override fun continuousRead(): Map<Key, Int> = linkedMapOf(
        NlsControl.READING to 1, NlsControl.REREAD_TIMEOUT to 1, NlsControl.SCAN_MODE to NlsControl.MODE_CONTINUOUS,
    )

    /** Back to the user's scan mode, not to level: the scanner is a handheld. */
    override fun endContinuous(original: (Key) -> Int?): Map<Key, Int> =
        mapOf(NlsControl.SCAN_MODE to (original(NlsControl.SCAN_MODE) ?: NlsControl.MODE_LEVEL))

    /**
     * Between sessions: reading on or off ([readWhenIdle]; off also keeps the trigger button from reading), and the
     * user's scan mode back if a session changed it.
     */
    fun idle(readWhenIdle: Boolean, original: (Key) -> Int?): Map<Key, Int> = linkedMapOf<Key, Int>().apply {
        original(NlsControl.SCAN_MODE)?.let { put(NlsControl.SCAN_MODE, it) }
        put(NlsControl.READING, if (readWhenIdle) 1 else 0)
    }

    const val MODEL = "NS021"
}

/**
 * The NS021 in its factory USB keyboard mode (`324F:0041`): its one boot keyboard interface claimed from the kernel, so
 * its keystrokes reach HAL instead of the focused app, and decoded back into codes. It cannot be sent anything.
 *
 * A [UsbRequest] stays queued on the interrupt endpoint the whole time, so no report is lost between reads: a key
 * stream has no length or checksum, and one lost report would silently change a code. Claiming the interface takes the
 * keyboard away from Android, which the foreground activity sees as a configuration change; closing hands it back.
 */
internal class Ns021KeyboardLink private constructor(
    private val connection: UsbDeviceConnection,
    private val keyboard: UsbInterface,
    private val input: UsbEndpoint,
    private val onCode: (ByteArray) -> Unit,
) {
    private val running = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val reader = Thread(::read, "ns021-keyboard-reader").also { it.start() }

    suspend fun close() = withContext(Dispatchers.IO) {
        if (!closed.compareAndSet(false, true)) return@withContext
        running.set(false)
        runCatching { reader.join(READER_JOIN_MS) }
        runCatching { connection.releaseInterface(keyboard) }
        connection.close()
    }

    private fun read() {
        val decoder = KeyboardReportDecoder()
        val codes = KeystrokeAssembler()
        val request = UsbRequest()
        if (!request.initialize(connection, input)) {
            Log.w(TAG, "Could not read the keyboard endpoint")
            return
        }
        val buffer = ByteBuffer.allocate(input.maxPacketSize)
        try {
            if (!queue(request, buffer)) return
            while (running.get()) {
                val done = try {
                    waitFor(request)
                } catch (_: TimeoutException) {
                    codes.poll(SystemClock.elapsedRealtime())?.let(onCode)
                    continue
                } ?: break
                if (done !== request) continue
                val report = ByteArray(buffer.position().takeIf { it > 0 } ?: KeyboardReportDecoder.REPORT_SIZE)
                buffer.flip()
                buffer.get(report, 0, minOf(report.size, buffer.remaining()))
                buffer.clear()
                if (!running.get()) break
                if (!queue(request, buffer)) break
                codes.accept(decoder.accept(report), SystemClock.elapsedRealtime()).forEach(onCode)
            }
        } finally {
            runCatching { request.cancel() }
            runCatching { request.close() }
        }
    }

    private fun queue(request: UsbRequest, buffer: ByteBuffer): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) request.queue(buffer)
        else @Suppress("DEPRECATION") request.queue(buffer, buffer.capacity())

    /** The finished request; throws [TimeoutException] after [POLL_MS] (API 26+), leaving the request queued. */
    private fun waitFor(request: UsbRequest): UsbRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) connection.requestWait(POLL_MS)
        else connection.requestWait()

    companion object {
        private const val TAG = "NS021"
        private const val POLL_MS = 150L
        private const val READER_JOIN_MS = 400L

        /** Claims the keyboard interface of [device], detaching Android's keyboard driver from it. */
        fun open(usb: UsbManager, device: UsbDevice, onCode: (ByteArray) -> Unit): Ns021KeyboardLink {
            val keyboard = (0 until device.interfaceCount).map(device::getInterface).firstOrNull {
                it.interfaceClass == UsbConstants.USB_CLASS_HID
            } ?: throw ScannerException("invalid_device", "The scanner has no keyboard interface")
            val input = (0 until keyboard.endpointCount).map(keyboard::getEndpoint).firstOrNull {
                it.direction == UsbConstants.USB_DIR_IN && it.type == UsbConstants.USB_ENDPOINT_XFER_INT
            } ?: throw ScannerException("invalid_device", "The keyboard interface has no interrupt endpoint")
            val connection = usb.openDevice(device) ?: throw ScannerException("usb_open_failed", "Could not open ${device.deviceName}")
            if (!connection.claimInterface(keyboard, true)) {
                connection.close()
                throw ScannerException("usb_claim_failed", "Could not claim the keyboard interface")
            }
            return Ns021KeyboardLink(connection, keyboard, input, onCode)
        }
    }
}
