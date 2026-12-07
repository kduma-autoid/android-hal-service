package dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder

/**
 * Decodes barcodes in grayscale camera frames. One instance, used by one thread at a time: Sunmi's decoder is not
 * reentrant.
 */
internal interface BarcodeDecoder {
    /** A code found in a frame: the decoder's symbology id and the code's exact bytes. */
    class Decoded(val symbol: Int, val bytes: ByteArray)

    /** The decoder library's version, such as `V1.5.8`. */
    val version: String

    /** `setConfig(symbol, config, value)`; false if the decoder refused it. */
    fun configure(symbol: Int, config: Int, value: Int): Boolean

    /** Codes in a [width]×[height] frame of 8-bit luminance; empty if none. */
    fun decode(luminance: ByteArray, width: Int, height: Int): List<Decoded>

    fun close()
}
