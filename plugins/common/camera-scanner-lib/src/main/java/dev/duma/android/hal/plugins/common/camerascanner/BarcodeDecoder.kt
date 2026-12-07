package dev.duma.android.hal.plugins.common.camerascanner

/** Decodes barcodes in grayscale camera frames. One instance, used by one thread at a time. */
interface BarcodeDecoder {
    /**
     * A code found in a frame: its [Sym] id, its exact bytes, and its AIM id (symbology identifier with modifier) if
     * the decoder reports one.
     */
    class Decoded(val symbol: Int, val bytes: ByteArray, val aimId: String? = null)

    /** The decoder library's version, such as `V1.5.8`. */
    val version: String

    /** Stores one setting, such as a symbology switch ([DecoderSettings.ENABLE]); false if the decoder refused it. */
    fun configure(symbol: Int, config: Int, value: Int): Boolean

    /** Codes in a [width]×[height] frame of 8-bit luminance; empty if none. */
    fun decode(luminance: ByteArray, width: Int, height: Int): List<Decoded>

    fun close()
}
