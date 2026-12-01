package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AimCodeIdTest {
    private fun format(code: String) =
        AimCodeId.of(code.encodeToByteArray(), payloadLength = code.length - AimCodeId.LENGTH)?.format

    @Test
    fun `names the symbology`() {
        mapOf(
            "]Q1text" to "QR_CODE", "]d1text" to "DATA_MATRIX", "]L2text" to "PDF417",
            "]C0text" to "CODE128", "]C1text" to "GS1_128", "]A0TEXT" to "CODE39", "]I0123456" to "ITF",
            "]F0123" to "CODABAR", "]H0123" to "CODE11", "]e0123" to "GS1_DATABAR", "]Z0x" to "UNKNOWN",
        ).forEach { (code, expected) -> assertEquals(expected, format(code), code) }
    }

    @Test
    fun `tells the EAN family apart by its length`() {
        assertEquals("EAN13", format("]E05901234123457"))
        assertEquals("UPC_A", format("]E0012345678905"))
        assertEquals("UPC_E", format("]E001234565"))
        assertEquals("EAN8", format("]E496385074"))
        assertEquals("UPC_A", format("]E012345678905"))
        assertEquals("UPC_E", format("]E0123456"))
        assertEquals("UPC_E", format("]E0001234565"))
        assertEquals("UPC_A", format("]E01234567890"))
        assertEquals("EAN13", format("]E00012345678905"))
    }

    @Test
    fun `an add-on keeps its code's symbology, with or without the check digit`() {
        for (code in listOf("]E3590123412345712", "]E359012341234512", "]E3590123412345752495", "]E359012341234552495")) {
            assertEquals("EAN13", format(code), code)
        }
        for (code in listOf("]E39638507412", "]E3963850712", "]E39638507452495", "]E3963850752495")) {
            assertEquals("EAN8", format(code), code)
        }
    }

    @Test
    fun `an EAN-13 made shorter by its options is still one`() {
        fun format(code: String, noCheckDigit: Boolean = false, issn: Boolean = false) = AimCodeId.of(
            code.encodeToByteArray(), code.length - AimCodeId.LENGTH, ean13WithoutCheckDigit = noCheckDigit, issn = issn,
        )?.format
        assertEquals("EAN13", format("]E0590123412345", noCheckDigit = true))
        assertEquals("EAN13", format("]E003178471", issn = true))
        assertEquals("EAN13", format("]E303178471", issn = true))
        assertEquals("UPC_A", format("]E0590123412345", issn = true))
        assertEquals("UPC_E", format("]E003178471", noCheckDigit = true))
        assertEquals("UNKNOWN", format("]E303178471"))
    }

    @Test
    fun `is absent from a plain code`() {
        for (code in listOf("5901234123457", "", "]", "]Q", "]1x", "]Q ")) assertNull(format(code), code)
    }
}
