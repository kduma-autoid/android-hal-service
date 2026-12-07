package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An invisible window that lets HAL use the camera when Android refuses it otherwise: the camera is given only to an app
 * with a visible window, and the CAMERA permission is asked from an activity. It is a 1×1 transparent window that takes
 * no touches and no focus, kept open for the scan session. The app below it is paused while it is open.
 */
class CameraScanActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        )
        window.setGravity(Gravity.START or Gravity.TOP)
        window.setLayout(1, 1)
        current = this
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // The permission dialog needs focus and touches.
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ready?.complete(true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CAMERA) return
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        ready?.complete(granted)
        if (!granted) finish()
    }

    override fun onDestroy() {
        if (current === this) current = null
        ready?.complete(false)
        super.onDestroy()
    }

    internal companion object {
        private const val REQUEST_CAMERA = 1
        @Volatile private var current: CameraScanActivity? = null
        @Volatile private var ready: CompletableDeferred<Boolean>? = null

        /**
         * Opens the window and waits until it is shown with the CAMERA permission granted; false if it was refused,
         * Android did not show the window in time, or it closed.
         */
        suspend fun show(context: Context, timeoutMs: Long): Boolean {
            current?.let { if (!it.isFinishing && it.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return true }
            val waiting = CompletableDeferred<Boolean>()
            ready = waiting
            context.startActivity(
                Intent(context, CameraScanActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            return withTimeoutOrNull(timeoutMs) { waiting.await() } ?: false
        }

        /** Closes the window, if open. */
        fun hide() {
            ready = null
            current?.let { activity -> activity.runOnUiThread { activity.finish() } }
        }

        val isShown: Boolean get() = current?.isFinishing == false
    }
}
