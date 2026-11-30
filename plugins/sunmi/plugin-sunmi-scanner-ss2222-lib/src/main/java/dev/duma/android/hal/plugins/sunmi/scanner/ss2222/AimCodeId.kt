package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

/**
 * The AIM code identifier the scanner puts in front of a code (`]Q1…`), which names its symbology.
 * Only requested in data mode: in keyboard mode it would be typed out with the code.
 */
internal class AimCodeId private constructor(val id: String, val format: String) {
    companion object {
        const val LENGTH = 3

        /** Null if [raw] does not start with one. */
        fun of(raw: ByteArray, payloadLength: Int): AimCodeId? {
            if (raw.size < LENGTH || raw[0] != ']'.code.toByte()) return null
            val letter = raw[1].toInt().toChar()
            val modifier = raw[2].toInt().toChar()
            if (letter !in 'A'..'Z' && letter !in 'a'..'z') return null
            if (modifier !in '0'..'9' && modifier !in 'A'..'Z' && modifier !in 'a'..'z') return null
            return AimCodeId("]$letter$modifier", format(letter, modifier, payloadLength))
        }

        private fun format(letter: Char, modifier: Char, length: Int): String = when (letter) {
            'A' -> "CODE39"
            'C' -> if (modifier == '1') "GS1_128" else "CODE128"
            // One identifier for the whole EAN/UPC family but EAN-8; the length tells the rest.
            'E' -> when {
                modifier == '4' -> "EAN8"
                length == 13 -> "EAN13"
                // The UPC options add and drop digits: UPC-A 10 to 12 (13 with the country is its EAN-13), UPC-E 6 to 9.
                length in 10..12 -> "UPC_A"
                length in 6..9 -> "UPC_E"
                else -> "UNKNOWN"
            }
            'F' -> "CODABAR"
            'H' -> "CODE11"
            'I' -> "ITF"
            'L' -> "PDF417"
            'Q' -> "QR_CODE"
            'd' -> "DATA_MATRIX"
            'e' -> "GS1_DATABAR"
            else -> "UNKNOWN"
        }
    }
}
