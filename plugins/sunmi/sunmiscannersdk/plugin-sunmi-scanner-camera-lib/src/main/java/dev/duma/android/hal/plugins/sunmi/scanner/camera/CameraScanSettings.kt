package dev.duma.android.hal.plugins.sunmi.scanner.camera

import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Key
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Symbology
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import dev.duma.android.hal.plugins.common.usbscanner.ScannerOption

/**
 * Symbologies and options of Sunmi's camera decoder (`com.sunmi.camerascan`, libsunmiscan 1.5.8), and how its results
 * map to the `barcodeScanner` interface. Symbology ids are the `Symbol` constants ([Sym]); config ids the `Config` ones.
 * Factory values are the decoder's own defaults from Sunmi's documentation (DataBar Limited, not documented, off).
 */
internal object CameraScanSettings : DecoderSettings(
    symbologies = linkedMapOf(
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
    ),
    options = linkedMapOf(
        "EAN13" to linkedMapOf(
            "isbn" to ScannerOption.choice(Key(Sym.ISBN13, -1), linkedMapOf("off" to 0, "isbn10" to 1, "isbn13" to 2), "off"),
        ),
        "QR_CODE" to linkedMapOf("inverse" to inverse(Sym.QRCODE)),
        "MICRO_QR" to linkedMapOf("inverse" to inverse(Sym.MICRO_QR)),
        "DATA_MATRIX" to linkedMapOf("inverse" to inverse(Sym.DATA_MATRIX)),
        "AZTEC" to linkedMapOf("inverse" to inverse(Sym.AZTEC)),
        "HANXIN" to linkedMapOf("inverse" to inverse(Sym.HANXIN)),
    ),
    extraFactoryValues = mapOf(Key(Sym.NONE, 512) to 0),
) {
    /** `Config` constants of the decoder. */
    object Cfg {
        const val ENABLE = DecoderSettings.ENABLE
        const val ENABLE_MULTIPLE_SYMBOLS = 512
        const val ENABLE_INVERSE = 513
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

    override fun decoderWrites(key: Key, value: Int): List<Triple<Int, Int, Int>> =
        if (key == ISBN) listOf(
            Triple(Sym.ISBN10, Cfg.ENABLE, if (value == ISBN_10) 1 else 0),
            Triple(Sym.ISBN13, Cfg.ENABLE, if (value == ISBN_13) 1 else 0),
        )
        else super.decoderWrites(key, value)

    /**
     * ISBNs are EAN-13 codes (`]X0` as scanners send them). The decoder does not report AIM modifiers, so the id is
     * derived from the symbology alone.
     */
    override fun describe(code: BarcodeDecoder.Decoded): Pair<String, String?> = when (code.symbol) {
        Sym.ISBN10, Sym.ISBN13 -> "EAN13" to "]X0"
        else -> super.describe(code)
    }

    /**
     * The data of a code as the other decoders and scanners report it: the decoder gives UPC-E without its number system
     * (7 digits), HAL with it (8 digits). The number system is 0 for every UPC-E the decoder read in HAL's tests; a code
     * of number system 1 is given back as it came.
     */
    fun normalize(symbol: Int, bytes: ByteArray): ByteArray =
        if (symbol == Sym.UPCE && bytes.size == 7 && bytes.all { it in '0'.code.toByte()..'9'.code.toByte() }) {
            byteArrayOf('0'.code.toByte()) + bytes
        } else bytes

    fun describe(symbol: Int): Pair<String, String?> = describe(BarcodeDecoder.Decoded(symbol, ByteArray(0)))
}

/** Reads codes printed light on dark (inverse) as well, or only those, for the 2D symbologies that allow it. */
private fun inverse(symbol: Int) = ScannerOption.choice(
    Key(symbol, 513),
    linkedMapOf("normal" to 0, "inverseOnly" to 1, "auto" to 2),
    "auto",
)
