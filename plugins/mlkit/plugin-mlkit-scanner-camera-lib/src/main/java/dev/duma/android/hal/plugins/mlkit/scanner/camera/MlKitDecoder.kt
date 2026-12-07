package dev.duma.android.hal.plugins.mlkit.scanner.camera

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import java.util.concurrent.TimeUnit

/**
 * Google ML Kit barcode scanning with the bundled model (no Google Play services). The enabled symbologies become the
 * scanner's formats; the scanner is made again, before the next frame, when they change.
 *
 * Data is ML Kit's decoded text as UTF-8: its raw bytes are not the payload for every symbology (for QR codes they are
 * the encoded segments), so binary payloads are not exact.
 */
internal class MlKitDecoder : BarcodeDecoder {
    /** The enabled symbologies; replaced, never changed, so [decode] can read it without the decode lock. */
    @Volatile private var enabled: Set<Int> = emptySet()
    /** Decoding holds this lock, while ML Kit works, so [configure] does not wait for a frame. */
    private val decoding = Any()
    private var scanner: BarcodeScanner? = null
    /** The symbologies [scanner] was made for. */
    private var scannerFormats: Set<Int> = emptySet()
    private var nv21 = ByteArray(0)
    @Volatile private var closed = false

    override val version = "ML Kit barcode-scanning $VERSION (bundled)"

    @Synchronized
    override fun configure(symbol: Int, config: Int, value: Int): Boolean {
        if (config != DecoderSettings.ENABLE || symbol !in MlKitSettings.formats) return false
        // The scanner is made again, for the new set, before the next frame.
        enabled = if (value != 0) enabled + symbol else enabled - symbol
        return true
    }

    override fun decode(luminance: ByteArray, width: Int, height: Int): List<BarcodeDecoder.Decoded> = synchronized(decoding) {
        val wanted = enabled
        if (closed || wanted.isEmpty()) return emptyList()
        val active = scanner?.takeIf { scannerFormats == wanted } ?: run {
            scanner?.close()
            newScanner(wanted).also {
                scanner = it
                scannerFormats = wanted
            }
        }
        val luma = width * height
        val size = luma + 2 * ((width + 1) / 2) * ((height + 1) / 2)
        if (nv21.size != size) {
            nv21 = ByteArray(size)
            nv21.fill(NEUTRAL_CHROMA, luma, size) // a grayscale picture
        }
        System.arraycopy(luminance, 0, nv21, 0, luma)
        val image = InputImage.fromByteArray(nv21, width, height, 0, InputImage.IMAGE_FORMAT_NV21)
        val found = Tasks.await(active.process(image), DECODE_TIMEOUT_S, TimeUnit.SECONDS)
        return found.mapNotNull { barcode ->
            val symbol = MlKitSettings.symbol(barcode.format)
            val text = barcode.rawValue ?: return@mapNotNull null
            if (symbol !in wanted) null else BarcodeDecoder.Decoded(symbol, text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun newScanner(wanted: Set<Int>): BarcodeScanner {
        val formats = wanted.map { MlKitSettings.formats.getValue(it) }
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(formats.first(), *formats.drop(1).toIntArray())
            .build()
        return try {
            BarcodeScanning.getClient(options)
        } catch (e: UnsatisfiedLinkError) {
            throw ScannerException("unavailable", "The ML Kit barcode library could not be loaded", e)
        }
    }

    override fun close() {
        closed = true
        synchronized(decoding) {
            scanner?.close()
            scanner = null
        }
    }

    private companion object {
        const val VERSION = "17.3.0"
        const val NEUTRAL_CHROMA = 128.toByte()
        const val DECODE_TIMEOUT_S = 5L
    }
}
