package dev.duma.android.hal.plugins.sunmi.card

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException

/**
 * Minimal WCH CH340 USB-UART driver over Android's USB host API (vendor control requests as in
 * Linux `ch341.c` / usb-serial-for-android), fixed to 8 data bits, even parity, 1 stop bit.
 *
 * The interface is claimed with `force = true`. That also takes it away from another app holding
 * it — on Sunmi devices the Peripheral Manager's `CardRemote` service, which would otherwise type
 * every swiped card into the foreground app. The same works the other way round, so [read] reports
 * [ReadResult.Lost] once transfers start failing instead of timing out.
 */
class Ch340Uart(manager: UsbManager, private val device: UsbDevice) : Closeable {

    sealed interface ReadResult {
        class Data(val bytes: ByteArray, val length: Int) : ReadResult
        object Timeout : ReadResult
        /** Transfers fail immediately: the interface was claimed by someone else or the device is gone. */
        object Lost : ReadResult
    }

    private val usbInterface: UsbInterface
    private val inEndpoint: UsbEndpoint
    private val outEndpoint: UsbEndpoint
    private val connection: UsbDeviceConnection
    private val packet: ByteArray

    init {
        if (device.interfaceCount == 0) throw IOException("CH340 exposes no USB interface")
        usbInterface = device.getInterface(0)
        val bulk = (0 until usbInterface.endpointCount).map { usbInterface.getEndpoint(it) }
            .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        inEndpoint = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            ?: throw IOException("CH340 has no bulk IN endpoint")
        outEndpoint = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            ?: throw IOException("CH340 has no bulk OUT endpoint")
        // One packet per transfer: a transfer that times out drops whatever it had already received,
        // which with larger buffers loses whole 32-byte chunks of a card frame.
        packet = ByteArray(inEndpoint.maxPacketSize)

        connection = manager.openDevice(device) ?: throw IOException("Cannot open CH340 (permission?)")
        if (!connection.claimInterface(usbInterface, true)) {
            connection.close()
            throw IOException("Cannot claim CH340 interface")
        }
        try {
            configure()
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    private fun configure() {
        val version = ByteArray(2)
        if (controlIn(REQ_READ_VERSION, 0, 0, version) < 0) throw IOException("CH340 init failed (version)")
        controlOut(REQ_SERIAL_INIT, 0, 0, "serial init")
        setBaudRate(SunmiMsrProtocol.BAUD_RATE)
        controlOut(REQ_WRITE_REG, REG_LCR, LCR_ENABLE_RX or LCR_ENABLE_TX or LCR_CS8 or LCR_ENABLE_PAR or LCR_PAR_EVEN, "line control")
        controlOut(REQ_SERIAL_INIT, 0x501f, 0xd90a, "serial init #2")
        setBaudRate(SunmiMsrProtocol.BAUD_RATE)
        // DTR + RTS asserted (the control lines are active low).
        controlOut(REQ_MODEM_CTRL, (SCL_DTR or SCL_RTS).inv() and 0xFFFF, 0, "control lines")
    }

    private fun setBaudRate(baud: Int) {
        var factor = BAUD_BASE / baud
        var divisor = 3L
        while (factor > 0xfff0 && divisor > 0) {
            factor = factor shr 3
            divisor--
        }
        factor = 0x10000 - factor
        divisor = divisor or 0x80 // otherwise the chip waits for a full buffer
        controlOut(REQ_WRITE_REG, 0x1312, ((factor and 0xff00) or divisor).toInt(), "baud rate")
        controlOut(REQ_WRITE_REG, 0x0f2c, (factor and 0xff).toInt(), "baud rate")
    }

    private fun controlOut(request: Int, value: Int, index: Int, what: String) {
        val r = connection.controlTransfer(REQTYPE_OUT, request, value, index, null, 0, CONTROL_TIMEOUT_MS)
        if (r < 0) throw IOException("CH340 init failed ($what)")
    }

    private fun controlIn(request: Int, value: Int, index: Int, buffer: ByteArray): Int =
        connection.controlTransfer(REQTYPE_IN, request, value, index, buffer, buffer.size, CONTROL_TIMEOUT_MS)

    fun write(bytes: ByteArray) {
        val n = connection.bulkTransfer(outEndpoint, bytes, bytes.size, WRITE_TIMEOUT_MS)
        if (n != bytes.size) throw IOException("CH340 write failed ($n of ${bytes.size})")
    }

    /** Reads at most one USB packet. */
    fun read(timeoutMs: Int): ReadResult {
        val started = SystemClock.elapsedRealtime()
        val n = connection.bulkTransfer(inEndpoint, packet, packet.size, timeoutMs)
        if (n > 0) return ReadResult.Data(packet, n)
        if (n == 0) return ReadResult.Timeout
        // bulkTransfer returns -1 for a timeout and for an error alike; an error comes back at once.
        val elapsed = SystemClock.elapsedRealtime() - started
        return if (elapsed >= timeoutMs / 2) ReadResult.Timeout else ReadResult.Lost
    }

    /**
     * Sends [command] and collects the reply until the line stays quiet for [quietMs] after the
     * first byte, or nothing arrives within [timeoutMs]. Returns null on no reply.
     */
    fun transact(command: ByteArray, timeoutMs: Int = 1000, quietMs: Int = 100): ByteArray? {
        write(command)
        val reply = ByteArrayOutputStream()
        var deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            when (val r = read(READ_SLICE_MS)) {
                is ReadResult.Data -> {
                    reply.write(r.bytes, 0, r.length)
                    deadline = SystemClock.elapsedRealtime() + quietMs
                }
                ReadResult.Timeout -> Unit
                ReadResult.Lost -> throw IOException("CH340 lost while waiting for a reply")
            }
        }
        return reply.toByteArray().takeIf { it.isNotEmpty() }
    }

    override fun close() {
        try {
            connection.releaseInterface(usbInterface)
        } catch (_: Exception) {
            // Device may already be gone, or the interface taken over.
        }
        connection.close()
    }

    private companion object {
        const val REQTYPE_OUT = UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_OUT // 0x40
        const val REQTYPE_IN = UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_IN // 0xC0
        const val REQ_READ_VERSION = 0x5F
        const val REQ_WRITE_REG = 0x9A
        const val REQ_SERIAL_INIT = 0xA1
        const val REQ_MODEM_CTRL = 0xA4
        const val REG_LCR = 0x2518
        const val LCR_ENABLE_RX = 0x80
        const val LCR_ENABLE_TX = 0x40
        const val LCR_PAR_EVEN = 0x10
        const val LCR_ENABLE_PAR = 0x08
        const val LCR_CS8 = 0x03
        const val SCL_DTR = 0x20
        const val SCL_RTS = 0x40
        const val BAUD_BASE = 1532620800L
        const val CONTROL_TIMEOUT_MS = 1000
        const val WRITE_TIMEOUT_MS = 1000
        const val READ_SLICE_MS = 100
    }
}
