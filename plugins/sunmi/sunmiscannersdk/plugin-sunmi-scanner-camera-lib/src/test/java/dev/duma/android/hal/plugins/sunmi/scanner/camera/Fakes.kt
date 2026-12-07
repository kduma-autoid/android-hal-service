package dev.duma.android.hal.plugins.sunmi.scanner.camera

import dev.duma.android.hal.plugins.common.camerascanner.FrameSource
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.PreviewCamera
import dev.duma.android.hal.plugins.common.camerascanner.ScanUi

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
