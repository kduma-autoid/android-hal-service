package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.content.Context
import android.util.Log

/** What the plugin needs of Android besides the camera: camera access in the background, and the preview window. */
internal interface ScanUi {
    /** The `camera` foreground service runs. */
    val cameraAccess: Boolean

    /**
     * Makes the camera usable with no window of HAL's: shows the invisible window for a moment (also to ask for the
     * CAMERA permission) and starts the `camera` foreground service while it is visible. False if it could not be.
     */
    suspend fun acquireCameraAccess(context: Context): Boolean

    fun releaseCameraAccess(context: Context)

    /** Whether the preview may be shown (the "display over other apps" permission). */
    fun canShowPreview(context: Context): Boolean

    /** Shows the preview; false if it may not. [onTap] is called on the main thread when it is touched. */
    fun showPreview(context: Context, camera: PreviewOverlay.Camera, onTap: () -> Unit): Boolean

    fun hidePreview()

    val previewShown: Boolean

    fun previewFrame(luminance: ByteArray, width: Int, height: Int)

    fun previewCode(text: String)
}

internal class AndroidScanUi : ScanUi {
    @Volatile private var overlay: PreviewOverlay? = null

    override val cameraAccess: Boolean get() = CameraScanService.running

    override suspend fun acquireCameraAccess(context: Context): Boolean {
        if (CameraScanService.running) return true
        // Android may let the service start in the background (HAL runs one already), but such a service gets no
        // camera; it does only if started while a window of the app is visible, so the window is always shown first.
        Log.i(TAG, "Opening the camera window to start the camera service")
        return try {
            CameraScanActivity.show(context, WINDOW_TIMEOUT_MS) && CameraScanService.start(context, SERVICE_TIMEOUT_MS)
        } finally {
            CameraScanActivity.hide()
        }
    }

    override fun releaseCameraAccess(context: Context) = CameraScanService.stop(context)

    override fun canShowPreview(context: Context): Boolean = overlay(context).canShow()

    override fun showPreview(context: Context, camera: PreviewOverlay.Camera, onTap: () -> Unit): Boolean {
        val window = overlay(context)
        window.onTap = onTap
        return window.show(camera)
    }

    override fun hidePreview() {
        overlay?.hide()
    }

    override val previewShown: Boolean get() = overlay?.isShown == true

    override fun previewFrame(luminance: ByteArray, width: Int, height: Int) {
        overlay?.frame(luminance, width, height)
    }

    override fun previewCode(text: String) {
        overlay?.code(text)
    }

    private fun overlay(context: Context): PreviewOverlay = overlay ?: PreviewOverlay(context).also { overlay = it }

    private companion object {
        const val TAG = "CameraScanner"
        /** How long the user has to answer the CAMERA permission. */
        const val WINDOW_TIMEOUT_MS = 30_000L
        const val SERVICE_TIMEOUT_MS = 3_000L
    }
}
