package dev.duma.android.hal.plugins.sunmi.card

import java.io.ByteArrayOutputStream

/**
 * Wire protocol of the magnetic stripe module built into Sunmi FLEX 3 and CPad (OrderPAD 3)
 * (MEGAHUNT SecureHead Reader V5.0.0F-S behind a WCH CH340 USB-UART bridge, 9600 baud 8E1).
 * Taken from Sunmi Peripheral Manager v1.0.64 (`CardService`, `MsCardUtils`) and verified on hardware.
 *
 * Commands: `STX, 'R'|'S', code, [len, data…], ETX, XOR of all previous bytes`. The module answers
 * `ACK` (0x06) followed by an `STX … ETX, BCC` frame for reads, or a bare `ACK` for sets.
 *
 * Swiped cards arrive unsolicited as ASCII:
 * `Decode Begin\r\n` · `T1 %…?\r\n\r` · `T2 ;…?\r\n\r` · `T3 ;…?\r\n\r` · `Decode End\r\n`;
 * a track the card does not have is simply left out.
 */
object SunmiMsrProtocol {
    const val VENDOR_ID = 0x1A86 // WCH
    const val PRODUCT_ID = 0x7523 // CH340

    const val BAUD_RATE = 9600

    const val STX: Byte = 0x02
    const val ETX: Byte = 0x03
    const val ACK: Byte = 0x06

    private const val READ = 'R'.code
    private const val SET = 'S'.code

    /** Sent first by Sunmi; the module answers with a short status frame. */
    val CMD_STATUS = command(READ, 0x83)
    /** Sunmi sets option 0x1A to '1' before using the reader. */
    val CMD_ENABLE = command(SET, 0x1A, byteArrayOf('1'.code.toByte()))
    /** Firmware version string, e.g. "MEGAHUNT SecureHead Reader V5.0.0F-S". */
    val CMD_VERSION = command(READ, 0x22)
    /** Module serial number. */
    val CMD_SERIAL = command(READ, 0x4E)

    private const val FRAME_BEGIN = "Decode Begin"
    private const val FRAME_END = "Decode End"

    fun command(type: Int, code: Int, data: ByteArray? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(STX.toInt())
        out.write(type)
        out.write(code)
        if (data != null) {
            out.write(data.size)
            out.write(data)
        }
        out.write(ETX.toInt())
        val body = out.toByteArray()
        return body + xor(body, 0, body.size)
    }

    private fun xor(bytes: ByteArray, from: Int, to: Int): Byte {
        var x = 0
        for (i in from until to) x = x xor (bytes[i].toInt() and 0xFF)
        return x.toByte()
    }

    /** True when [response] starts with `ACK` — what the module sends for every accepted command. */
    fun isAck(response: ByteArray?): Boolean = response != null && response.isNotEmpty() && response[0] == ACK

    /**
     * Version string from the reply to [CMD_VERSION] (`ACK, STX, ascii…, ETX, BCC`), or null when the
     * reply does not look like one — which also means the device is not this card reader.
     */
    fun parseVersion(response: ByteArray?): String? {
        if (response == null || response.size < 5 || response[0] != ACK || response[1] != STX) return null
        val end = response.indexOfLast { it == ETX }
        if (end <= 2) return null
        val text = String(response, 2, end - 2, Charsets.ISO_8859_1)
        return text.takeIf { s -> s.isNotBlank() && s.all { it.code in 0x20..0x7E } }
    }

    /**
     * Serial number from the reply to [CMD_SERIAL]: `ACK, STX, 0x4E, len, n, ascii[n]…, ETX, BCC`.
     */
    fun parseSerial(response: ByteArray?): String? {
        if (response == null || response.size < 7 || response[0] != ACK || response[1] != STX) return null
        if (response[2] != 0x4E.toByte()) return null
        val length = response[4].toInt() and 0xFF
        if (5 + length > response.size) return null
        val text = String(response, 5, length, Charsets.ISO_8859_1)
        return text.takeIf { s -> s.isNotEmpty() && s.all { it.code in 0x20..0x7E } }
    }

    /** Tracks of one swipe, with their `%`/`;` start and `?` end sentinels; null = not on the card. */
    data class Tracks(val track1: String?, val track2: String?, val track3: String?) {
        /** Present tracks concatenated, as Sunmi's default output mode reports them. */
        val raw: String get() = listOfNotNull(track1, track2, track3).joinToString("")

        /** Track lengths only: tracks hold card numbers and names, which must not reach logs. */
        override fun toString(): String =
            "Tracks(track1=${describe(track1)}, track2=${describe(track2)}, track3=${describe(track3)})"

        private fun describe(track: String?): String = track?.let { "${it.length} chars" } ?: "none"
    }

    private val TRACK1 = Regex("""%[^?]*\?""")
    private val TRACK23 = Regex("""[;][^?]*\?""")

    /**
     * Parses Sunmi's card service output: present tracks concatenated (`%…?` then `;…?` tracks). A lone
     * `;` track counts as track 2, the usual case; Sunmi's output cannot tell it from track 3.
     */
    fun parseConcatenated(raw: String): Tracks {
        val track1 = TRACK1.find(raw)
        val rest = if (track1 != null) raw.substring(track1.range.last + 1) else raw
        val others = TRACK23.findAll(rest).map { it.value }.toList()
        return Tracks(track1?.value, others.getOrNull(0), others.getOrNull(1))
    }

    private val TRACK_LINE = Regex("""T([123]) ([%;][^\r\n]*)""")

    /** Parses one `Decode Begin … Decode End` frame. */
    fun parseTracks(frame: String): Tracks {
        val tracks = arrayOfNulls<String>(3)
        for (match in TRACK_LINE.findAll(frame)) {
            val index = match.groupValues[1].toInt() - 1
            if (tracks[index] == null) tracks[index] = match.groupValues[2]
        }
        return Tracks(tracks[0], tracks[1], tracks[2])
    }

    /**
     * Collects reader output into complete `Decode Begin … Decode End` frames. Bytes before a frame
     * start (e.g. the tail of a frame whose start was lost) are dropped, as is a frame that grows past
     * [maxFrameLength] without an end marker.
     */
    class FrameAssembler(private val maxFrameLength: Int = 2048) {
        private val buffer = StringBuilder()

        /** Number of bytes dropped as not belonging to any frame, for diagnostics. */
        var droppedBytes = 0
            private set

        /** Feeds received bytes; returns the frames completed by them, in order. */
        fun add(bytes: ByteArray, length: Int = bytes.size): List<String> {
            buffer.append(String(bytes, 0, length, Charsets.ISO_8859_1))
            val frames = mutableListOf<String>()
            while (true) {
                val begin = buffer.indexOf(FRAME_BEGIN)
                if (begin < 0) {
                    // Keep a possible partial "Decode Begin" at the end, drop the rest.
                    val keep = minOf(buffer.length, FRAME_BEGIN.length - 1)
                    drop(buffer.length - keep)
                    break
                }
                if (begin > 0) drop(begin)
                val end = buffer.indexOf(FRAME_END)
                if (end < 0) {
                    if (buffer.length > maxFrameLength) drop(buffer.length)
                    break
                }
                var stop = end + FRAME_END.length
                while (stop < buffer.length && (buffer[stop] == '\r' || buffer[stop] == '\n')) stop++
                frames += buffer.substring(0, stop)
                buffer.delete(0, stop)
            }
            return frames
        }

        fun reset() {
            buffer.setLength(0)
        }

        private fun drop(count: Int) {
            if (count <= 0) return
            // Line breaks between frames are not worth reporting.
            droppedBytes += buffer.substring(0, count).count { it != '\r' && it != '\n' }
            buffer.delete(0, count)
        }
    }
}
