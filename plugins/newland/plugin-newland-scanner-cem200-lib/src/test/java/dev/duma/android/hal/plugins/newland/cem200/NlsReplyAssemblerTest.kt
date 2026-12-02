package dev.duma.android.hal.plugins.newland.cem200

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
