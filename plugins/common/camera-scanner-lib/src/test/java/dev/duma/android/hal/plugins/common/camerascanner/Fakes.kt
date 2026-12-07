package dev.duma.android.hal.plugins.common.camerascanner


/** Decodes whatever the test queues for the next frames. */
internal class FakeDecoder : BarcodeDecoder {
    val configured = mutableListOf<Triple<Int, Int, Int>>()
    val queue = ArrayDeque<List<BarcodeDecoder.Decoded>>()
    var refuse: Triple<Int, Int, Int>? = null
    var closed = false
    override val version = "V1.5.8"

    override fun configure(symbol: Int, config: Int, value: Int): Boolean {
        if (refuse == Triple(symbol, config, value)) return false
        configured += Triple(symbol, config, value)
        return true
    }

    override fun decode(luminance: ByteArray, width: Int, height: Int) = queue.removeFirstOrNull() ?: emptyList()

    override fun close() { closed = true }
}

/** A camera the test drives: it starts or fails as told, and delivers frames on demand. */
internal class FakeFrameSource : FrameSource {
    var listener: FrameSource.Listener? = null
    var illumination: Boolean? = null
    var starts = 0
    var stops = 0
    /** Failure codes for the next starts, in order; empty = start. */
    val failures = ArrayDeque<String>()
    var autoStart = true
    val info = FrameSource.CameraInfo("0", "front", 1280, 720, true)

    override fun describe() = info

    override fun start(illumination: Boolean, listener: FrameSource.Listener) {
        starts++
        this.illumination = illumination
        this.listener = listener
        val failure = failures.removeFirstOrNull()
        when {
            failure != null -> listener.onFailure(failure, "fake $failure")
            autoStart -> listener.onStarted(info.copy(illumination = illumination))
        }
    }

    override fun stop() {
        stops++
        listener = null
    }

    fun frame() = listener?.onFrame(ByteArray(4), 2, 2)
}

internal class FakeScanUi : ScanUi {
    var accessWorks = true
    var overlayAllowed = true
    var acquired = 0
    var released = 0
    val previews = mutableListOf<PreviewCamera>()
    var frames = 0
    val codes = mutableListOf<String>()
    var tap: (() -> Unit)? = null
    override var cameraAccess = false
    override var previewShown = false

    override suspend fun acquireCameraAccess(context: android.content.Context): Boolean {
        acquired++
        cameraAccess = accessWorks
        return accessWorks
    }

    override fun releaseCameraAccess(context: android.content.Context) {
        released++
        cameraAccess = false
    }

    override fun canShowPreview(context: android.content.Context) = overlayAllowed

    override fun showPreview(context: android.content.Context, camera: PreviewCamera, onTap: () -> Unit): Boolean {
        if (!overlayAllowed) return false
        previews += camera
        tap = onTap
        previewShown = true
        return true
    }

    override fun hidePreview() {
        previewShown = false
    }

    override fun previewFrame(luminance: ByteArray, width: Int, height: Int) {
        frames++
    }

    override fun previewCode(text: String) {
        if (previewShown) codes += text
    }
}

/** A decoder table like Sunmi's: a few symbologies, one option, and one setting written as two decoder calls. */
internal object TestSettings : DecoderSettings(
    symbologies = linkedMapOf(
        "EAN13" to Symbology(Sym.EAN13, "EAN13", "]E0", true),
        "ITF" to Symbology(Sym.I25, "ITF", "]I0", false),
        "QR_CODE" to Symbology(Sym.QRCODE, "QR_CODE", "]Q1", true),
        "AZTEC" to Symbology(Sym.AZTEC, "AZTEC", "]z0", true),
        "HANXIN" to Symbology(Sym.HANXIN, "HANXIN", "]h0", false),
    ),
    options = linkedMapOf(
        "EAN13" to linkedMapOf(
            "isbn" to dev.duma.android.hal.plugins.common.usbscanner.ScannerOption.choice(Key(Sym.ISBN13, -1), linkedMapOf("off" to 0, "isbn10" to 1, "isbn13" to 2), "off"),
        ),
    ),
) {
    val ISBN = Key(Sym.ISBN13, -1)

    override fun decoderWrites(key: Key, value: Int): List<Triple<Int, Int, Int>> =
        if (key == ISBN) listOf(Triple(Sym.ISBN10, ENABLE, if (value == 1) 1 else 0), Triple(Sym.ISBN13, ENABLE, if (value == 2) 1 else 0))
        else super.decoderWrites(key, value)
}
