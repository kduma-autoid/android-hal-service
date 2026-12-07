package dev.duma.android.hal.plugins.common.usbscanner

import dev.duma.android.hal.contract.CommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScannerEventsTest {
    @Test
    fun `the barcode body has the code's bytes between start and end`() {
        val raw = "]C0123\r".encodeToByteArray()
        assertEquals(
            """{"data":"123","format":"CODE128","rawData":"MTIz","aimId":"]C0"}""",
            ScannerEvents.barcode(raw, 3, raw.size - 1, "CODE128", "]C0").toString(),
        )
        assertEquals(
            """{"data":"zażółć","format":"UNKNOWN","rawData":"emHFvMOzxYLEhw=="}""",
            "zażółć".encodeToByteArray().let { ScannerEvents.barcode(it, 0, it.size, null, null) }.toString(),
        )
    }

    @Test
    fun `driver error codes are typed`() {
        mapOf(
            "command_timeout" to CommandResult.ErrorType.TIMEOUT,
            "busy" to CommandResult.ErrorType.UNAVAILABLE,
            "desynchronized" to CommandResult.ErrorType.UNAVAILABLE,
            "invalid_parameter" to CommandResult.ErrorType.BAD_REQUEST,
            "usb_io" to CommandResult.ErrorType.INTERNAL,
        ).forEach { (code, type) -> assertEquals(code, type, ScannerEvents.failure(code, "m").type) }
        assertEquals("Scanner error", ScannerEvents.failure("usb_io", null).message)
        assertEquals("usb_io", ScannerEvents.failure("usb_io", null).code)
    }

    @Test
    fun `only diagnostic methods need super access`() {
        val plain = ScannerEvents.method("vendor.scanner", "trigger", "Scan.")
        assertEquals("vendor.scanner.trigger", plain.name)
        assertFalse(plain.superRequired)
        val diagnostic = ScannerEvents.method("vendor.scanner", "raw", "Raw.", "{\"a\":1}", "{\"b\":2}", diagnostic = true)
        assertTrue(diagnostic.superRequired && diagnostic.experimental)
        assertEquals("{\"a\":1}", diagnostic.exampleParameters)
        assertEquals("{\"b\":2}", diagnostic.exampleOutput)
    }
}
