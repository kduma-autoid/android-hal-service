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
    private val enabled = HashSet<Int>()
    private var scanner: BarcodeScanner? = null
    private var nv21 = ByteArray(0)
    @Volatile private var closed = false

    override val version = "ML Kit barcode-scanning $VERSION (bundled)"

    @Synchronized
    override fun configure(symbol: Int, config: Int, value: Int): Boolean {
        if (config != DecoderSettings.ENABLE || symbol !in MlKitSettings.formats) return false
        val changed = if (value != 0) enabled.add(symbol) else enabled.remove(symbol)
        if (changed) {
            scanner?.close()
            scanner = null
        }
        return true
    }

    @Synchronized
    override fun decode(luminance: ByteArray, width: Int, height: Int): List<BarcodeDecoder.Decoded> {
        if (closed || enabled.isEmpty()) return emptyList()
        val active = scanner ?: newScanner().also { scanner = it }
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
            if (symbol !in enabled) null else BarcodeDecoder.Decoded(symbol, text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun newScanner(): BarcodeScanner {
        val formats = enabled.map { MlKitSettings.formats.getValue(it) }
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(formats.first(), *formats.drop(1).toIntArray())
            .build()
        return try {
            BarcodeScanning.getClient(options)
        } catch (e: UnsatisfiedLinkError) {
            throw ScannerException("unavailable", "The ML Kit barcode library could not be loaded", e)
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        scanner?.close()
        scanner = null
    }

    private companion object {
        const val VERSION = "17.3.0"
        const val NEUTRAL_CHROMA = 128.toByte()
        const val DECODE_TIMEOUT_S = 5L
    }
}
