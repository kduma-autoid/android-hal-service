package dev.duma.android.hal.plugins.newland.cem200.driver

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

/** What the controller needs of an open CEM200; faked in tests. */
internal interface Cem200Link {
    /** One command in output report 04. */
    suspend fun send(command: ByteArray)

    /** Feature report FE: 1 routes codes to reports and opens the command channel; null if it could not be read. */
    suspend fun readFeature(): Int?

    suspend fun writeFeature(value: Int)

    suspend fun close()
}

/**
 * The CEM200's HID POS interface (docs/spec/newland-cem200-protocol.md §2–3). In the factory keyboard mode (`1EAB:1D22`)
 * only interface 1 is claimed: interface 0 stays a keyboard, which the scanner silences itself while feature FE is 1.
 * Output reports go to the OUT endpoint only; control SET_REPORT is used for the feature report, never for report 04.
 */
internal class Cem200UsbLink private constructor(
    private val connection: UsbDeviceConnection,
    private val hid: UsbInterface,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
    private val onMessage: (ByteArray) -> Unit,
    private val onFramingError: (String) -> Unit,
) : Cem200Link {
    private val running = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val reader = Thread(::read, "cem200-usb-reader").also { it.start() }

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

    override suspend fun readFeature(): Int? = withContext(Dispatchers.IO) {
        val buffer = ByteArray(2)
        val read = connection.controlTransfer(0xA1, GET_REPORT, FEATURE_VALUE, hid.id, buffer, buffer.size, CONTROL_TIMEOUT_MS)
        if (read == 2 && (buffer[0].toInt() and 0xFF) == FEATURE_REPORT_ID) buffer[1].toInt() and 0xFF else null
    }

    override suspend fun writeFeature(value: Int) = withContext(Dispatchers.IO) {
        val data = byteArrayOf(FEATURE_REPORT_ID.toByte(), value.toByte())
        val written = connection.controlTransfer(0x21, SET_REPORT, FEATURE_VALUE, hid.id, data, data.size, CONTROL_TIMEOUT_MS)
        if (written != data.size) throw ScannerException("usb_write_failed", "Feature report FE was not written ($written)")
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
        const val VENDOR_ID = 0x1EAB
        /** Factory keyboard mode: keyboard on interface 0, HID POS on interface 1. */
        const val PRODUCT_ID_KEYBOARD = 0x1D22

        private const val REPORT_SIZE = 64
        private const val INPUT_REPORT_ID = 0x02
        private const val OUTPUT_REPORT_ID = 0x04
        private const val FEATURE_REPORT_ID = 0xFE
        private const val MAX_COMMAND = 62
        private const val GET_REPORT = 0x01
        private const val SET_REPORT = 0x09
        /** Feature report (3) with id FE. */
        private const val FEATURE_VALUE = 0x03FE
        private const val READ_TIMEOUT_MS = 300
        private const val WRITE_TIMEOUT_MS = 1_000
        private const val CONTROL_TIMEOUT_MS = 1_000
        private const val READER_JOIN_MS = 400L
        private const val ERROR_BACKOFF_THRESHOLD = 4
        private const val ERROR_BACKOFF_MS = 25L

        fun isScanner(device: UsbDevice): Boolean = device.vendorId == VENDOR_ID && device.productId == PRODUCT_ID_KEYBOARD

        /** Opens the HID POS interface of [device]: the HID interface with an interrupt OUT endpoint. */
        fun open(usb: UsbManager, device: UsbDevice, onMessage: (ByteArray) -> Unit, onFramingError: (String) -> Unit): Cem200UsbLink {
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
            return Cem200UsbLink(connection, hid, input, output, onMessage, onFramingError)
        }
    }
}
