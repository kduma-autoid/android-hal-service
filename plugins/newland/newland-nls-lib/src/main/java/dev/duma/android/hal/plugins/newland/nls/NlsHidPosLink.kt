package dev.duma.android.hal.plugins.newland.nls

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import dev.duma.android.hal.plugins.common.usbscanner.FramingException
import dev.duma.android.hal.plugins.common.usbscanner.HidReportAssembler
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A Newland HID POS interface (usage page 8C): input report 02 carries codes and replies, output report 04 commands
 * (docs/spec/newland-cem200-protocol.md §3). Only the HID POS interface is claimed. Output reports go to the interrupt OUT
 * endpoint only, never as control SET_REPORT.
 */
open class NlsHidPosLink protected constructor(
    protected val connection: UsbDeviceConnection,
    protected val hid: UsbInterface,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
    private val onMessage: (ByteArray) -> Unit,
    private val onFramingError: (String) -> Unit,
    threadName: String,
) : NlsLink {
    /** The claimed HID POS interface of [device], with its endpoints. */
    class Parts(val connection: UsbDeviceConnection, val hid: UsbInterface, val input: UsbEndpoint, val output: UsbEndpoint)

    private val running = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val reader = Thread(::read, threadName).also { it.start() }

    protected constructor(parts: Parts, onMessage: (ByteArray) -> Unit, onFramingError: (String) -> Unit, threadName: String) :
        this(parts.connection, parts.hid, parts.input, parts.output, onMessage, onFramingError, threadName)

    override suspend fun send(command: ByteArray) = withContext(Dispatchers.IO) {
        require(command.size in 1..MAX_COMMAND) { "Command must be 1-$MAX_COMMAND bytes" }
        val report = ByteArray(REPORT_SIZE)
        report[0] = OUTPUT_REPORT_ID.toByte()
        report[1] = command.size.toByte()
        command.copyInto(report, 2)
        synchronized(writeLock) {
            if (closed.get()) throw ScannerException("device_disconnected", "USB link is closed")
            val written = connection.bulkTransfer(output, report, report.size, WRITE_TIMEOUT_MS)
            if (written != report.size) throw ScannerException("usb_write_failed", "USB write returned $written of ${report.size} bytes")
        }
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        if (!closed.compareAndSet(false, true)) return@withContext
        running.set(false)
        runCatching { reader.join(READER_JOIN_MS) }
        runCatching { connection.releaseInterface(hid) }
        connection.close()
    }

    private fun read() {
        val report = ByteArray(REPORT_SIZE)
        val assembler = HidReportAssembler(reportId = INPUT_REPORT_ID)
        var errors = 0
        while (running.get()) {
            val read = connection.bulkTransfer(input, report, report.size, READ_TIMEOUT_MS)
            if (!running.get()) break
            if (read != report.size) {
                // FLEX 3 also returns empty transfers between reports; only a positive short read lost data.
                if (read > 0) runCatching { assembler.rejectShortReport(read) }.onFailure { onFramingError(it.message ?: "Short HID report") }
                if (read <= 0 && ++errors >= ERROR_BACKOFF_THRESHOLD) runCatching { Thread.sleep(ERROR_BACKOFF_MS) }
                continue
            }
            errors = 0
            try {
                assembler.accept(report.copyOf(), SystemClock.elapsedRealtime())?.let(onMessage)
            } catch (e: FramingException) {
                onFramingError(e.message ?: "Malformed HID report")
            }
        }
        assembler.reset()
    }

    companion object {
        const val REPORT_SIZE = 64
        const val INPUT_REPORT_ID = 0x02
        const val OUTPUT_REPORT_ID = 0x04
        private const val MAX_COMMAND = NlsProtocol.MAX_COMMAND_SIZE
        private const val READ_TIMEOUT_MS = 300
        private const val WRITE_TIMEOUT_MS = 1_000
        private const val READER_JOIN_MS = 400L
        private const val ERROR_BACKOFF_THRESHOLD = 4
        private const val ERROR_BACKOFF_MS = 25L

        /**
         * Opens [device] and claims its HID POS interface: the HID interface with an interrupt OUT endpoint, both
         * endpoints 64-byte interrupt ones. Any keyboard interface of the same device is left alone.
         */
        fun claim(usb: UsbManager, device: UsbDevice): Parts {
            val hid = (0 until device.interfaceCount).map(device::getInterface).firstOrNull { itf ->
                itf.interfaceClass == UsbConstants.USB_CLASS_HID &&
                    (0 until itf.endpointCount).any { itf.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT }
            } ?: throw ScannerException("invalid_device", "The scanner has no HID POS interface")
            val endpoints = (0 until hid.endpointCount).map(hid::getEndpoint)
            fun endpoint(direction: Int) = endpoints.singleOrNull {
                it.direction == direction && it.type == UsbConstants.USB_ENDPOINT_XFER_INT && it.maxPacketSize == REPORT_SIZE
            } ?: throw ScannerException("invalid_device", "The HID POS interface lacks a 64-byte interrupt endpoint")
            val input = endpoint(UsbConstants.USB_DIR_IN)
            val output = endpoint(UsbConstants.USB_DIR_OUT)
            val connection = usb.openDevice(device) ?: throw ScannerException("usb_open_failed", "Could not open ${device.deviceName}")
            if (!connection.claimInterface(hid, true)) {
                connection.close()
                throw ScannerException("usb_claim_failed", "Could not claim the HID POS interface")
            }
            return Parts(connection, hid, input, output)
        }

        /** A plain HID POS link for a scanner that needs nothing else on the interface. */
        fun open(usb: UsbManager, device: UsbDevice, onMessage: (ByteArray) -> Unit, onFramingError: (String) -> Unit, threadName: String): NlsHidPosLink =
            NlsHidPosLink(claim(usb, device), onMessage, onFramingError, threadName)
    }
}
