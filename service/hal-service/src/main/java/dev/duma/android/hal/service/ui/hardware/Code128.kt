package dev.duma.android.hal.service.ui.hardware

/**
 * Minimal Code 128 encoder for setup codes: code set B only (printable ASCII 32..126), with an optional leading
 * FNC3 (Reader Initialisation), which is what Newland scanners require of a setup code. No set C compression: setup
 * codes are short text, and set B keeps the encoder easy to check.
 */
object Code128 {
    const val START_B = 104
    const val FNC3 = 96
    const val STOP = 106

    /** Element widths (bar, space, bar, ...) of symbol values 0..106; 106 is the stop pattern (7 elements). */
    internal val PATTERNS: Array<String> = arrayOf(
        "212222", "222122", "222221", "121223", "121322", "131222", "122213", "122312", "132212", "221213", // 0
        "221312", "231212", "112232", "122132", "122231", "113222", "123122", "123221", "223211", "221132", // 10
        "221231", "213212", "223112", "312131", "311222", "321122", "321221", "312212", "322112", "322211", // 20
        "212123", "212321", "232121", "111323", "131123", "131321", "112313", "132113", "132311", "211313", // 30
        "231113", "231311", "112133", "112331", "132131", "113123", "113321", "133121", "313121", "211331", // 40
        "231131", "213113", "213311", "213131", "311123", "311321", "331121", "312113", "312311", "332111", // 50
        "314111", "221411", "431111", "111224", "111422", "121124", "121421", "141122", "141221", "112214", // 60
        "112412", "122114", "122411", "142112", "142211", "241211", "221114", "413111", "241112", "134111", // 70
        "111242", "121142", "121241", "114212", "124112", "124211", "411212", "421112", "421211", "212141", // 80
        "214121", "412121", "111143", "111341", "131141", "114113", "114311", "411113", "411311", "113141", // 90
        "114131", "311141", "411131", "211412", "211214", "211232", "2331112",                             // 100
    )

    /** Whether [content] fits code set B. */
    fun canEncode(content: String): Boolean = content.all { it.code in 32..126 }

    /**
     * Symbol values: Start B, FNC3 when [readerInit], the data, the checksum
     * (`(start + Σ value·position) mod 103`, positions counted from 1 after the start), Stop.
     */
    fun symbols(content: String, readerInit: Boolean): List<Int> {
        require(canEncode(content)) { "Code 128 set B encodes printable ASCII only" }
        val data = buildList {
            if (readerInit) add(FNC3)
            content.forEach { add(it.code - 32) }
        }
        val checksum = (START_B + data.withIndex().sumOf { (i, v) -> v * (i + 1) }) % 103
        return listOf(START_B) + data + checksum + STOP
    }

    /** Modules of the symbol without quiet zones, true = bar. */
    fun modules(content: String, readerInit: Boolean): BooleanArray {
        val out = ArrayList<Boolean>()
        symbols(content, readerInit).forEach { value ->
            PATTERNS[value].forEachIndexed { i, w -> repeat(w - '0') { out += i % 2 == 0 } }
        }
        return out.toBooleanArray()
    }
}
