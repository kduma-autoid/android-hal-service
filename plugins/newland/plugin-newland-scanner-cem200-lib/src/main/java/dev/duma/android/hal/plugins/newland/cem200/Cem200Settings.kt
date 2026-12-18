package dev.duma.android.hal.plugins.newland.cem200

import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import dev.duma.android.hal.plugins.newland.nls.NlsSettings
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.checkDigit
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.preamble
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.switch
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.transmitCheckDigit

/**
 * Every setting HAL may write, and nothing else: the symbology switches, the per-symbology options and the [dev.duma.android.hal.plugins.newland.nls.NlsControl]
 * keys the driver itself uses. Factory values are from docs/spec/newland-cem200-params.tsv. Writes are always temporary (`#`).
 *
 * Left out on purpose: anything stored in flash (`@`), the factory and custom defaults (`FACDEF`, `CUS…`), the switches
 * for all symbologies at once (`ALL…`), the USB interface (`INTERF`), length limits, and the UPC add-ons, which were not
 * tried. EAN add-ons only read reliably with `requireAddOn`: without it the scanner mostly sends the code alone.
 */
internal object Cem200Settings : NlsSettings(
    symbologies = linkedMapOf(
        "EAN13" to (Key.of("E13ENA") to true),
        "EAN8" to (Key.of("EA8ENA") to true),
        "UPC_A" to (Key.of("UPAENA") to true),
        "UPC_E" to (Key.of("UPEENA") to false),
        "CODE128" to (Key.of("128ENA") to true),
        "GS1_128" to (Key.of("GS1ENA") to true),
        "CODE39" to (Key.of("C39ENA") to true),
        "CODE93" to (Key.of("C93ENA") to true),
        "ITF" to (Key.of("I25ENA") to true),
        "CODABAR" to (Key.of("CBAENA") to false),
        "CODE11" to (Key.of("C11ENA") to false),
        "GS1_DATABAR" to (Key.of("RSSENA") to true),
        "QR_CODE" to (Key.of("QRCENA") to true),
        "MICRO_QR" to (Key.of("MQRENA") to false),
        "DATA_MATRIX" to (Key.of("DMCENA") to false),
        "PDF417" to (Key.of("PDFENA") to false),
        "AZTEC" to (Key.of("AZTENA") to false),
    ),
    options = linkedMapOf(
        "EAN13" to linkedMapOf(
            "transmitCheckDigit" to transmitCheckDigit("E13CHK"),
            "addOn2" to switch("E13AD2"),
            "addOn5" to switch("E13AD5"),
            "requireAddOn" to switch("E13REQ"),
            // On from the factory, unlike the SS2222: 977… becomes the 8-character ISSN, 978/979… an ISBN (`]X0`).
            "convertToIssn" to switch("ISSENA", factory = true),
            "convertToIsbn" to switch("ISBENA", factory = true),
            // ISBN-10 also turns 979… codes, which have none, into nonsense.
            "isbnFormat" to ScannerOption.choice(Key.of("ISBT10"), linkedMapOf("isbn13" to 0, "isbn10" to 1), "isbn10"),
        ),
        "EAN8" to linkedMapOf(
            "transmitCheckDigit" to transmitCheckDigit("EA8CHK"),
            "addOn2" to switch("EA8AD2"),
            "addOn5" to switch("EA8AD5"),
            "requireAddOn" to switch("EA8REQ"),
            "convertToEan13" to switch("EA8EXP"),
        ),
        "UPC_A" to linkedMapOf(
            "preamble" to preamble("UPAPRE"),
            "transmitCheckDigit" to transmitCheckDigit("UPACHK"),
        ),
        "UPC_E" to linkedMapOf(
            "preamble" to preamble("UPEPRE"),
            "transmitCheckDigit" to transmitCheckDigit("UPECHK"),
        ),
        "CODE39" to linkedMapOf(
            "checkDigit" to checkDigit("C39CHK"),
            "transmitStartStop" to switch("C39TSC"),
            "fullAscii" to switch("C39ASC"),
        ),
        "ITF" to linkedMapOf("checkDigit" to checkDigit("I25CHK")),
        "CODABAR" to linkedMapOf(
            "checkDigit" to checkDigit("CBACHK"),
            "transmitStartStop" to switch("CBATSC"),
        ),
        "CODE11" to linkedMapOf("transmitCheckDigit" to switch("C11TCK", factory = true)),
    ),
) {
    val EAN13_CHECK_DIGIT = Key.of("E13CHK")
}
