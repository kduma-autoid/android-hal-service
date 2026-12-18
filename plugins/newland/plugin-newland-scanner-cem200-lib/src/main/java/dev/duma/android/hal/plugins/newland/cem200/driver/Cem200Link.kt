package dev.duma.android.hal.plugins.newland.cem200.driver

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.newland.nls.NlsController
import dev.duma.android.hal.plugins.newland.nls.NlsHidPosLink
import dev.duma.android.hal.plugins.newland.nls.NlsLink
import dev.duma.android.hal.plugins.newland.nls.NlsSettings
import dev.duma.android.hal.plugins.newland.cem200.Cem200Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the controller needs of an open CEM200; faked in tests. */
internal interface Cem200Link : NlsLink {
    /** Feature report FE: 1 routes codes to reports and opens the command channel; null if it could not be read. */
    suspend fun readFeature(): Int?

    suspend fun writeFeature(value: Int)
}

/**
 * The CEM200's HID POS interface (docs/spec/newland-cem200-protocol.md §2–3). In the factory keyboard mode (`1EAB:1D22`)
 * only interface 1 is claimed: interface 0 stays a keyboard, which the scanner silences itself while feature FE is 1.
 * Control SET_REPORT is used for the feature report only, never for report 04.
 */
internal class Cem200UsbLink private constructor(parts: Parts, onMessage: (ByteArray) -> Unit, onFramingError: (String) -> Unit) :
    NlsHidPosLink(parts, onMessage, onFramingError, "cem200-usb-reader"), Cem200Link {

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

    companion object {
        const val VENDOR_ID = 0x1EAB
        /** Factory keyboard mode: keyboard on interface 0, HID POS on interface 1. */
        const val PRODUCT_ID_KEYBOARD = 0x1D22

        private const val FEATURE_REPORT_ID = 0xFE
        private const val GET_REPORT = 0x01
        private const val SET_REPORT = 0x09
        /** Feature report (3) with id FE. */
        private const val FEATURE_VALUE = 0x03FE
        private const val CONTROL_TIMEOUT_MS = 1_000

        fun isScanner(device: UsbDevice): Boolean = device.vendorId == VENDOR_ID && device.productId == PRODUCT_ID_KEYBOARD

        /** Opens the HID POS interface of [device] (interface 1; the keyboard on interface 0 is left alone). */
        fun open(usb: UsbManager, device: UsbDevice, onMessage: (ByteArray) -> Unit, onFramingError: (String) -> Unit): Cem200UsbLink =
            Cem200UsbLink(claim(usb, device), onMessage, onFramingError)
    }
}

/**
 * The CEM200's part of [NlsController]: feature report FE opens the command channel and is set back to 0 on release, so
 * the scanner types as a keyboard again. A scanner found with FE still 1 was left by a session that did not hand it back.
 */
internal class Cem200Profile(private val link: Cem200Link) : NlsController.Profile {
    override val settings: NlsSettings get() = Cem200Settings

    override suspend fun openChannel(store: NlsController.SnapshotStore): Boolean {
        val dirty = link.readFeature() == 1
        link.writeFeature(1)
        delay(FEATURE_SETTLE_MS)
        if (link.readFeature() != 1) throw ScannerException("feature_failed", "The scanner did not open its command channel")
        return dirty
    }

    override suspend fun closeChannel() = link.writeFeature(0)

    override fun checkModel(info: NlsController.DeviceInfo) {
        if (!info.model.startsWith("NLS-CEM200")) throw ScannerException("unexpected_model", "Expected NLS-CEM200, got ${info.model}")
    }

    private companion object {
        const val FEATURE_SETTLE_MS = 50L
    }
}
