package dev.duma.android.hal.plugins.mlkit.scanner.camera

import com.google.mlkit.vision.barcode.common.Barcode
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Symbology
import dev.duma.android.hal.plugins.common.camerascanner.Sym

/**
 * The symbologies ML Kit reads (no GS1 DataBar, Micro QR, Code 11 or Han Xin), as the `barcodeScanner` interface names
 * them; the factory set is the one of Sunmi's camera decoder. ML Kit reports no AIM id: it is derived from the symbology.
 */
internal object MlKitSettings : DecoderSettings(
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
        "QR_CODE" to Symbology(Sym.QRCODE, "QR_CODE", "]Q1", true),
        "DATA_MATRIX" to Symbology(Sym.DATA_MATRIX, "DATA_MATRIX", "]d1", true),
        "PDF417" to Symbology(Sym.PDF417, "PDF417", "]L0", true),
        "AZTEC" to Symbology(Sym.AZTEC, "AZTEC", "]z0", true),
    ),
) {
    /** [Sym] id → ML Kit's `Barcode.FORMAT_*`. */
    val formats: Map<Int, Int> = mapOf(
        Sym.EAN13 to Barcode.FORMAT_EAN_13,
        Sym.EAN8 to Barcode.FORMAT_EAN_8,
        Sym.UPCA to Barcode.FORMAT_UPC_A,
        Sym.UPCE to Barcode.FORMAT_UPC_E,
        Sym.CODE128 to Barcode.FORMAT_CODE_128,
        Sym.CODE39 to Barcode.FORMAT_CODE_39,
        Sym.CODE93 to Barcode.FORMAT_CODE_93,
        Sym.I25 to Barcode.FORMAT_ITF,
        Sym.CODABAR to Barcode.FORMAT_CODABAR,
        Sym.QRCODE to Barcode.FORMAT_QR_CODE,
        Sym.DATA_MATRIX to Barcode.FORMAT_DATA_MATRIX,
        Sym.PDF417 to Barcode.FORMAT_PDF417,
        Sym.AZTEC to Barcode.FORMAT_AZTEC,
    )

    private val symbols: Map<Int, Int> = formats.entries.associate { (symbol, format) -> format to symbol }

    /** The [Sym] id of an ML Kit format; [Sym.NONE] for one HAL does not know. */
    fun symbol(format: Int): Int = symbols[format] ?: Sym.NONE
}
