package dev.duma.android.hal.plugins.newland.ns021

import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.newland.nls.NlsControl
import dev.duma.android.hal.plugins.newland.nls.NlsProtocol.Key
import dev.duma.android.hal.plugins.newland.nls.NlsSettings
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.checkDigit
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.preamble
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.switch
import dev.duma.android.hal.plugins.newland.nls.NlsSettings.Companion.transmitCheckDigit

/**
 * Every setting HAL may write on the NS021, and nothing else: the CEM200's set less what the NS021 refuses (`MQRENA`,
 * `EA8REQ`). Factory values are the scanner's own answers to `&`, in docs/spec/newland-ns021-params.tsv; they differ
 * from the CEM200's (Data Matrix, PDF417, Aztec and UPC-E on; Code 93, ITF and DataBar off; ISBN-13). Writes are
 * always temporary (`#`).
 */
internal object Ns021Settings : NlsSettings(
    symbologies = linkedMapOf(
        "EAN13" to (Key.of("E13ENA") to true),
        "EAN8" to (Key.of("EA8ENA") to true),
        "UPC_A" to (Key.of("UPAENA") to true),
        "UPC_E" to (Key.of("UPEENA") to true),
        "CODE128" to (Key.of("128ENA") to true),
        "GS1_128" to (Key.of("GS1ENA") to true),
        "CODE39" to (Key.of("C39ENA") to true),
        "CODE93" to (Key.of("C93ENA") to false),
        "ITF" to (Key.of("I25ENA") to false),
        "CODABAR" to (Key.of("CBAENA") to false),
        "CODE11" to (Key.of("C11ENA") to false),
        "GS1_DATABAR" to (Key.of("RSSENA") to false),
        "QR_CODE" to (Key.of("QRCENA") to true),
        "DATA_MATRIX" to (Key.of("DMCENA") to true),
        "PDF417" to (Key.of("PDFENA") to true),
        "AZTEC" to (Key.of("AZTENA") to true),
    ),
    options = linkedMapOf(
        "EAN13" to linkedMapOf(
            "transmitCheckDigit" to transmitCheckDigit(EAN13_CHECK_DIGIT_NAME),
            "addOn2" to switch("E13AD2"),
            "addOn5" to switch("E13AD5"),
            "requireAddOn" to switch("E13REQ"),
            "convertToIssn" to switch("ISSENA", factory = true),
            "convertToIsbn" to switch("ISBENA", factory = true),
            "isbnFormat" to ScannerOption.choice(Key.of("ISBT10"), linkedMapOf("isbn13" to 0, "isbn10" to 1), "isbn13"),
        ),
        "EAN8" to linkedMapOf(
            "transmitCheckDigit" to transmitCheckDigit("EA8CHK"),
            "addOn2" to switch("EA8AD2"),
            "addOn5" to switch("EA8AD5"),
            "convertToEan13" to switch("EA8EXP"),
        ),
        "UPC_A" to linkedMapOf(
            "preamble" to preamble("UPAPRE", factory = "country"),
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
    // SCNENA keeps the handheld from reading between HAL's sessions, its trigger button included.
    control = NlsControl.allowed + (NlsControl.READING to { it in 0..1 }),
) {
    val EAN13_CHECK_DIGIT = Key.of(EAN13_CHECK_DIGIT_NAME)
}

private const val EAN13_CHECK_DIGIT_NAME = "E13CHK"
