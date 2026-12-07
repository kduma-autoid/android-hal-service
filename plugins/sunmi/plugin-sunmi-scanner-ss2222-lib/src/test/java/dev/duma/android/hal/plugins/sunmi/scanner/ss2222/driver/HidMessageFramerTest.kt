package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class HidMessageFramerTest {
    @Test
    fun `a reply after a left-over fragment is not taken for the rest of it`() {
        val ack = SsiCodec.encode(SsiCodec.ACK, source = SsiCodec.SOURCE_SCANNER)
        val leftOver = HidReportCodec.encode(ByteArray(100) { 'A'.code.toByte() }).first()
        val reply = HidReportCodec.encode(ack).single()

        for (laterMs in listOf(100L, 1_500L)) { // within the fragment deadline, and past it
            val assembler = HidMessageAssembler()
            assertEquals(null, assembler.accept(leftOver, 0))
            assertContentEquals(ack, assembler.accept(reply, laterMs))
            // Nothing is left behind: the next message is whole.
            val code = "CODE\r".encodeToByteArray()
            assertContentEquals(code, assembler.accept(HidReportCodec.encode(code).single(), laterMs + 1))
        }
    }
}
