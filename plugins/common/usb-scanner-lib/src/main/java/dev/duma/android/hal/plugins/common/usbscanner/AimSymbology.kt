package dev.duma.android.hal.plugins.common.usbscanner

/**
 * AIM code identifiers (`]Q1…`) a scanner puts in front of a code, which name its symbology. Formats are the
 * names of the `barcodeScanner` interface.
 */
object AimSymbology {
    const val LENGTH = 3

    /** The identifier at the start of [raw], such as `]Q1`; null if it does not start with one. */
    fun id(raw: ByteArray): String? {
        if (raw.size < LENGTH || raw[0] != ']'.code.toByte()) return null
        val letter = raw[1].toInt().toChar()
        val modifier = raw[2].toInt().toChar()
        if (letter !in 'A'..'Z' && letter !in 'a'..'z') return null
        if (modifier !in '0'..'9' && modifier !in 'A'..'Z' && modifier !in 'a'..'z') return null
        return "]$letter$modifier"
    }

    /**
     * The format [id] names. `E` is one identifier for the whole EAN/UPC family but EAN-8 (`E4`): only the
     * code's length, which depends on the scanner and its options, tells the rest, so [eanUpc] gets its modifier.
     */
    fun format(id: String, eanUpc: (modifier: Char) -> String = { "UNKNOWN" }): String {
        val modifier = id[2]
        return when (id[1]) {
            'A' -> "CODE39"
            'C' -> if (modifier == '1') "GS1_128" else "CODE128"
            'E' -> if (modifier == '4') "EAN8" else eanUpc(modifier)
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
