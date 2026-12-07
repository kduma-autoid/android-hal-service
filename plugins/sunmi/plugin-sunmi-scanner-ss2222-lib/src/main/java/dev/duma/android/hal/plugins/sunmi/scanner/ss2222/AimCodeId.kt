package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import dev.duma.android.hal.plugins.common.usbscanner.AimSymbology

/**
 * The AIM code identifier the scanner puts in front of a code (`]Q1…`), which names its symbology.
 * Only requested in data mode: in keyboard mode it would be typed out with the code.
 */
internal class AimCodeId private constructor(val id: String, val format: String) {
    companion object {
        const val LENGTH = AimSymbology.LENGTH

        /**
         * Null if [raw] does not start with one. [ean13WithoutCheckDigit] and [issn] tell which options
         * are on that make an EAN-13 as long as a UPC code.
         */
        fun of(
            raw: ByteArray,
            payloadLength: Int,
            ean13WithoutCheckDigit: Boolean = false,
            issn: Boolean = false,
        ): AimCodeId? {
            val id = AimSymbology.id(raw) ?: return null
            return AimCodeId(id, AimSymbology.format(id) { eanUpc(it, payloadLength, ean13WithoutCheckDigit, issn) })
        }

        /** The SS2222's EAN/UPC family but EAN-8, told apart by the code's length. */
        private fun eanUpc(modifier: Char, length: Int, ean13WithoutCheckDigit: Boolean, issn: Boolean): String = when {
            // With an add-on of 2 or 5 digits, each code with or without its check digit; an ISSN loses it.
            modifier == '3' -> when (length) {
                14, 15, 17, 18 -> "EAN13"
                9, 10, 12, 13 -> "EAN8"
                8 -> if (issn) "EAN13" else "UNKNOWN"
                else -> "UNKNOWN"
            }
            length == 12 && ean13WithoutCheckDigit || length == 8 && issn -> "EAN13"
            length == 13 -> "EAN13"
            // The UPC options add and drop digits: UPC-A 10 to 12 (13 with the country is its EAN-13), UPC-E 6 to 9.
            length in 10..12 -> "UPC_A"
            length in 6..9 -> "UPC_E"
            else -> "UNKNOWN"
        }
    }
}
