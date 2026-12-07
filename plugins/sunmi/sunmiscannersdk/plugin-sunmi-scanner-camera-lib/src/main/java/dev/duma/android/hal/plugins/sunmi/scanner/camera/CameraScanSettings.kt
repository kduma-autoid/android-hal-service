package dev.duma.android.hal.plugins.sunmi.scanner.camera

import dev.duma.android.hal.plugins.common.usbscanner.JsonParams
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOptionTable
import dev.duma.android.hal.plugins.common.usbscanner.decodeOptions
import dev.duma.android.hal.plugins.common.usbscanner.factoryValues
import dev.duma.android.hal.plugins.common.usbscanner.parseOptions
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Symbologies and options of Sunmi's camera decoder (`com.sunmi.camerascan`, libsunmiscan 1.5.8), and how its results
 * map to the `barcodeScanner` interface. Symbology ids are the `Symbol` constants; config ids the `Config` ones.
 * Factory values are the decoder's own defaults from Sunmi's documentation (DataBar Limited, not documented, off).
 */
internal object CameraScanSettings {
    /** `Symbol` constants of the decoder. */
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

    /** `Config` constants of the decoder. */
    object Cfg {
        const val ENABLE = 0
        const val ENABLE_MULTIPLE_SYMBOLS = 512
        const val ENABLE_INVERSE = 513
    }

    /** One decoder setting: `setConfig(symbol, config, value)`. */
    data class Key(val symbol: Int, val config: Int)

    /** A symbology of the decoder: its `Symbol` id, its `barcodeScanner` format and AIM id, and if it is on from the factory. */
    data class Symbology(val symbol: Int, val format: String, val aimId: String, val factory: Boolean)

    /** Symbology name of the `barcodeScanner` interface → the decoder's symbology. */
    val symbologies: Map<String, Symbology> = linkedMapOf(
        "EAN13" to Symbology(Sym.EAN13, "EAN13", "]E0", true),
        "EAN8" to Symbology(Sym.EAN8, "EAN8", "]E4", true),
        "UPC_A" to Symbology(Sym.UPCA, "UPC_A", "]E0", true),
        "UPC_E" to Symbology(Sym.UPCE, "UPC_E", "]E0", true),
        "CODE128" to Symbology(Sym.CODE128, "CODE128", "]C0", true),
        "CODE39" to Symbology(Sym.CODE39, "CODE39", "]A0", true),
        "CODE93" to Symbology(Sym.CODE93, "CODE93", "]G0", true),
        "ITF" to Symbology(Sym.I25, "ITF", "]I0", false),
        "CODABAR" to Symbology(Sym.CODABAR, "CODABAR", "]F0", true),
        "CODE11" to Symbology(Sym.CODE11, "CODE11", "]H0", false),
        "GS1_DATABAR" to Symbology(Sym.DATABAR, "GS1_DATABAR", "]e0", true),
        "GS1_DATABAR_EXPANDED" to Symbology(Sym.DATABAR_EXP, "GS1_DATABAR_EXPANDED", "]e0", true),
        "GS1_DATABAR_LIMITED" to Symbology(Sym.DATABAR_LMT, "GS1_DATABAR_LIMITED", "]e0", false),
        "QR_CODE" to Symbology(Sym.QRCODE, "QR_CODE", "]Q1", true),
        "MICRO_QR" to Symbology(Sym.MICRO_QR, "MICRO_QR", "]Q1", true),
        "DATA_MATRIX" to Symbology(Sym.DATA_MATRIX, "DATA_MATRIX", "]d1", true),
        "PDF417" to Symbology(Sym.PDF417, "PDF417", "]L0", true),
        "MICRO_PDF417" to Symbology(Sym.MICRO_PDF417, "MICRO_PDF417", "]L0", false),
        "AZTEC" to Symbology(Sym.AZTEC, "AZTEC", "]z0", true),
        "HANXIN" to Symbology(Sym.HANXIN, "HANXIN", "]h0", false),
    )

    private val bySymbol: Map<Int, Symbology> = symbologies.values.associateBy { it.symbol }

    /** What [parseSymbologies] takes and what reading returns, as the decoder has it from the factory. */
    val factorySymbologies: JsonObject = JsonObject(symbologies.mapValues { JsonPrimitive(it.value.factory) })

    /** The decoder settings for the switches in [params]. */
    fun parseSymbologies(params: JsonObject): Map<Key, Int> {
        require(params.isNotEmpty()) { "At least one setting is required" }
        JsonParams.checkKeys(params, symbologies.keys)
        return params.keys.associate { Key(symbologies.getValue(it).symbol, Cfg.ENABLE) to if (JsonParams.boolean(params, it)) 1 else 0 }
    }

    /**
     * ISBN conversion of EAN-13 978/979 codes. The decoder has a switch for ISBN-10 and one for ISBN-13 that may not
     * both be on, so HAL stores one value under this key and writes both switches from it.
     */
    val ISBN = Key(Sym.ISBN13, ISBN_MODE)
    const val ISBN_OFF = 0
    const val ISBN_10 = 1
    const val ISBN_13 = 2
    private const val ISBN_MODE = -1

    /** Reads codes printed light on dark (inverse) as well, or only those, for the 2D symbologies that allow it. */
    private fun inverse(symbol: Int) = ScannerOption.choice(
        Key(symbol, Cfg.ENABLE_INVERSE),
        linkedMapOf("normal" to 0, "inverseOnly" to 1, "auto" to 2),
        "auto",
    )

    val options: ScannerOptionTable<Key> = linkedMapOf(
        "EAN13" to linkedMapOf(
            "isbn" to ScannerOption.choice(ISBN, linkedMapOf("off" to ISBN_OFF, "isbn10" to ISBN_10, "isbn13" to ISBN_13), "off"),
        ),
        "QR_CODE" to linkedMapOf("inverse" to inverse(Sym.QRCODE)),
        "MICRO_QR" to linkedMapOf("inverse" to inverse(Sym.MICRO_QR)),
        "DATA_MATRIX" to linkedMapOf("inverse" to inverse(Sym.DATA_MATRIX)),
        "AZTEC" to linkedMapOf("inverse" to inverse(Sym.AZTEC)),
        "HANXIN" to linkedMapOf("inverse" to inverse(Sym.HANXIN)),
    )

    val factoryOptions: JsonObject get() = options.factoryValues()

    fun parseOptions(params: JsonObject): Map<Key, Int> = options.parseOptions(params)

    /** Every setting HAL keeps, with the decoder's factory value: the state HAL writes to a new decoder. */
    val factoryValues: Map<Key, Int> = LinkedHashMap<Key, Int>().apply {
        put(Key(Sym.NONE, Cfg.ENABLE_MULTIPLE_SYMBOLS), 0)
        for (symbology in symbologies.values) put(Key(symbology.symbol, Cfg.ENABLE), if (symbology.factory) 1 else 0)
        for (option in options.values.flatMap { it.values }) put(option.id, option.factory)
    }

    fun decodeSymbologies(values: Map<Key, Int>): JsonObject =
        JsonObject(symbologies.mapValues { JsonPrimitive(values[Key(it.value.symbol, Cfg.ENABLE)] == 1) })

    fun decodeOptions(values: Map<Key, Int>): JsonObject = options.decodeOptions { values.getValue(it) }

    /** The `setConfig(symbol, config, value)` calls that store [key] = [value] on the decoder. */
    fun decoderWrites(key: Key, value: Int): List<Triple<Int, Int, Int>> =
        if (key == ISBN) listOf(
            Triple(Sym.ISBN10, Cfg.ENABLE, if (value == ISBN_10) 1 else 0),
            Triple(Sym.ISBN13, Cfg.ENABLE, if (value == ISBN_13) 1 else 0),
        )
        else listOf(Triple(key.symbol, key.config, value))

    /**
     * The format and AIM id of a code the decoder reported as [symbol]. ISBNs are EAN-13 codes (`]X0` as scanners
     * send them). The decoder does not report AIM modifiers, so the id is derived from the symbology alone.
     */
    fun describe(symbol: Int): Pair<String, String?> = when (symbol) {
        Sym.ISBN10, Sym.ISBN13 -> "EAN13" to "]X0"
        else -> bySymbol[symbol]?.let { it.format to it.aimId } ?: ("UNKNOWN" to null)
    }
}
