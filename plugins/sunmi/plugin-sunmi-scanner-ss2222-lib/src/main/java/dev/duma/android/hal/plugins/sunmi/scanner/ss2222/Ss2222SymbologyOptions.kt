package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Per-symbology options: check digits, add-ons and how EAN and UPC codes are written out. Length limits are left out on
 * purpose, writing ITF's blocks it until the scanner loses power.
 */
internal object Ss2222SymbologyOptions {
    /** [values] in the order of the parameter's value 0, 1, …; null for a plain 0/1 switch. [factory] is its value from the factory. */
    class Option(val id: Int, val values: List<String>? = null, val factory: Int = 0) {
        val maxValue: Int get() = (values?.size ?: 2) - 1

        fun decode(value: Int): JsonElement = when {
            value !in 0..maxValue -> JsonNull
            values == null -> JsonPrimitive(value == 1)
            else -> JsonPrimitive(values[value])
        }

        fun encode(name: String, value: JsonElement): Int {
            val primitive = value as? JsonPrimitive
            if (values == null) {
                val flag = primitive?.takeUnless { it.isString }?.booleanOrNull
                require(flag != null) { "$name must be a boolean" }
                return if (flag) 1 else 0
            }
            val index = primitive?.takeIf { it.isString }?.let { values.indexOf(it.content) } ?: -1
            require(index >= 0) { "$name must be one of ${values.joinToString()}" }
            return index
        }
    }

    /** What precedes the digits of a UPC code: nothing, its number system, or country and system. */
    private val PREAMBLE = listOf("none", "system", "country")

    const val EAN13_CHECK_DIGIT = 0xF216
    const val EAN13_ISSN = 0xF233

    val all: Map<String, Map<String, Option>> = linkedMapOf(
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
    val factory: JsonObject = JsonObject(
        all.mapValues { (_, options) -> JsonObject(options.mapValues { (_, option) -> option.decode(option.factory) }) },
    )

    /** Largest value that may be written to each parameter. */
    val maxValues: Map<Int, Int> = all.values.flatMap { it.values }.associate { it.id to it.maxValue }

    fun parse(params: JsonObject): Map<Int, Int> {
        require(params.isNotEmpty()) { "At least one option is required" }
        Ss2222Parameters.checkKeys(params, all.keys)
        val writes = linkedMapOf<Int, Int>()
        for ((symbology, given) in params) {
            val options = given as? JsonObject
            require(options != null && options.isNotEmpty()) { "$symbology must be an object with options" }
            val known = all.getValue(symbology)
            Ss2222Parameters.checkKeys(options, known.keys)
            for ((name, value) in options) known.getValue(name).let { writes[it.id] = it.encode("$symbology.$name", value) }
        }
        return Ss2222Parameters.validateWrites(writes)
    }
}
