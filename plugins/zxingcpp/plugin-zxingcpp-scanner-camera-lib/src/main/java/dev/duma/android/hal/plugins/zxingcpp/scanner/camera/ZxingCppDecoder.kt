package dev.duma.android.hal.plugins.zxingcpp.scanner.camera

import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import dev.duma.android.hal.plugins.common.usbscanner.ScannerException
import zxingcpp.BarcodeReader
import java.lang.reflect.Method
import java.nio.ByteBuffer

/**
 * zxing-cpp (Apache 2.0, native). Its public API takes CameraX images or Bitmaps; the Y-plane reader behind them is
 * private, so it is called by reflection (zxing-cpp's consumer rules keep it). It tries harder, turned (frames come in
 * the sensor's orientation, so 1D codes are often sideways) and inverted codes. The enabled symbologies are its formats.
 */
internal class ZxingCppDecoder : BarcodeDecoder {
    private val enabled = HashSet<Int>()
    private val reader: BarcodeReader
    private val readY: Method
    private var buffer: ByteBuffer = ByteBuffer.allocateDirect(0)
    @Volatile private var closed = false

    init {
        try {
            reader = BarcodeReader().apply {
                options.tryHarder = true
                options.tryRotate = true
                options.tryInvert = true
            }
            readY = BarcodeReader::class.java.getDeclaredMethod(
                "readYBuffer", ByteBuffer::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, BarcodeReader.Options::class.java,
            ).apply { isAccessible = true }
        } catch (e: UnsatisfiedLinkError) {
            throw ScannerException("unavailable", "The zxing-cpp library could not be loaded", e)
        } catch (e: ReflectiveOperationException) {
            throw ScannerException("unavailable", "This zxing-cpp version has no Y-plane reader", e)
        }
    }

    override val version = "zxing-cpp android $VERSION"

    @Synchronized
    override fun configure(symbol: Int, config: Int, value: Int): Boolean {
        if (config != DecoderSettings.ENABLE || symbol !in ZxingCppSettings.formats) return false
        if (value != 0) enabled.add(symbol) else enabled.remove(symbol)
        reader.options.formats = enabled.flatMap { ZxingCppSettings.formats.getValue(it) }.toSet()
        return true
    }

    @Synchronized
    override fun decode(luminance: ByteArray, width: Int, height: Int): List<BarcodeDecoder.Decoded> {
        // An empty format set would read every format.
        if (closed || enabled.isEmpty()) return emptyList()
        val size = width * height
        if (buffer.capacity() != size) buffer = ByteBuffer.allocateDirect(size)
        buffer.clear()
        buffer.put(luminance, 0, size)
        buffer.rewind()
        @Suppress("UNCHECKED_CAST")
        val found = readY.invoke(reader, buffer, width, 0, 0, width, height, 0, reader.options) as List<BarcodeReader.Result>
        return found.mapNotNull { result ->
            val reported = ZxingCppSettings.symbol(result.format.name)
            val text = result.text
            val aimId = result.symbologyIdentifier?.takeIf { it.startsWith("]") }
            if (reported == Sym.EAN13 || reported == Sym.UPCE) {
                // EAN/UPC data is digits; zxing-cpp gives UPC-A and UPC-E in their 13-digit form, so a UPC-A comes as
                // EAN-13 even with EAN-13 off: it is checked against the enabled set once it is UPC-A again.
                val (symbol, data) = ZxingCppSettings.normalize(reported, text ?: return@mapNotNull null, enabled)
                if (symbol !in enabled) return@mapNotNull null
                return@mapNotNull BarcodeDecoder.Decoded(symbol, data.toByteArray(Charsets.US_ASCII), aimId)
            }
            if (reported !in enabled) return@mapNotNull null
            val bytes = result.bytes ?: text?.toByteArray(Charsets.UTF_8) ?: return@mapNotNull null
            BarcodeDecoder.Decoded(reported, bytes, aimId)
        }
    }

    @Synchronized
    override fun close() {
        closed = true
    }

    private companion object {
        const val VERSION = "3.1.1"
    }
}
