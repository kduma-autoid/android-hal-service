package dev.duma.android.hal.plugins.common.camerascanner

import android.content.Context
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the plugin needs of Android besides the camera: camera access in the background, and the preview window. */
interface ScanUi {
    /** The `camera` foreground service runs. */
    val cameraAccess: Boolean

    /**
     * Makes the camera usable with no window of HAL's: shows the invisible window for a moment (also to ask for the
     * CAMERA permission) and starts the `camera` foreground service while it is visible. False if it could not be.
     */
    suspend fun acquireCameraAccess(context: Context): Boolean
    suspend fun acquireCameraAccess(context: Context, allowPrompt: Boolean): Boolean = acquireCameraAccess(context)

    /** This plugin no longer needs camera access; the service stops once no camera scanner of the app needs it. */
    fun releaseCameraAccess(context: Context)

    /** Whether the preview may be shown (the "display over other apps" permission). */
    fun canShowPreview(context: Context): Boolean

    /** Shows the preview; false if it may not. [onTap] is called on the main thread when it is touched. */
    fun showPreview(context: Context, camera: PreviewCamera, onTap: () -> Unit): Boolean

    fun hidePreview()

    val previewShown: Boolean

    fun previewFrame(luminance: ByteArray, width: Int, height: Int)

    fun previewCode(text: String)
}

/** One per plugin; the camera window and service are shared by the camera scanners of the process. */
class AndroidScanUi : ScanUi {
    @Volatile private var overlay: PreviewOverlay? = null

    override val cameraAccess: Boolean get() = CameraScanService.running

    override suspend fun acquireCameraAccess(context: Context): Boolean = acquireCameraAccess(context, true)

    override suspend fun acquireCameraAccess(context: Context, allowPrompt: Boolean): Boolean = acquiring.withLock {
        val acquired = CameraScanService.running || try {
            // Android may let the service start in the background (HAL runs one already), but such a service gets no
            // camera; it does only if started while a window of the app is visible, so the window is always shown first.
            Log.i(TAG, "Opening the camera window to start the camera service")
            CameraScanActivity.show(context, WINDOW_TIMEOUT_MS, allowPrompt) && CameraScanService.start(context, SERVICE_TIMEOUT_MS)
        } finally {
            CameraScanActivity.hide()
        }
        if (acquired) synchronized(users) { users += this }
        acquired
    }

    override fun releaseCameraAccess(context: Context) {
        val unused = synchronized(users) {
            users -= this
            users.isEmpty()
        }
        // A camera scanner that got the camera while another one held the service has not registered; it still reads.
        if (unused && CameraLock.process.holder == null) CameraScanService.stop(context)
    }

    override fun canShowPreview(context: Context): Boolean = overlay(context).canShow()

    override fun showPreview(context: Context, camera: PreviewCamera, onTap: () -> Unit): Boolean {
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
        /** The camera scanners holding camera access. */
        val users = HashSet<AndroidScanUi>()
        /** One camera window at a time. */
        val acquiring = Mutex()
        const val TAG = "CameraScanner"
        /** How long the user has to answer the CAMERA permission. */
        const val WINDOW_TIMEOUT_MS = 30_000L
        const val SERVICE_TIMEOUT_MS = 3_000L
    }
}
