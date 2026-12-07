package dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder

import com.sunmi.camerascan.Config
import com.sunmi.camerascan.Image
import com.sunmi.camerascan.ImageScanner
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import dev.duma.android.hal.plugins.sunmi.scanner.camera.CameraScanSettings

/**
 * Sunmi's camera decoder (`libsunmiscan`). It decodes only on Sunmi devices: it checks `ro.product.brand` and says so in
 * [ImageScanner.isImageScannerReady]. Calls are serialized here; the library refuses a call while it still decodes.
 */
internal class SunmiImageDecoder : BarcodeDecoder {
    private val scanner: ImageScanner
    private var image: Image? = null
    private var imageWidth = 0
    private var imageHeight = 0
    @Volatile private var closed = false

    init {
        try {
            scanner = ImageScanner()
        } catch (e: UnsatisfiedLinkError) {
            throw ScannerException("unavailable", "The camera decoder library could not be loaded", e)
        }
        if (!scanner.isImageScannerReady) {
            scanner.destroy()
            throw ScannerException("unavailable", "The camera decoder refuses to run on this device")
        }
    }

    override val version: String = runCatching { ImageScanner.getLibsunmiscanVersion() }.getOrDefault("") +
        runCatching { " (jar ${Config.getJarVersion()})" }.getOrDefault("")

    @Synchronized
    override fun configure(symbol: Int, config: Int, value: Int): Boolean =
        !closed && runCatching { scanner.setConfig(symbol, config, value) == 0 }.getOrDefault(false)

    @Synchronized
    override fun decode(luminance: ByteArray, width: Int, height: Int): List<BarcodeDecoder.Decoded> {
        if (closed) return emptyList()
        val source = image?.takeIf { imageWidth == width && imageHeight == height }
            ?: Image(width, height, "Y800").also {
                image?.destroy()
                image = it
                imageWidth = width
                imageHeight = height
            }
        source.setData(luminance)
        val found = scanner.scanImage(source)
        if (found <= 0) return emptyList()
        val symbols = scanner.results
        try {
            return symbols.map { BarcodeDecoder.Decoded(it.type, CameraScanSettings.normalize(it.type, it.bytes ?: it.result.orEmpty().toByteArray())) }
        } finally {
            symbols.destroy()
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        image?.destroy()
        image = null
        scanner.destroy()
    }
}
