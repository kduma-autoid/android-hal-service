package dev.duma.android.hal.plugins.zxingcpp.scanner.camera

import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Symbology
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import zxingcpp.BarcodeReader.Format

/**
 * The symbologies zxing-cpp reads that the `barcodeScanner` interface names (no Code 11 or Han Xin); the factory set is
 * the one of Sunmi's camera decoder. zxing-cpp reports each code's AIM id; the ones here are used only if it did not.
 */
internal object ZxingCppSettings : DecoderSettings(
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
        "GS1_DATABAR" to Symbology(Sym.DATABAR, "GS1_DATABAR", "]e0", true),
        "GS1_DATABAR_EXPANDED" to Symbology(Sym.DATABAR_EXP, "GS1_DATABAR_EXPANDED", "]e0", true),
        "GS1_DATABAR_LIMITED" to Symbology(Sym.DATABAR_LMT, "GS1_DATABAR_LIMITED", "]e0", false),
        "QR_CODE" to Symbology(Sym.QRCODE, "QR_CODE", "]Q1", true),
        "MICRO_QR" to Symbology(Sym.MICRO_QR, "MICRO_QR", "]Q1", true),
        "DATA_MATRIX" to Symbology(Sym.DATA_MATRIX, "DATA_MATRIX", "]d1", true),
        "PDF417" to Symbology(Sym.PDF417, "PDF417", "]L0", true),
        "MICRO_PDF417" to Symbology(Sym.MICRO_PDF417, "MICRO_PDF417", "]L0", false),
        "AZTEC" to Symbology(Sym.AZTEC, "AZTEC", "]z0", true),
    ),
) {
    /** [Sym] id → the zxing-cpp formats it reads. */
    val formats: Map<Int, Set<Format>> = mapOf(
        Sym.EAN13 to setOf(Format.EAN_13),
        Sym.EAN8 to setOf(Format.EAN_8),
        Sym.UPCA to setOf(Format.UPC_A),
        Sym.UPCE to setOf(Format.UPC_E),
        Sym.CODE128 to setOf(Format.CODE_128),
        Sym.CODE39 to setOf(Format.CODE_39),
        Sym.CODE93 to setOf(Format.CODE_93),
        Sym.I25 to setOf(Format.ITF),
        Sym.CODABAR to setOf(Format.CODABAR),
        Sym.DATABAR to setOf(Format.DATA_BAR),
        Sym.DATABAR_EXP to setOf(Format.DATA_BAR_EXP),
        Sym.DATABAR_LMT to setOf(Format.DATA_BAR_LTD),
        Sym.QRCODE to setOf(Format.QR_CODE),
        Sym.MICRO_QR to setOf(Format.MICRO_QR_CODE),
        Sym.DATA_MATRIX to setOf(Format.DATA_MATRIX),
        Sym.PDF417 to setOf(Format.PDF_417),
        Sym.MICRO_PDF417 to setOf(Format.MICRO_PDF_417),
        Sym.AZTEC to setOf(Format.AZTEC),
    )

    /**
     * The [Sym] id of a format zxing-cpp reported, by name; [Sym.NONE] for one HAL does not know. zxing-cpp reports
     * variants (such as `DATA_BAR_STK` or `ITF_14`) of the formats it was asked for.
     */
    fun symbol(format: String): Int = when (format) {
        "CODE_128" -> Sym.CODE128
        "CODE_39", "CODE_39_STD", "CODE_39_EXT" -> Sym.CODE39
        "CODE_93" -> Sym.CODE93
        "CODABAR" -> Sym.CODABAR
        "DATA_MATRIX" -> Sym.DATA_MATRIX
        "EAN_13", "ISBN" -> Sym.EAN13
        "EAN_8" -> Sym.EAN8
        "ITF", "ITF_14" -> Sym.I25
        "QR_CODE", "QR_CODE_MODEL_1", "QR_CODE_MODEL_2" -> Sym.QRCODE
        "MICRO_QR_CODE" -> Sym.MICRO_QR
        "UPC_A" -> Sym.UPCA
        "UPC_E" -> Sym.UPCE
        "PDF_417", "COMPACT_PDF_417" -> Sym.PDF417
        "MICRO_PDF_417" -> Sym.MICRO_PDF417
        "AZTEC", "AZTEC_CODE", "AZTEC_RUNE" -> Sym.AZTEC
        "DATA_BAR", "DATA_BAR_OMNI", "DATA_BAR_STK", "DATA_BAR_STK_OMNI" -> Sym.DATABAR
        "DATA_BAR_EXP", "DATA_BAR_EXP_STK" -> Sym.DATABAR_EXP
        "DATA_BAR_LTD" -> Sym.DATABAR_LMT
        else -> Sym.NONE
    }

    /**
     * The symbology and data of a code as the other decoders and scanners report it. zxing-cpp reports UPC-A as a 13-digit
     * EAN-13 (with a leading 0) and UPC-E expanded to 13 digits; HAL reports UPC-A with its 12 digits (when UPC-A is on)
     * and UPC-E with its 8 (number system, 6 digits, check digit).
     */
    fun normalize(symbol: Int, text: String, enabled: Set<Int>): Pair<Int, String> {
        val digits = text.length == 13 && text.all { it in '0'..'9' } && text[0] == '0'
        return when {
            !digits -> symbol to text
            symbol == Sym.EAN13 && Sym.UPCA in enabled -> Sym.UPCA to text.substring(1)
            symbol == Sym.UPCE -> symbol to (compressUpcE(text.substring(1)) ?: text)
            else -> symbol to text
        }
    }

    /** The 8-digit UPC-E of a 12-digit UPC-A, or null if it has none. */
    fun compressUpcE(upcA: String): String? {
        if (upcA.length != 12 || upcA[0] !in "01") return null
        val m = upcA.substring(1, 6)
        val p = upcA.substring(6, 11)
        val candidates = listOf(
            m.substring(0, 2) + p.substring(2, 5) + m[2],
            m.substring(0, 3) + p.substring(3, 5) + "3",
            m.substring(0, 4) + p[4] + "4",
            m.substring(0, 5) + p[4],
        )
        val middle = candidates.firstOrNull { expandUpcE(upcA[0], it) == upcA } ?: return null
        return upcA[0] + middle + upcA[11]
    }

    /** The 12-digit UPC-A of a UPC-E's number system and 6 digits, check digit computed. */
    private fun expandUpcE(numberSystem: Char, e: String): String {
        val body = when (val last = e[5]) {
            '0', '1', '2' -> e.substring(0, 2) + last + "0000" + e.substring(2, 5)
            '3' -> e.substring(0, 3) + "00000" + e.substring(3, 5)
            '4' -> e.substring(0, 4) + "00000" + e[4]
            else -> e.substring(0, 5) + "0000" + last
        }
        val first = numberSystem + body
        val sum = first.mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
        return first + ((10 - sum % 10) % 10)
    }
}
