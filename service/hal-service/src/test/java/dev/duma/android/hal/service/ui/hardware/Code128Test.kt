package dev.duma.android.hal.service.ui.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Code128Test {

    @Test
    fun `pattern table is well formed`() {
        assertEquals(107, Code128.PATTERNS.size)
        (0..105).forEach { v ->
            val p = Code128.PATTERNS[v]
            assertEquals("pattern $v length", 6, p.length)
            assertEquals("pattern $v modules", 11, p.sumOf { it - '0' })
            // Bars (1st, 3rd, 5th element) always cover an even number of modules in Code 128.
            assertEquals("pattern $v bar parity", 0, (p[0] - '0' + (p[2] - '0') + (p[4] - '0')) % 2)
        }
        val stop = Code128.PATTERNS[Code128.STOP]
        assertEquals("2331112", stop)
        assertEquals(13, stop.sumOf { it - '0' })
        assertEquals(107, Code128.PATTERNS.toSet().size)
        assertEquals("211214", Code128.PATTERNS[Code128.START_B])
        assertEquals("114311", Code128.PATTERNS[Code128.FNC3])
    }

    @Test
    fun `symbol values and checksum of a reader-init setup code`() {
        // Start B, FNC3, "@SETUPE1"; checksum (104 + 96*1 + 32*2 + 51*3 + 37*4 + 52*5 + 53*6 + 48*7 + 37*8 + 17*9) % 103 = 74.
        assertEquals(
            listOf(104, 96, 32, 51, 37, 52, 53, 48, 37, 17, 74, 106),
            Code128.symbols("@SETUPE1", readerInit = true),
        )
    }

    @Test
    fun `symbol values and checksum of plain digits in set B`() {
        // (104 + 17*1 + 18*2 + 19*3) % 103 = 8.
        assertEquals(listOf(104, 17, 18, 19, 8, 106), Code128.symbols("123", readerInit = false))
        assertEquals(6 * 11 + 2, Code128.modules("123", readerInit = false).size)
    }

    // Module dumps made with an independent encoder: `zint -b 20 [--init] --dump -d '<content>'` (a partial last
    // hex digit is left-aligned).

    @Test
    fun `modules match zint for a reader-init code`() {
        assertModules("D2178B1B6E88D1B8B777768D139A1963AC", "@SETUPE1", readerInit = true)
    }

    @Test
    fun `modules match zint without reader init`() {
        assertModules("D218DB74468DC5BBBBB4689CD4C31D6", "@SETUPE1", readerInit = false)
    }

    @Test
    fun `modules match zint for punctuation and the top of set B`() {
        assertModules("D218A2C8650CA11EACE6CCE8D1EA4F65084D9B36645EF6D47A2F63AC", "Hello, World! ~{}", readerInit = false)
    }

    @Test
    fun `characters outside set B are refused`() {
        assertTrue(Code128.canEncode("@INTERF5"))
        assertFalse(Code128.canEncode("tab\there"))
        assertFalse(Code128.canEncode("zażółć"))
    }

    private fun assertModules(hex: String, content: String, readerInit: Boolean) {
        val modules = Code128.modules(content, readerInit)
        val bits = hex.map { it.digitToInt(16).toString(2).padStart(4, '0') }.joinToString("")
        assertTrue("zint dump covers ${modules.size} modules", bits.length in modules.size until modules.size + 4)
        assertEquals(bits.take(modules.size), modules.joinToString("") { if (it) "1" else "0" })
    }
}
