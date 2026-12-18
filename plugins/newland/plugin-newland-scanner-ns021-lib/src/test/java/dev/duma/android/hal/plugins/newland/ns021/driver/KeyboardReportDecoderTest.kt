package dev.duma.android.hal.plugins.newland.ns021.driver

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyboardReportDecoderTest {
    /** Key names as `getevent` printed them for the NS021 on FLEX 3 (2026-12-16), `S+` with Shift. */
    private val usages = buildMap {
        ('A'..'Z').forEachIndexed { i, c -> put(c.toString(), 0x04 + i) }
        "1234567890".forEachIndexed { i, c -> put(c.toString(), 0x1E + i) }
        (1..12).forEach { put("F$it", if (it <= 10) 0x39 + it else 0x44 + it - 11) }
        putAll(mapOf("ENTER" to 0x28, "SPACE" to 0x2C, "MINUS" to 0x2D, "SEMICOLON" to 0x33, "GRAVE" to 0x35, "DOT" to 0x37,
            "TAB" to 0x2B, "DOWN" to 0x51, "CAPSLOCK" to 0x39, "INSERT" to 0x49, "BACKSPACE" to 0x2A))
    }

    /** Each key as the scanner sends it: one report with the key (and Shift) down, one with everything up. */
    private fun reports(keys: String): List<ByteArray> = keys.split(' ').flatMap { name ->
        val shift = name.startsWith("S+")
        if (name == "LEFTALT") return@flatMap listOf(byteArrayOf(0x04, 0, 0, 0, 0, 0, 0, 0), ByteArray(8))
        val usage = usages.getValue(name.removePrefix("S+"))
        listOf(byteArrayOf(if (shift) 0x02 else 0, 0, usage.toByte(), 0, 0, 0, 0, 0), ByteArray(8))
    }

    private fun decode(keys: String): String {
        val decoder = KeyboardReportDecoder()
        return reports(keys).joinToString("") { String(decoder.accept(it), Charsets.ISO_8859_1) }
    }

    @Test
    fun `the product information and a code typed by ND01206303384 decode to their text`() {
        // Its answer to the @QRYSYS setup code, then an EAN-13, from getevent (keys.log / keys2.log).
        val typed = "S+2 S+Q S+R S+Y S+S S+Y S+S S+P R O D U C T SPACE S+N A M E S+SEMICOLON SPACE S+N S+S 0 2 1 ENTER DOWN " +
            "S+F I R M W A R E SPACE S+V E R S I O N S+SEMICOLON SPACE 1 DOT 0 0 DOT 0 1 3 ENTER DOWN " +
            "S+M A N U F A C T U R I N G SPACE S+D A T E S+SEMICOLON SPACE 2 0 2 0 MINUS 0 6 MINUS 1 1 ENTER DOWN SEMICOLON " +
            "6 9 7 4 7 7 4 3 3 8 0 3 1 ENTER"
        assertEquals(
            "@QRYSYSProduct Name: NS021\r\nFirmware Version: 1.00.013\r\nManufacturing Date: 2020-06-11\r\n;6974774338031\r",
            decode(typed),
        )
    }

    @Test
    fun `control characters come as the manual's function keys`() {
        // Part of ND10213L02490's binary QRYSYS in keyboard mode: F5 F2 F2 ! CapsLock Down F10 ` Insert Shift+Tab.
        assertContentEquals(
            byteArrayOf(0x1A, 0x17, 0x17, 0x21, 0x02, 0x0A, 0x1F, 0x60, 0x0E, 0x14, 0x13, 0x03),
            KeyboardReportDecoder().let { d -> reports("F5 F2 F2 S+1 CAPSLOCK DOWN F10 GRAVE INSERT S+TAB BACKSPACE LEFTALT").flatMap { d.accept(it).toList() }.toByteArray() },
        )
    }

    @Test
    fun `a key counts once while it stays down, rollover and odd reports are ignored`() {
        val decoder = KeyboardReportDecoder()
        assertEquals("a", String(decoder.accept(byteArrayOf(0, 0, 0x04, 0, 0, 0, 0, 0))))
        assertEquals("b", String(decoder.accept(byteArrayOf(0, 0, 0x04, 0x05, 0, 0, 0, 0))))
        assertEquals("", String(decoder.accept(byteArrayOf(0, 0, 1, 1, 1, 1, 1, 1))))
        assertEquals("", String(decoder.accept(byteArrayOf(0, 0, 0x04))))
        assertEquals("", String(decoder.accept(ByteArray(8))))
        assertEquals("A", String(decoder.accept(byteArrayOf(0x20, 0, 0x04, 0, 0, 0, 0, 0)))) // right Shift
    }

    @Test
    fun `codes end with CR, or when the keys stop coming`() {
        val codes = KeystrokeAssembler(idleMs = 300)
        assertEquals(emptyList(), codes.accept("590123".toByteArray(), 0))
        assertEquals(listOf("5901234123457\r"), codes.accept("4123457\rAB".toByteArray(), 10).map { String(it) })
        assertNull(codes.poll(200))
        assertEquals("AB", codes.poll(400)?.let { String(it) })
        assertNull(codes.poll(1_000))
    }
}
