package dev.duma.android.hal.plugins.newland.nls

import dev.duma.android.hal.plugins.common.usbscanner.AimSymbology

/** How Newland firmware names symbologies in AIM ids, beyond the standard ones. */
object NlsAim {
    /**
     * The `barcodeScanner` format for an AIM id and the length of its data. `E0` is the EAN/UPC family: 13 digits
     * an EAN-13 (or a UPC-A with its country), 10–12 a UPC-A (12 an EAN-13 when HAL turned its check digit off), 6–9 a
     * UPC-E; `E3` an EAN-13 with its add-on (an EAN-8 keeps `E4`); `X0` an ISSN or ISBN, which are EAN-13 codes.
     */
    fun format(aimId: String, length: Int, ean13WithoutCheckDigit: Boolean = false): String = when (aimId[1]) {
        'X' -> "EAN13"
        'G' -> "CODE93"
        'z' -> "AZTEC"
        else -> AimSymbology.format(aimId) { modifier ->
            when {
                modifier == '3' -> "EAN13"
                length >= 13 -> "EAN13"
                length == 12 && ean13WithoutCheckDigit -> "EAN13"
                length in 10..12 -> "UPC_A"
                length in 6..9 -> "UPC_E"
                else -> "UNKNOWN"
            }
        }
    }
}
