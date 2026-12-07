package dev.duma.android.hal.plugins.common.camerascanner

import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOptionTable
import dev.duma.android.hal.plugins.common.usbscanner.decodeOptions
import dev.duma.android.hal.plugins.common.usbscanner.factoryValues
import dev.duma.android.hal.plugins.common.usbscanner.parseOptions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Symbology ids of the camera decoders. They are the `Symbol` constants of Sunmi's camera decoder (libsunmiscan), the
 * first decoder HAL used; every other decoder maps its own formats onto them.
 */
object Sym {
    const val NONE = 0
    const val EAN8 = 8
    const val UPCE = 9
    const val ISBN10 = 10
    const val CODE11 = 11
    const val UPCA = 12
    const val EAN13 = 13
    const val ISBN13 = 14
    const val I25 = 15
    const val CODE128 = 16
    const val CODABAR = 18
    const val CODE39 = 19
    const val CODE93 = 20
    const val DATABAR = 34
    const val DATABAR_EXP = 35
    const val DATABAR_LMT = 36
    const val PDF417 = 50
    const val MICRO_PDF417 = 51
    const val QRCODE = 52
    const val MICRO_QR = 53
    const val AZTEC = 54
    const val DATA_MATRIX = 55
    const val HANXIN = 56
}

/**
 * The symbologies and options a camera decoder has, the decoder settings HAL keeps for them, and how its results map to
 * the `barcodeScanner` interface. A setting is a `configure(symbol, config, value)` call of [BarcodeDecoder]; config
 * [ENABLE] switches a symbology, a decoder may have more.
 */
open class DecoderSettings(
    /** Symbology name of the `barcodeScanner` interface → the decoder's symbology. */
    val symbologies: Map<String, Symbology>,
    /** Options per symbology; empty if the decoder has none. */
    val options: ScannerOptionTable<Key> = linkedMapOf(),
    /** Settings HAL keeps besides the symbology switches and the options, with their factory values. */
    extraFactoryValues: Map<Key, Int> = emptyMap(),
) {
    /** One decoder setting: `configure(symbol, config, value)`. */
    data class Key(val symbol: Int, val config: Int)

    /**
     * A symbology of the decoder: its [Sym] id, its `barcodeScanner` format, the AIM id derived from it (when the
     * decoder reports none) and whether it is on from the factory.
     */
    data class Symbology(val symbol: Int, val format: String, val aimId: String?, val factory: Boolean)

    private val bySymbol: Map<Int, Symbology> = symbologies.values.associateBy { it.symbol }

    /** What [parseSymbologies] takes and what reading returns, as the decoder has it from the factory. */
    val factorySymbologies: JsonObject get() = JsonObject(symbologies.mapValues { JsonPrimitive(it.value.factory) })

    val factoryOptions: JsonObject get() = options.factoryValues()

    /** Every setting HAL keeps, with the decoder's factory value: the state HAL writes to a new decoder. */
    val factoryValues: Map<Key, Int> = LinkedHashMap<Key, Int>().apply {
        putAll(extraFactoryValues)
        for (symbology in symbologies.values) put(Key(symbology.symbol, ENABLE), if (symbology.factory) 1 else 0)
        for (option in options.values.flatMap { it.values }) put(option.id, option.factory)
    }

    /** The decoder settings for the switches in [params]. */
    fun parseSymbologies(params: JsonObject): Map<Key, Int> {
        require(params.isNotEmpty()) { "At least one setting is required" }
        JsonParams.checkKeys(params, symbologies.keys)
        return params.keys.associate { Key(symbologies.getValue(it).symbol, ENABLE) to if (JsonParams.boolean(params, it)) 1 else 0 }
    }

    fun parseOptions(params: JsonObject): Map<Key, Int> = options.parseOptions(params)

    fun decodeSymbologies(values: Map<Key, Int>): JsonObject =
        JsonObject(symbologies.mapValues { JsonPrimitive(values[Key(it.value.symbol, ENABLE)] == 1) })

    fun decodeOptions(values: Map<Key, Int>): JsonObject = options.decodeOptions { values.getValue(it) }

    /** The `configure(symbol, config, value)` calls that store [key] = [value] on the decoder. */
    open fun decoderWrites(key: Key, value: Int): List<Triple<Int, Int, Int>> = listOf(Triple(key.symbol, key.config, value))

    /**
     * The format and AIM id of [code]: the AIM id the decoder reported, else the one derived from the symbology (without
     * modifiers, which the decoder did not report).
     */
    open fun describe(code: BarcodeDecoder.Decoded): Pair<String, String?> {
        val symbology = bySymbol[code.symbol] ?: return "UNKNOWN" to code.aimId
        return symbology.format to (code.aimId ?: symbology.aimId)
    }

    companion object {
        /** Config id of a symbology's on/off switch. */
        const val ENABLE = 0
    }
}
