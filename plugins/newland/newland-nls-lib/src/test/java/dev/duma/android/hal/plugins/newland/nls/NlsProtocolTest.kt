package dev.duma.android.hal.plugins.newland.nls

import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Command
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.QueryKind
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Status
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NlsProtocolTest {
    private fun ascii(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)
    private fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun `commands are framed as the scanner took them`() {
        // Bytes sent to the CEM200 on FLEX 3 (docs/spec/newland-cem200-protocol.md).
        assertEquals("~\u00010000#QRYSYS;\u0003", ascii(NlsProtocol.encode(Command.ProductInfo).single()))
        assertEquals(
            "~\u00010000#E13AD2*;\u0003",
            ascii(NlsProtocol.encode(Command.Query(listOf(Key.of("E13AD2")))).single()),
        )
        assertEquals(
            "~\u00010000#SCN^;\u0003",
            ascii(NlsProtocol.encode(Command.TagQuery(listOf("SCN"), QueryKind.RANGE)).single()),
        )
    }

    @Test
    fun `stored values are queried with @ and replies to it are parsed`() {
        // NS021 ND10217500948 over HID POS: after #AIDENA1, #AIDENA* answered 1 and @AIDENA* the flash value 0.
        assertEquals(
            listOf("~\u00010000@AIDENA*;SCNMOD*;\u0003"),
            NlsProtocol.encode(Command.StoredQuery(listOf(Key.of("AIDENA"), Key.of("SCNMOD")))).map(::ascii),
        )
        val reply = NlsProtocol.parseBody(bytes("@AIDENA0\u0006;"))!!
        assertEquals("0", reply[Key.of("AIDENA")]!!.value)
    }

    @Test
    fun `settings of one tag are joined with a comma, of another with a semicolon`() {
        val frames = NlsProtocol.encode(
            Command.Write(linkedMapOf(Key.of("E13AD2") to 1, Key.of("E13REQ") to 1, Key.of("EA8EXP") to 0)),
        )
        assertEquals(listOf("~\u00010000#E13AD21,REQ1;EA8EXP0;\u0003"), frames.map(::ascii))
        assertEquals(
            "~\u00010000#SCN*;AID*;\u0003",
            ascii(NlsProtocol.encode(Command.TagQuery(listOf("SCN", "AID"))).single()),
        )
    }

    @Test
    fun `a long command is split so that each part fits an output report`() {
        val keys = (0 until 30).map { Key("E13", "A%02d".format(it)) }
        val frames = NlsProtocol.encode(Command.Write(keys.associateWith { 1 }))
        assertTrue(frames.size > 1)
        frames.forEach { frame ->
            assertTrue(frame.size <= NlsProtocol.MAX_COMMAND_SIZE)
            val text = ascii(frame)
            assertTrue(text.startsWith("~\u00010000#E13A"), text) // every part starts with its tag again
            assertTrue(text.endsWith(";\u0003"), text)
        }
        val written = frames.flatMap { ascii(it).removePrefix("~\u00010000#E13").removeSuffix(";\u0003").split(',') }
        assertEquals(keys.map { "${it.sub}1" }, written)
    }

    @Test
    fun `nothing but settings and decimal numbers reaches a command`() {
        assertFailsWith<IllegalArgumentException> { Key.of("E13CH") }
        assertFailsWith<IllegalArgumentException> { Key("E1;", "CHK") }
        assertFailsWith<IllegalArgumentException> { Key("e13", "CHK") }
        assertFailsWith<IllegalArgumentException> { NlsProtocol.encode(Command.Write(mapOf(Key.of("E13CHK") to -1))) }
        assertFailsWith<IllegalArgumentException> { NlsProtocol.encode(Command.TagQuery(listOf("E13;CUSDEF"))) }
        assertFailsWith<IllegalArgumentException> { NlsProtocol.encode(Command.Write(emptyMap())) }
    }

    @Test
    fun `replies are parsed as the scanner sent them`() {
        val write = NlsProtocol.parseBody(bytes("#E13AD21\u0006,REQ1\u0006;EA8EXP0\u0006;"))!!
        assertEquals(
            listOf(
                NlsProtocol.Entry("E13", "AD2", "1", Status.ACK),
                NlsProtocol.Entry("E13", "REQ", "1", Status.ACK),
                NlsProtocol.Entry("EA8", "EXP", "0", Status.ACK),
            ),
            write.entries,
        )
        assertTrue(write.ok)

        val group = NlsProtocol.parseBody(bytes("#SCNMOD2\u0006,INV0\u0006,ENA1\u0006,TCE0\u0006,TCT015404\u0006,TCP015004\u0006,TQT\u0006,TQP\u0006;"))!!
        assertEquals("2", group[Key.of("SCNMOD")]!!.value)
        assertEquals("015404", group[Key.of("SCNTCT")]!!.value)
        assertEquals("", group[Key.of("SCNTQP")]!!.value)

        val range = NlsProtocol.parseBody(bytes("#SCNMOD0|2-4|7|15\u0006;"))!!
        assertEquals("0|2-4|7|15", range[Key.of("SCNMOD")]!!.value)

        val info = NlsProtocol.parseBody(bytes("#QRYSYSProduct Name: NLS-CEM200-SM\r\nFirmware Version: UJ101.YM.G04.1\r\n\u0006;"))!!
        assertEquals("QRY", info.entries.single().tag)
        assertTrue(info.entries.single().value.startsWith("Product Name: NLS-CEM200-SM"))
    }

    @Test
    fun `refusals are told apart`() {
        assertEquals(Status.ENQ, NlsProtocol.parseBody(bytes("#UPEEXP\u0005;"))!!.entries.single().status)
        assertEquals(Status.ENQ, NlsProtocol.parseBody(bytes("#AMB\u0005;"))!!.entries.single().status)
        assertEquals(Status.NAK, NlsProtocol.parseBody(bytes("#E13CHK7\u0015;"))!!.entries.single().status)
        assertTrue(!NlsProtocol.parseBody(bytes("#E13AD21\u0006,CHK7\u0015;"))!!.ok)
    }

    @Test
    fun `a barcode is not taken for a reply body`() {
        assertNull(NlsProtocol.parseBody(bytes("5901234123457\r")))
        assertNull(NlsProtocol.parseBody(bytes("#HASHTAG\r")))
        assertNull(NlsProtocol.parseBody(bytes("#E13AD21;")))
        assertNull(NlsProtocol.parseBody(bytes("#E13AD21\u0006,REQ1")))
    }
}
