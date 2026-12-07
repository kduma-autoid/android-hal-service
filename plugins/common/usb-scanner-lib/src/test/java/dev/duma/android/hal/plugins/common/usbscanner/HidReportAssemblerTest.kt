package dev.duma.android.hal.plugins.common.usbscanner

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HidReportAssemblerTest {
    private fun encode(message: ByteArray) = HidReportAssembler.encode(message, reportId = 1)

    @Test
    fun `messages across chunk boundaries round trip`() {
        for (size in listOf(1, 56, 57, 112, 113, 16 * 1024)) {
            val message = ByteArray(size) { (it and 0xFF).toByte() }
            val reports = encode(message)
            val assembler = HidReportAssembler(1)
            var result: ByteArray? = null
            reports.forEachIndexed { index, report ->
                result = assembler.accept(report, index.toLong()) ?: result
            }
            assertContentEquals(message, result, "size=$size")
            assertEquals((size + 55) / 56, reports.size)
        }
    }

    @Test
    fun `assembler rejects invalid id length and continuation`() {
        val assembler = HidReportAssembler(1)
        val invalidId = ByteArray(64).also { it[0] = 2 }
        assertFailsWith<FramingException> { assembler.accept(invalidId, 0) }

        val invalidLength = ByteArray(64).also { it[0] = 1; it[1] = 57 }
        assertFailsWith<FramingException> { assembler.accept(invalidLength, 0) }

        val invalidContinuation = ByteArray(64).also { it[0] = 1; it[63] = 2 }
        assertFailsWith<FramingException> { assembler.accept(invalidContinuation, 0) }

        val empty = ByteArray(64).also { it[0] = 1 }
        assertFailsWith<FramingException> { HidReportAssembler(1).accept(empty, 0) }
    }

    @Test
    fun `fragment deadline resets partial message`() {
        val reports = encode(ByteArray(57) { 7 })
        val assembler = HidReportAssembler(1, fragmentDeadlineMs = 1_000)
        assertNull(assembler.accept(reports[0], 100))
        assertFailsWith<FramingException> { assembler.accept(reports[1], 1_101) }

        val complete = encode(byteArrayOf(9)).single()
        assertContentEquals(byteArrayOf(9), assembler.accept(complete, 1_102))
    }

    @Test
    fun `message cap is enforced`() {
        val reports = encode(ByteArray(112))
        val assembler = HidReportAssembler(1, maxMessageSize = 100)
        assertNull(assembler.accept(reports[0], 0))
        assertFailsWith<FramingException> { assembler.accept(reports[1], 1) }
    }

    @Test
    fun `short report discards trailing fragments through message boundary`() {
        val assembler = HidReportAssembler(1)
        assertFailsWith<FramingException> { assembler.rejectShortReport(17) }

        val staleTail = encode(byteArrayOf(1, 2, 3)).single()
        assertNull(assembler.accept(staleTail, 1))

        val fresh = encode(byteArrayOf(9)).single()
        assertContentEquals(byteArrayOf(9), assembler.accept(fresh, 2))
    }

    @Test
    fun `malformed continuing report cannot turn its tail into a message`() {
        val assembler = HidReportAssembler(1)
        val malformed = ByteArray(64).also {
            it[0] = 1
            it[1] = 57
            it[63] = 1
        }
        assertFailsWith<FramingException> { assembler.accept(malformed, 0) }

        val staleTail = encode(byteArrayOf(4, 5)).single()
        assertNull(assembler.accept(staleTail, 1))
        assertContentEquals(
            byteArrayOf(6),
            assembler.accept(encode(byteArrayOf(6)).single(), 2),
        )
    }

    @Test
    fun `completed message retains epoch of its first fragment`() {
        val reports = encode(ByteArray(57) { 7 })
        val assembler = HidReportAssembler(1)

        assertNull(assembler.acceptTagged(reports[0], 0, epoch = 4))
        val completed = assembler.acceptTagged(reports[1], 1, epoch = 5)

        assertEquals(4, completed?.epoch)
    }

    @Test
    fun `a standalone message after a left-over fragment is not taken for the rest of it`() {
        val reply = byteArrayOf(0x7E, 1, 2)
        val leftOver = encode(ByteArray(100) { 'A'.code.toByte() }).first()

        for (laterMs in listOf(100L, 1_500L)) { // within the fragment deadline, and past it
            val assembler = HidReportAssembler(1) { it.first() == 0x7E.toByte() }
            assertEquals(null, assembler.accept(leftOver, 0))
            assertContentEquals(reply, assembler.accept(encode(reply).single(), laterMs))
            // Nothing is left behind: the next message is whole.
            val code = "CODE\r".encodeToByteArray()
            assertContentEquals(code, assembler.accept(encode(code).single(), laterMs + 1))
        }
    }

    @Test
    fun `report ids above 0x7F are matched`() {
        val assembler = HidReportAssembler(0xFD)
        val (first, second) = HidReportAssembler.encode(ByteArray(60) { 3 }, reportId = 0xFD)
        assertNull(assembler.accept(first, 0))
        assertContentEquals(ByteArray(60) { 3 }, assembler.accept(second, 1))
    }

    @Test
    fun `the rest of a code is still joined to its first fragment`() {
        val code = ByteArray(100) { (it + 32).toByte() }
        val assembler = HidReportAssembler(1)
        val (first, second) = encode(code)
        assertEquals(null, assembler.accept(first, 0))
        assertContentEquals(code, assembler.accept(second, 10))
    }
}
