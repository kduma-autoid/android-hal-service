package dev.duma.android.hal.plugins.sunmi.card

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SunmiMsrProtocolTest {

    private fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun ascii(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    // --- Commands (vectors captured from the module) ---

    @Test
    fun `commands match the captured bytes`() {
        assertEquals("02528303d0", SunmiMsrProtocol.CMD_STATUS.toHex())
        assertEquals("02531a01310378", SunmiMsrProtocol.CMD_ENABLE.toHex())
        assertEquals("0252220371", SunmiMsrProtocol.CMD_VERSION.toHex())
        assertEquals("02524e031d", SunmiMsrProtocol.CMD_SERIAL.toHex())
    }

    @Test
    fun `ack detection`() {
        assertTrue(SunmiMsrProtocol.isAck(hex("06")))
        assertTrue(SunmiMsrProtocol.isAck(hex("0602830200000380")))
        assertFalse(SunmiMsrProtocol.isAck(hex("15")))
        assertFalse(SunmiMsrProtocol.isAck(null))
    }

    @Test
    fun `version reply is parsed`() {
        val reply = hex("0602") + ascii("MEGAHUNT SecureHead Reader V5.0.0F-S") + hex("0349")
        assertEquals("MEGAHUNT SecureHead Reader V5.0.0F-S", SunmiMsrProtocol.parseVersion(reply))
    }

    @Test
    fun `version reply that is not one is rejected`() {
        assertNull(SunmiMsrProtocol.parseVersion(null))
        assertNull(SunmiMsrProtocol.parseVersion(hex("06")))
        assertNull(SunmiMsrProtocol.parseVersion(hex("15020000")))
        assertNull(SunmiMsrProtocol.parseVersion(hex("0602") + hex("01fe") + hex("0300")))
    }

    @Test
    fun `serial reply is parsed`() {
        val reply = hex("06024e0908") + ascii("12345678") + hex("0300")
        assertEquals("12345678", SunmiMsrProtocol.parseSerial(reply))
    }

    @Test
    fun `serial reply with a wrong code or short length is rejected`() {
        assertNull(SunmiMsrProtocol.parseSerial(hex("06024f0908") + ascii("12345678") + hex("0300")))
        assertNull(SunmiMsrProtocol.parseSerial(hex("06024e0920") + ascii("1234")))
        assertNull(SunmiMsrProtocol.parseSerial(null))
    }

    // --- Card frames (synthetic track data) ---

    private val track1 = "%B4111111111111111^DOE/JOHN^2512101123400001?"
    private val track2 = ";4111111111111111=25121011234000010001?"
    private val track3 = ";0123456789?"
    private val fullFrame = "Decode Begin\r\nT1 $track1\r\n\rT2 $track2\r\n\rT3 $track3\r\n\rDecode End\r\n"

    @Test
    fun `all three tracks are parsed`() {
        val tracks = SunmiMsrProtocol.parseTracks(fullFrame)
        assertEquals(track1, tracks.track1)
        assertEquals(track2, tracks.track2)
        assertEquals(track3, tracks.track3)
        assertEquals(track1 + track2 + track3, tracks.raw)
    }

    @Test
    fun `a missing track is null`() {
        val tracks = SunmiMsrProtocol.parseTracks("Decode Begin\r\nT1 $track1\r\n\rT3 $track3\r\n\rDecode End\r\n")
        assertEquals(track1, tracks.track1)
        assertNull(tracks.track2)
        assertEquals(track3, tracks.track3)
        assertEquals(track1 + track3, tracks.raw)
    }

    @Test
    fun `frame split into 32-byte packets is assembled once`() {
        val assembler = SunmiMsrProtocol.FrameAssembler()
        val frames = ascii(fullFrame).toList().chunked(32).flatMap { assembler.add(it.toByteArray()) }
        assertEquals(1, frames.size)
        assertEquals(track2, SunmiMsrProtocol.parseTracks(frames[0]).track2)
        assertEquals(0, assembler.droppedBytes)
    }

    @Test
    fun `tail of a frame whose start was lost is dropped`() {
        val assembler = SunmiMsrProtocol.FrameAssembler()
        val tail = fullFrame.substring(fullFrame.length - 23)
        assertTrue(assembler.add(ascii(tail)).isEmpty())
        assertTrue(assembler.droppedBytes > 0)
        // The next, complete frame still comes through.
        val frames = assembler.add(ascii(fullFrame))
        assertEquals(1, frames.size)
        assertEquals(track1, SunmiMsrProtocol.parseTracks(frames[0]).track1)
    }

    @Test
    fun `two frames in one read are both returned`() {
        val assembler = SunmiMsrProtocol.FrameAssembler()
        assertEquals(2, assembler.add(ascii(fullFrame + fullFrame)).size)
    }

    @Test
    fun `split begin marker is kept until completed`() {
        val assembler = SunmiMsrProtocol.FrameAssembler()
        assertTrue(assembler.add(ascii("Decode Be")).isEmpty())
        assertEquals(1, assembler.add(ascii(fullFrame.removePrefix("Decode Be"))).size)
    }

    @Test
    fun `runaway frame without an end is discarded`() {
        val assembler = SunmiMsrProtocol.FrameAssembler(maxFrameLength = 64)
        assertTrue(assembler.add(ascii("Decode Begin\r\n" + "x".repeat(100))).isEmpty())
        assertEquals(1, assembler.add(ascii(fullFrame)).size)
    }

    @Test
    fun `sunmi service output splits into tracks`() {
        val t = SunmiMsrProtocol.parseConcatenated("%B4111^DOE/JOHN^2512?;4111=2512?;0123?")
        assertEquals("%B4111^DOE/JOHN^2512?", t.track1)
        assertEquals(";4111=2512?", t.track2)
        assertEquals(";0123?", t.track3)
    }

    @Test
    fun `sunmi service output without track 1 starts at track 2`() {
        val t = SunmiMsrProtocol.parseConcatenated(";4111=2512?")
        assertNull(t.track1)
        assertEquals(";4111=2512?", t.track2)
        assertNull(t.track3)
    }

    @Test
    fun `sunmi service output with only track 1`() {
        val t = SunmiMsrProtocol.parseConcatenated("%TEST?")
        assertEquals("%TEST?", t.track1)
        assertNull(t.track2)
    }

    @Test
    fun `tracks print only their lengths`() {
        val tracks = SunmiMsrProtocol.Tracks("%B4111111111111111^DOE/JOHN^2512?", ";4111111111111111=2512?", null)
        assertEquals("Tracks(track1=33 chars, track2=23 chars, track3=none)", tracks.toString())
        assertFalse(tracks.toString().contains("4111"))
    }
}
