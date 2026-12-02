package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import dev.duma.android.hal.plugins.common.usbscanner.FramingException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One open SS2222 in either USB mode (see docs/spec/sunmi-ss2222-protocol.md):
 * - [UsbMode.KEYBOARD_HID] (`324F:0113`): SSI wrapped in 64-byte HID reports on interface 1;
 * - [UsbMode.DATA] (`AF99:8001`, TTDATA): bare SSI packets on interface 0's bulk endpoints, no keyboard.
 *   Each bulk transfer (ended by a short packet) is one message.
 */
internal class AndroidUsbMessageTransport private constructor(
    val device: UsbDevice,
    val mode: UsbMode,
    private val connection: UsbDeviceConnection,
    private val controlInterface: UsbInterface,
    private val input: UsbEndpoint,
    private val output: UsbEndpoint,
    private val callbacks: Callbacks,
) : MessageTransport {
    interface Callbacks {
        fun onMessage(transport: AndroidUsbMessageTransport, message: ByteArray)
        fun onFramingError(transport: AndroidUsbMessageTransport, message: String)
    }

    val deviceKey: String = "${device.deviceId}:${device.deviceName}"
    private val running = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val scanEpoch = AtomicLong(0)
    private val writeLock = Any()
    private val fullReports = AtomicLong(0)
    private val emptyReads = AtomicLong(0)
    private val negativeReads = AtomicLong(0)
    private val shortReads = AtomicLong(0)
    private val messages = AtomicLong(0)
    private val staleMessages = AtomicLong(0)
    @Volatile private var lastReadAtMs = 0L
    @Volatile private var lastReportAtMs = 0L
    @Volatile private var lastReadResult: Int? = null
    private val reader = Reader().also { it.start() }

    /** Leaving data mode hands the scanner back in its factory keyboard mode. */
    override val releaseUsbMode: Int? get() = if (mode == UsbMode.DATA) USB_MODE_KEYBOARD_HID else null

    /** In keyboard mode the scanner types every code out before it does anything else. */
    override val outputMsPerByte: Long get() = if (mode == UsbMode.KEYBOARD_HID) KEYBOARD_MS_PER_BYTE else 0L

    override suspend fun send(message: ByteArray) = withContext(Dispatchers.IO) {
        if (closed.get()) throw DriverException("device_disconnected", "USB transport is closed")
        if (mode == UsbMode.DATA) {
            if (message.isEmpty()) throw DriverException("invalid_message", "Message must not be empty")
            synchronized(writeLock) {
                val written = connection.bulkTransfer(output, message, message.size, WRITE_TIMEOUT_MS)
                if (written != message.size) {
                    throw DriverException("usb_write_failed", "USB write returned $written of ${message.size} bytes")
                }
            }
            return@withContext
        }
        val reports = try {
            HidReportCodec.encode(message)
        } catch (e: IllegalArgumentException) {
            throw DriverException("invalid_message", e.message ?: "Invalid HID message", e)
        }
        synchronized(writeLock) {
            for (report in reports) {
                if (closed.get()) throw DriverException("device_disconnected", "USB transport is closed")
                val written = connection.bulkTransfer(output, report, report.size, WRITE_TIMEOUT_MS)
                if (written != report.size) {
                    throw DriverException("usb_write_failed", "USB write returned $written of ${report.size} bytes")
                }
            }
        }
    }

    override fun beginScanSession() {
        scanEpoch.incrementAndGet()
    }

    override fun diagnosticState(): String {
        val now = SystemClock.elapsedRealtime()
        fun age(timestamp: Long) = if (timestamp == 0L) -1L else now - timestamp
        return "USB reader=${reader.state} running=${running.get()} closed=${closed.get()} " +
            "reports=${fullReports.get()} empty=${emptyReads.get()} negative=${negativeReads.get()} " +
            "short=${shortReads.get()} messages=${messages.get()} stale=${staleMessages.get()} " +
            "lastRead=$lastReadResult lastReadAgeMs=${age(lastReadAtMs)} lastReportAgeMs=${age(lastReportAtMs)}"
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        if (!closed.compareAndSet(false, true)) return@withContext
        running.set(false)
        try {
            reader.join(READER_JOIN_MS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        try {
            connection.releaseInterface(controlInterface)
        } catch (_: Throwable) { }
        connection.close()
        if (reader.isAlive) {
            try {
                reader.join(READER_JOIN_AFTER_CLOSE_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private inner class Reader : Thread("ss2222-usb-reader") {
        override fun run() = if (mode == UsbMode.DATA) readTransfers() else readReports()

        /** Data mode: one bulk transfer is one message (a barcode ending in CR, or an SSI packet). */
        private fun readTransfers() {
            val buffer = ByteArray(DATA_TRANSFER_BUFFER)
            var consecutiveErrors = 0
            while (running.get()) {
                val read = connection.bulkTransfer(input, buffer, buffer.size, READ_TIMEOUT_MS)
                lastReadResult = read
                lastReadAtMs = SystemClock.elapsedRealtime()
                if (!running.get()) break
                if (read <= 0) {
                    if (read == 0) emptyReads.incrementAndGet() else negativeReads.incrementAndGet()
                    if (++consecutiveErrors >= ERROR_BACKOFF_THRESHOLD) {
                        try {
                            sleep(ERROR_BACKOFF_MS)
                        } catch (_: InterruptedException) {
                            interrupt()
                            break
                        }
                    }
                    continue
                }
                fullReports.incrementAndGet()
                lastReportAtMs = lastReadAtMs
                consecutiveErrors = 0
                messages.incrementAndGet()
                callbacks.onMessage(this@AndroidUsbMessageTransport, buffer.copyOf(read))
            }
        }

        private fun readReports() {
            val report = ByteArray(HidReportCodec.REPORT_SIZE)
            val assembler = HidMessageAssembler()
            var consecutiveErrors = 0
            while (running.get()) {
                val read = connection.bulkTransfer(input, report, report.size, READ_TIMEOUT_MS)
                lastReadResult = read
                lastReadAtMs = SystemClock.elapsedRealtime()
                if (!running.get()) break
                if (read != report.size) {
                    when {
                        read == 0 -> emptyReads.incrementAndGet()
                        read < 0 -> negativeReads.incrementAndGet()
                        else -> shortReads.incrementAndGet()
                    }
                    // Flex 3 reports zero-byte USB transfers between valid HID reports. No
                    // fragment was consumed, so keep the current message and its boundary.
                    // Only a positive short read has consumed a malformed/partial report.
                    if (read > 0) {
                        try {
                            assembler.rejectShortReport(read)
                        } catch (e: FramingException) {
                            callbacks.onFramingError(
                                this@AndroidUsbMessageTransport,
                                e.message ?: "Malformed HID report",
                            )
                        }
                    }
                    if (read <= 0 && ++consecutiveErrors >= ERROR_BACKOFF_THRESHOLD) {
                        try {
                            sleep(ERROR_BACKOFF_MS)
                        } catch (_: InterruptedException) {
                            interrupt()
                            break
                        }
                    }
                    continue
                }
                fullReports.incrementAndGet()
                lastReportAtMs = lastReadAtMs
                consecutiveErrors = 0
                try {
                    assembler.acceptTagged(
                        report.copyOf(),
                        SystemClock.elapsedRealtime(),
                        scanEpoch.get(),
                    )?.let { completed ->
                        messages.incrementAndGet()
                        if (completed.epoch == scanEpoch.get()) {
                            callbacks.onMessage(this@AndroidUsbMessageTransport, completed.bytes)
                        } else {
                            staleMessages.incrementAndGet()
                        }
                    }
                } catch (e: FramingException) {
                    callbacks.onFramingError(
                        this@AndroidUsbMessageTransport,
                        e.message ?: "Malformed HID report",
                    )
                }
            }
            assembler.reset()
        }
    }

    companion object {
        /** `F2 01` value of the factory keyboard + vendor HID mode. */
        const val USB_MODE_KEYBOARD_HID = 0x0E
        /** 12.5 ms per character measured, plus a margin. */
        private const val KEYBOARD_MS_PER_BYTE = 20L
        /** `F2 01` value of the TTDATA mode (no keyboard, vendor bulk). */
        const val USB_MODE_DATA = 0x0C
        const val DATA_INTERFACE_ID = 0
        const val DATA_INPUT_ENDPOINT_ADDRESS = 0x81
        const val DATA_OUTPUT_ENDPOINT_ADDRESS = 0x01
        const val CONTROL_INTERFACE_ID = 1
        const val INPUT_ENDPOINT_ADDRESS = 0x82
        const val OUTPUT_ENDPOINT_ADDRESS = 0x02

        fun open(
            usbManager: UsbManager,
            device: UsbDevice,
            callbacks: Callbacks,
        ): AndroidUsbMessageTransport = when (Ss2222Driver.usbModeOf(device)) {
            UsbMode.DATA -> openData(usbManager, device, callbacks)
            else -> openKeyboardHid(usbManager, device, callbacks)
        }

        private fun openData(
            usbManager: UsbManager,
            device: UsbDevice,
            callbacks: Callbacks,
        ): AndroidUsbMessageTransport {
            val dataInterface = (0 until device.interfaceCount)
                .map(device::getInterface)
                .singleOrNull { it.id == DATA_INTERFACE_ID }
                ?: throw DriverException("invalid_device", "SS2222 data interface 0 was not found")
            if (dataInterface.interfaceClass != UsbConstants.USB_CLASS_VENDOR_SPEC) {
                throw DriverException("invalid_device", "Interface 0 is not vendor specific")
            }
            val endpoints = (0 until dataInterface.endpointCount).map(dataInterface::getEndpoint)
            val input = endpoints.singleOrNull {
                it.address == DATA_INPUT_ENDPOINT_ADDRESS &&
                    it.direction == UsbConstants.USB_DIR_IN &&
                    it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
            } ?: throw DriverException("invalid_device", "Expected bulk IN endpoint 0x81 was not found")
            val output = endpoints.singleOrNull {
                it.address == DATA_OUTPUT_ENDPOINT_ADDRESS &&
                    it.direction == UsbConstants.USB_DIR_OUT &&
                    it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
            } ?: throw DriverException("invalid_device", "Expected bulk OUT endpoint 0x01 was not found")

            val connection = usbManager.openDevice(device)
                ?: throw DriverException("usb_open_failed", "Could not open ${device.deviceName}")
            if (!connection.claimInterface(dataInterface, true)) {
                connection.close()
                throw DriverException("usb_claim_failed", "Could not claim SS2222 interface 0")
            }
            return AndroidUsbMessageTransport(device, UsbMode.DATA, connection, dataInterface, input, output, callbacks)
        }

        private fun openKeyboardHid(
            usbManager: UsbManager,
            device: UsbDevice,
            callbacks: Callbacks,
        ): AndroidUsbMessageTransport {
            val controlInterface = (0 until device.interfaceCount)
                .map(device::getInterface)
                .singleOrNull { it.id == CONTROL_INTERFACE_ID }
                ?: throw DriverException("invalid_device", "SS2222 HID interface 1 was not found")
            if (controlInterface.interfaceClass != UsbConstants.USB_CLASS_HID) {
                throw DriverException("invalid_device", "Interface 1 is not HID")
            }
            val endpoints = (0 until controlInterface.endpointCount).map(controlInterface::getEndpoint)
            val input = endpoints.singleOrNull {
                it.address == INPUT_ENDPOINT_ADDRESS &&
                    it.direction == UsbConstants.USB_DIR_IN &&
                    it.type == UsbConstants.USB_ENDPOINT_XFER_INT &&
                    it.maxPacketSize == HidReportCodec.REPORT_SIZE
            } ?: throw DriverException("invalid_device", "Expected interrupt IN endpoint 0x82/64 was not found")
            val output = endpoints.singleOrNull {
                it.address == OUTPUT_ENDPOINT_ADDRESS &&
                    it.direction == UsbConstants.USB_DIR_OUT &&
                    it.type == UsbConstants.USB_ENDPOINT_XFER_INT &&
                    it.maxPacketSize == HidReportCodec.REPORT_SIZE
            } ?: throw DriverException("invalid_device", "Expected interrupt OUT endpoint 0x02/64 was not found")

            val connection = usbManager.openDevice(device)
                ?: throw DriverException("usb_open_failed", "Could not open ${device.deviceName}")
            if (!connection.claimInterface(controlInterface, true)) {
                connection.close()
                throw DriverException("usb_claim_failed", "Could not claim SS2222 interface 1")
            }
            return AndroidUsbMessageTransport(
                device,
                UsbMode.KEYBOARD_HID,
                connection,
                controlInterface,
                input,
                output,
                callbacks,
            )
        }

        private const val DATA_TRANSFER_BUFFER = 16 * 1024
        private const val READ_TIMEOUT_MS = 300
        private const val WRITE_TIMEOUT_MS = 1_000
        private const val READER_JOIN_MS = 400L
        private const val READER_JOIN_AFTER_CLOSE_MS = 200L
        private const val ERROR_BACKOFF_THRESHOLD = 4
        private const val ERROR_BACKOFF_MS = 25L
    }
}
