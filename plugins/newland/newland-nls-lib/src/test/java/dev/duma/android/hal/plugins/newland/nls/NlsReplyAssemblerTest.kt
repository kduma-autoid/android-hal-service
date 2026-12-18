package dev.duma.android.hal.plugins.newland.nls

import dev.duma.android.hal.plugins.common.usbscanner.HidReportAssembler
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NlsReplyAssemblerTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    /** Input reports 02 as the CEM200 sent them for `QRYSYS` (FLEX 3, 1 December 2026); only the used bytes. */
    private val qrysysReports = listOf(
        "02060201303030300000",
        "02382351525953595350726F64756374204E616D653A204E4C532D43454D3230302D534D0D0A4669726D776172652056657273696F6E3A20554A",
        "02383130312E594D2E4730342E310D0A4465636F6465722056657273696F6E3A20372E322E31332D656D32780D0A486172647761726520566572",
        "023873696F6E3A2056312E630D0A53657269616C204E756D6265723A204D413130333836320D0A4F454D2053657269616C204E756D6265723A20",
        "02240D0A4D616E75666163747572696E6720446174653A20323032352D31322D30390D0A063B",
        "020103",
    )
    private val continued = setOf(1, 2, 3)

    private fun report(i: Int, payload: String): ByteArray = ByteArray(64).also { r ->
        hex(payload).copyInto(r)
        if (i in continued) r[63] = 1
    }

    @Test
    fun `a reply spread over reports and messages is put together`() {
        val hid = HidReportAssembler(reportId = 2)
        val replies = NlsReplyAssembler()
        val results = qrysysReports.mapIndexedNotNull { i, s -> hid.accept(report(i, s), nowMs = 0) }
            .map { replies.accept(it, awaitingReply = true) }
        assertEquals(3, results.size) // prefix, body, end: three messages
        val reply = assertIs<NlsReplyAssembler.Result.Reply>(results.last()).reply
        val info = reply.entries.single()
        assertEquals("QRY", info.tag)
        assertTrue(info.value.contains("Firmware Version: UJ101.YM.G04.1"))
        assertTrue(info.value.endsWith("Manufacturing Date: 2025-12-09\r\n"))
    }

    @Test
    fun `the NS021 sends a whole reply in one message, over continued reports`() {
        // ND10217500948 over HID POS (FLEX 3): #QRYSYS answered in four reports, the first three continued.
        val hex = listOf(
            "02 38 02 01 30 30 30 30 23 51 52 59 53 59 53 50 72 6F 64 75 63 74 20 4E 61 6D 65 3A 20 4E 53 30 32 31 0D 0A 46 69 72 6D 77 61 72 65 20 56 65 72 73 69 6F 6E 3A 20 31 2E 30 30 00 00 00 00 00 01",
            "02 38 2E 30 31 35 0D 0A 44 65 63 6F 64 65 72 20 56 65 72 73 69 6F 6E 3A 20 34 2E 37 33 2E 31 30 30 2E 42 31 32 39 44 31 0D 0A 48 61 72 64 77 61 72 65 20 56 65 72 73 69 6F 6E 00 00 00 00 00 01",
            "02 38 3A 20 56 31 2E 32 0D 0A 53 65 72 69 61 6C 20 4E 75 6D 62 65 72 3A 20 4E 44 31 30 32 31 37 35 30 30 39 34 38 0D 0A 4F 45 4D 20 53 65 72 69 61 6C 20 4E 75 6D 62 65 72 3A 00 00 00 00 00 01",
            "02 26 20 0D 0A 4D 61 6E 75 66 61 63 74 75 72 69 6E 67 20 44 61 74 65 3A 20 32 30 32 31 2D 30 37 2D 31 33 0D 0A 06 3B 03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00",
        )
        val hid = HidReportAssembler(reportId = 0x02)
        val message = hex.map { line -> ByteArray(64) { line.split(' ')[it].toInt(16).toByte() } }
            .firstNotNullOf { hid.accept(it, 0) }
        val replies = NlsReplyAssembler()
        val result = assertIs<NlsReplyAssembler.Result.Reply>(replies.accept(message, awaitingReply = true))
        assertTrue(result.reply.entries.single().value.contains("Serial Number: ND10217500948"))
        // A code is never taken for a reply while nothing waits.
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(message, awaitingReply = false))
        val short = byteArrayOf(0x02, 0x01, 0x30, 0x30, 0x30, 0x30) + "#AIDENA0\u0006;".toByteArray() + 0x03
        assertEquals("0", assertIs<NlsReplyAssembler.Result.Reply>(replies.accept(short, awaitingReply = true)).reply.entries.single().value)
    }

    @Test
    fun `with no command waiting everything is a barcode, even a reply's pieces`() {
        val replies = NlsReplyAssembler()
        for (message in listOf(NlsProtocol.REPLY_PREFIX, bytes("#E13AD21\u0006;"), NlsProtocol.REPLY_END)) {
            assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(message, awaitingReply = false))
        }
    }

    @Test
    fun `a barcode decoded while a command waits is passed on and the reply still completes`() {
        val replies = NlsReplyAssembler()
        val code = bytes("5901234123457\r")
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(code, awaitingReply = true))
        assertIs<NlsReplyAssembler.Result.Partial>(replies.accept(NlsProtocol.REPLY_PREFIX, awaitingReply = true))
        assertIs<NlsReplyAssembler.Result.Partial>(replies.accept(bytes("#SCNMOD3\u0006;"), awaitingReply = true))
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(bytes("#HASHTAG\r"), awaitingReply = true))
        val reply = assertIs<NlsReplyAssembler.Result.Reply>(replies.accept(NlsProtocol.REPLY_END, awaitingReply = true)).reply
        assertEquals("3", reply.entries.single().value)
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(code, awaitingReply = false))
    }

    @Test
    fun `a code that looks like a body is a barcode unless a prefix came first`() {
        val replies = NlsReplyAssembler()
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(bytes("#E13AD21\u0006;"), awaitingReply = true))
    }

    @Test
    fun `reset drops a reply in progress`() {
        val replies = NlsReplyAssembler()
        replies.accept(NlsProtocol.REPLY_PREFIX, awaitingReply = true)
        replies.reset()
        assertIs<NlsReplyAssembler.Result.Barcode>(replies.accept(NlsProtocol.REPLY_END, awaitingReply = false))
    }
}
