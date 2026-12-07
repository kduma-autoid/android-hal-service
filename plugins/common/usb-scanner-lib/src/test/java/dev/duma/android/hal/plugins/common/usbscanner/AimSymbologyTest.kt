package dev.duma.android.hal.plugins.common.usbscanner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AimSymbologyTest {
    private fun format(code: String) = AimSymbology.id(code.encodeToByteArray())?.let { AimSymbology.format(it) }

    @Test
    fun `names the symbology`() {
        mapOf(
            "]Q1text" to "QR_CODE", "]d1text" to "DATA_MATRIX", "]L2text" to "PDF417",
            "]C0text" to "CODE128", "]C1text" to "GS1_128", "]A0TEXT" to "CODE39", "]I0123456" to "ITF",
            "]F0123" to "CODABAR", "]H0123" to "CODE11", "]e0123" to "GS1_DATABAR", "]Z0x" to "UNKNOWN",
            "]E496385074" to "EAN8",
        ).forEach { (code, expected) -> assertEquals(expected, format(code), code) }
    }

    @Test
    fun `leaves the rest of the EAN family to the scanner`() {
        val modifiers = mutableListOf<Char>()
        assertEquals("UPC_A", AimSymbology.format("]E0") { modifiers += it; "UPC_A" })
        assertEquals("EAN13", AimSymbology.format("]E3") { modifiers += it; "EAN13" })
        assertEquals("EAN8", AimSymbology.format("]E4") { modifiers += it; "EAN13" })
        assertEquals(listOf('0', '3'), modifiers)
        assertEquals("UNKNOWN", format("]E05901234123457"))
    }

    @Test
    fun `is absent from a plain code`() {
        for (code in listOf("5901234123457", "", "]", "]Q", "]1x", "]Q ")) assertNull(AimSymbology.id(code.encodeToByteArray()), code)
        assertEquals("]Q1", AimSymbology.id("]Q1text".encodeToByteArray()))
    }
}
