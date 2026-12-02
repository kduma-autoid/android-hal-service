package dev.duma.android.hal.plugins.common.usbscanner

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * One setting of a scanner, stored under [id]: a JSON boolean or one of a few names, each with the value the
 * scanner stores for it. [factory] is the stored value from the factory.
 */
class ScannerOption<Id> private constructor(
    val id: Id,
    private val names: List<String>?,
    /** For a switch off then on, otherwise one per name. */
    val wireValues: List<Int>,
    val factory: Int,
) {
    /** Null if the scanner stores something no name stands for. */
    fun decode(wire: Int): JsonElement {
        val index = wireValues.indexOf(wire)
        return when {
            index < 0 -> JsonNull
            names == null -> JsonPrimitive(index == 1)
            else -> JsonPrimitive(names[index])
        }
    }

    /** The value to store for [value]; [name] names the option in the error. */
    fun encode(name: String, value: JsonElement): Int {
        val primitive = value as? JsonPrimitive
        if (names == null) {
            val flag = primitive?.takeUnless { it.isString }?.booleanOrNull
            require(flag != null) { "$name must be a boolean" }
            return wireValues[if (flag) 1 else 0]
        }
        val index = primitive?.takeIf { it.isString }?.let { names.indexOf(it.content) } ?: -1
        require(index >= 0) { "$name must be one of ${names.joinToString()}" }
        return wireValues[index]
    }

    companion object {
        /** A JSON boolean, stored as [off] or [on]. */
        fun <Id> switch(id: Id, factory: Boolean = false, off: Int = 0, on: Int = 1) =
            ScannerOption(id, null, listOf(off, on), if (factory) on else off)

        /** One of [values]' names, in their order, stored as its value. */
        fun <Id> choice(id: Id, values: Map<String, Int>, factory: String): ScannerOption<Id> {
            require(values.size == values.values.toSet().size) { "Values must differ" }
            return ScannerOption(id, values.keys.toList(), values.values.toList(), values.getValue(factory))
        }
    }
}

/** Options grouped by symbology, then named: `{"EAN13":{"transmitCheckDigit":true}}` in JSON. */
typealias ScannerOptionTable<Id> = Map<String, Map<String, ScannerOption<Id>>>

/** What [parseOptions] takes and what reading returns, as a scanner with its factory settings has it. */
fun <Id> ScannerOptionTable<Id>.factoryValues(): JsonObject =
    JsonObject(mapValues { (_, options) -> JsonObject(options.mapValues { (_, option) -> option.decode(option.factory) }) })

/** Every option decoded from what [stored] reads for its id; it may suspend. */
inline fun <Id> ScannerOptionTable<Id>.decodeOptions(stored: (Id) -> Int): JsonObject =
    JsonObject(mapValues { (_, options) -> JsonObject(options.mapValues { (_, option) -> option.decode(stored(option.id)) }) })

/** The values to store for the options in [params], some of them for one or several symbologies. */
fun <Id> ScannerOptionTable<Id>.parseOptions(params: JsonObject): Map<Id, Int> {
    require(params.isNotEmpty()) { "At least one option is required" }
    JsonParams.checkKeys(params, keys)
    val writes = linkedMapOf<Id, Int>()
    for ((symbology, given) in params) {
        val options = given as? JsonObject
        require(options != null && options.isNotEmpty()) { "$symbology must be an object with options" }
        val known = getValue(symbology)
        JsonParams.checkKeys(options, known.keys)
        for ((name, value) in options) known.getValue(name).let { writes[it.id] = it.encode("$symbology.$name", value) }
    }
    return writes
}
