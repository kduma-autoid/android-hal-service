package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOptionTable
import dev.duma.android.hal.plugins.common.usbscanner.factoryValues
import dev.duma.android.hal.plugins.common.usbscanner.parseOptions
import kotlinx.serialization.json.JsonObject

/**
 * Per-symbology options: check digits, add-ons and how EAN and UPC codes are written out. Length limits are left out on
 * purpose, writing ITF's blocks it until the scanner loses power.
 */
internal object Ss2222SymbologyOptions {
    /** [values] in the order of the parameter's value 0, 1, …; null for a plain 0/1 switch. [factory] is its value from the factory. */
    private fun Option(id: Int, values: List<String>? = null, factory: Int = 0): ScannerOption<Int> =
        if (values == null) ScannerOption.switch(id, factory = factory == 1)
        else ScannerOption.choice(id, values.withIndex().associate { it.value to it.index }, values[factory])

    /** What precedes the digits of a UPC code: nothing, its number system, or country and system. */
    private val PREAMBLE = listOf("none", "system", "country")

    const val EAN13_CHECK_DIGIT = 0xF216
    const val EAN13_ISSN = 0xF233

    val all: ScannerOptionTable<Int> = linkedMapOf(
        "EAN13" to linkedMapOf(
            "transmitCheckDigit" to Option(EAN13_CHECK_DIGIT, factory = 1),
            "convertToIssn" to Option(EAN13_ISSN),
            "addOn2" to Option(0xF23A),
            "addOn5" to Option(0xF23B),
            "requireAddOn" to Option(0xF23C),
        ),
        "EAN8" to linkedMapOf(
            "transmitCheckDigit" to Option(0xF280, factory = 1),
            "addOn2" to Option(0xF237),
            "addOn5" to Option(0xF238),
            "requireAddOn" to Option(0xF239),
        ),
        "UPC_A" to linkedMapOf(
            "preamble" to Option(0x22, PREAMBLE, factory = 1),
            "transmitCheckDigit" to Option(0x28, factory = 1),
        ),
        "UPC_E" to linkedMapOf(
            "preamble" to Option(0x23, PREAMBLE, factory = 1),
            "transmitCheckDigit" to Option(0x29, factory = 1),
            "convertToUpcA" to Option(0x25),
        ),
        "CODE39" to linkedMapOf(
            "fullAscii" to Option(0x11),
            "verifyCheckDigit" to Option(0x30),
            "transmitCheckDigit" to Option(0x2B),
        ),
        "ITF" to linkedMapOf(
            "verifyCheckDigit" to Option(0x31),
            "transmitCheckDigit" to Option(0x2C),
        ),
        "CODABAR" to linkedMapOf("stripStartStop" to Option(0x37)),
        "CODE11" to linkedMapOf(
            "checkDigits" to Option(0x34, listOf("none", "one", "two")),
            "transmitCheckDigit" to Option(0x2F),
        ),
    )

    /** What [parse] takes and what reading returns, as a scanner with its factory settings has it. */
    val factory: JsonObject = all.factoryValues()

    /** Largest value that may be written to each parameter. */
    val maxValues: Map<Int, Int> = all.values.flatMap { it.values }.associate { it.id to it.wireValues.max() }

    fun parse(params: JsonObject): Map<Int, Int> = Ss2222Parameters.validateWrites(all.parseOptions(params))
}
