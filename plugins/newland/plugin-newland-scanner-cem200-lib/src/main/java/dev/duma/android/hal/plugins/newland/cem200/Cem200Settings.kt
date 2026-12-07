package dev.duma.android.hal.plugins.newland.cem200

import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOptionTable
import dev.duma.android.hal.plugins.common.usbscanner.factoryValues
import dev.duma.android.hal.plugins.common.usbscanner.parseOptions
import dev.duma.android.hal.plugins.newland.cem200.NlsProtocol.Key
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Every setting HAL may write, and nothing else: the symbology switches, the per-symbology options and the few the driver
 * itself uses. Factory values are from docs/spec/newland-cem200-params.tsv. Writes are always temporary (`#`).
 *
 * Left out on purpose: anything stored in flash (`@`), the factory and custom defaults (`FACDEF`, `CUS…`), the switches
 * for all symbologies at once (`ALL…`), the USB interface (`INTERF`), length limits, and the UPC add-ons, which were not
 * tried. EAN add-ons only read reliably with `requireAddOn`: without it the scanner mostly sends the code alone.
 */
internal object Cem200Settings {
    /** Symbology name of the `barcodeScanner` interface → its enable switch, and whether it is on from the factory. */
    val symbologies: Map<String, Pair<Key, Boolean>> = linkedMapOf(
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
    )

    /** What [parseSymbologies] takes and what reading returns, as a scanner with its factory settings has it. */
    val factorySymbologies: JsonObject = JsonObject(symbologies.mapValues { JsonPrimitive(it.value.second) })

    fun parseSymbologies(params: JsonObject): Map<Key, Int> {
        require(params.isNotEmpty()) { "At least one setting is required" }
        JsonParams.checkKeys(params, symbologies.keys)
        return params.keys.associate { symbologies.getValue(it).first to if (JsonParams.boolean(params, it)) 1 else 0 }
    }

    /** A check digit stored as 1 (not sent) or 2 (sent). */
    private fun transmitCheckDigit(name: String) = ScannerOption.switch(Key.of(name), factory = true, off = 1, on = 2)

    private fun switch(name: String, factory: Boolean = false) = ScannerOption.switch(Key.of(name), factory)

    /** 0: not checked; 1: checked, then dropped; 2: checked and sent. */
    private fun checkDigit(name: String) =
        ScannerOption.choice(Key.of(name), linkedMapOf("none" to 0, "verify" to 1, "verifyAndTransmit" to 2), "none")

    /** What precedes the digits of a UPC code: nothing, its number system, or country and system. */
    private fun preamble(name: String) =
        ScannerOption.choice(Key.of(name), linkedMapOf("none" to 0, "system" to 1, "country" to 2), "system")

    val EAN13_CHECK_DIGIT = Key.of("E13CHK")

    val options: ScannerOptionTable<Key> = linkedMapOf(
        "EAN13" to linkedMapOf(
            "transmitCheckDigit" to transmitCheckDigit(EAN13_CHECK_DIGIT.toString()),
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
    )

    val factoryOptions: JsonObject get() = options.factoryValues()

    fun parseOptions(params: JsonObject): Map<Key, Int> = options.parseOptions(params)

    /** Settings the driver writes itself, with the values it may write. */
    object Control {
        val SCAN_MODE = Key.of("SCNMOD")
        val TRIGGER = Key.of("SCNTRG")
        val SESSION_TIMEOUT = Key.of("ORTSET")
        val AIM_ID = Key.of("AIDENA")
        val GOOD_READ_BEEP = Key.of("GRBENA")
        /** Do not report the same code again while it stays in view (factory: on, 300 ms, renewed while seen). */
        val REREAD_TIMEOUT = Key.of("RRDENA")

        const val MODE_LEVEL = 0
        const val MODE_SENSE = 2
        const val MODE_CONTINUOUS = 3

        /** Session time limit in ms; 0 is none. */
        const val NO_TIMEOUT = 0
        const val MAX_TIMEOUT = 3_600_000

        val allowed: Map<Key, (Int) -> Boolean> = mapOf(
            SCAN_MODE to { it in setOf(MODE_LEVEL, MODE_SENSE, MODE_CONTINUOUS) },
            TRIGGER to { it in 0..1 },
            SESSION_TIMEOUT to { it in 0..MAX_TIMEOUT },
            AIM_ID to { it in 0..1 },
            GOOD_READ_BEEP to { it in 0..1 },
            REREAD_TIMEOUT to { it in 0..1 },
        )
    }

    /** Throws [IllegalArgumentException] unless every value may be written; the same check guards every write path. */
    fun validateWrites(values: Map<Key, Int>): Map<Key, Int> {
        require(values.isNotEmpty()) { "At least one setting is required" }
        for ((key, value) in values) require(isAllowed(key, value)) { "Setting $key=$value is not writable" }
        return values
    }

    private fun isAllowed(key: Key, value: Int): Boolean {
        Control.allowed[key]?.let { return it(value) }
        if (symbologies.values.any { it.first == key }) return value in 0..1
        val option = options.values.flatMap { it.values }.firstOrNull { it.id == key } ?: return false
        return value in option.wireValues
    }

    /** Every key HAL may write; for tests and for reading their values back. */
    val writableKeys: Set<Key>
        get() = Control.allowed.keys + symbologies.values.map { it.first } + options.values.flatMap { it.values }.map { it.id }
}
