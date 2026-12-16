package dev.duma.android.hal.plugins.newland.ns021.driver

/**
 * Turns the NS021's 8-byte boot keyboard reports (modifiers, reserved, up to six key usages) into the bytes it typed,
 * as a US keyboard. The scanner sends each character as one report with the key (and Shift) down and one with all
 * keys up; a key counts when it appears, not while it stays down.
 *
 * Control characters come as the function keys of the scanner manual's table ("Function key mapping"): Enter is CR
 * (it also stands for BEL, which is not told apart), Down LF, Tab HT, F1–F10 SYN…US, and so on. Ctrl or Alt pressed on
 * their own are ENQ and ETX. Keys outside the table type nothing.
 */
internal class KeyboardReportDecoder {
    private var keysDown: Set<Int> = emptySet()
    private var modifiersDown = 0

    /** Bytes [report] typed; empty for a release or a report that is not 8 bytes. */
    fun accept(report: ByteArray): ByteArray {
        if (report.size != REPORT_SIZE) return ByteArray(0)
        val modifiers = report[0].toInt() and 0xFF
        val keys = (2 until REPORT_SIZE).map { report[it].toInt() and 0xFF }.filter { it >= FIRST_KEY }.toSet()
        // All six slots ROLLOVER: the keyboard has more keys down than it can report; keep the last good state.
        if ((2 until REPORT_SIZE).all { (report[it].toInt() and 0xFF) == ROLLOVER }) return ByteArray(0)
        val pressed = keys - keysDown
        val newModifiers = modifiers and modifiersDown.inv()
        keysDown = keys
        modifiersDown = modifiers
        val shift = modifiers and SHIFT != 0
        val out = ArrayList<Byte>(pressed.size + 1)
        if (keys.isEmpty() && newModifiers != 0) {
            if (newModifiers and CTRL != 0) out += 0x05
            if (newModifiers and ALT != 0) out += 0x03
        }
        // Several keys appearing in one report: report order is the order they went down.
        for (i in 2 until REPORT_SIZE) {
            val usage = report[i].toInt() and 0xFF
            if (usage in pressed) byteOf(usage, shift)?.let { out += it.toByte() }
        }
        return out.toByteArray()
    }

    fun reset() {
        keysDown = emptySet()
        modifiersDown = 0
    }

    companion object {
        const val REPORT_SIZE = 8
        private const val FIRST_KEY = 0x04
        private const val ROLLOVER = 0x01
        private const val CTRL = 0x01 or 0x10
        private const val SHIFT = 0x02 or 0x20
        private const val ALT = 0x04 or 0x40

        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
        private const val DIGITS = "1234567890"
        private const val DIGITS_SHIFTED = "!@#$%^&*()"
        /** Usages 0x2C–0x38, unshifted and shifted; 0x32 (non-US #) is not on a US keyboard. */
        private const val PUNCTUATION = " -=[]\\\u0000;'`,./"
        private const val PUNCTUATION_SHIFTED = " _+{}|\u0000:\"~<>?"

        /** The manual's function key mapping, as key usage → the control character it stands for. */
        private val FUNCTION_KEYS = mapOf(
            0x58 to 0x01, // keypad Enter
            0x39 to 0x02, // Caps Lock
            0x50 to 0x08, // Left
            0x51 to 0x0A, // Down
            0x4C to 0x0C, // Delete
            0x28 to 0x0D, // Enter
            0x49 to 0x0E, // Insert
            0x29 to 0x0F, // Esc
            0x44 to 0x10, // F11
            0x4A to 0x11, // Home
            0x46 to 0x12, // Print Screen
            0x2A to 0x13, // Backspace
            0x45 to 0x15, // F12
        ) + (0 until 10).associate { 0x3A + it to 0x16 + it } // F1–F10

        fun byteOf(usage: Int, shift: Boolean): Int? = when (usage) {
            in 0x04..0x1D -> LETTERS[usage - 0x04].let { if (shift) it.uppercaseChar() else it }.code
            in 0x1E..0x27 -> (if (shift) DIGITS_SHIFTED else DIGITS)[usage - 0x1E].code
            0x2B -> if (shift) 0x14 else 0x09 // Tab, Shift+Tab
            in 0x2C..0x38 -> (if (shift) PUNCTUATION_SHIFTED else PUNCTUATION)[usage - 0x2C].code.takeIf { it != 0 }
            else -> FUNCTION_KEYS[usage]
        }
    }
}

/**
 * Collects typed bytes into codes: a code ends with CR (Enter, the NS021's factory terminator), or when nothing more
 * arrives for [idleMs] (a scanner whose terminator was turned off).
 */
internal class KeystrokeAssembler(private val idleMs: Long = 300) {
    private val buffer = java.io.ByteArrayOutputStream()
    private var lastAt = 0L

    /** Codes completed by [bytes], each with its terminator CR. */
    fun accept(bytes: ByteArray, nowMs: Long): List<ByteArray> {
        val codes = ArrayList<ByteArray>()
        if (bytes.isEmpty()) return codes
        lastAt = nowMs
        for (b in bytes) {
            buffer.write(b.toInt())
            if (b == CR) {
                codes += buffer.toByteArray()
                buffer.reset()
            }
        }
        return codes
    }

    /** A code left without terminator once [idleMs] passed since its last byte; null if none. */
    fun poll(nowMs: Long): ByteArray? {
        if (buffer.size() == 0 || nowMs - lastAt < idleMs) return null
        return buffer.toByteArray().also { buffer.reset() }
    }

    fun reset() = buffer.reset()

    companion object {
        const val CR: Byte = 0x0D
    }
}
