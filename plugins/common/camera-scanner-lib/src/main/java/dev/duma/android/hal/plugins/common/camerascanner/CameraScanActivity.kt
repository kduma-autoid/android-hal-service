package dev.duma.android.hal.plugins.common.camerascanner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A 1×1 transparent window, open for a moment: while an activity of the app is visible, Android lets it start
 * [CameraScanService] (a `camera` foreground service), and the CAMERA permission is asked from an activity. On Android
 * 13+ an activity of another app on top takes every touch from the app below, so it is closed as soon as the service
 * runs ([hide]).
 */
class CameraScanActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        )
        window.setGravity(Gravity.START or Gravity.TOP)
        window.setLayout(1, 1)
        current = this
        created?.complete(Unit)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!intent.getBooleanExtra(EXTRA_ALLOW_PROMPT, false)) {
                ready?.complete(false)
                finish()
                return
            }
            if (savedInstanceState != null) return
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

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        if (current === this) {
            current = null
            if (!isChangingConfigurations) ready?.complete(false)
        }
        super.onDestroy()
    }

    internal companion object {
        const val EXTRA_ALLOW_PROMPT = "allowPrompt"
        private const val REQUEST_CAMERA = 1
        @Volatile private var current: CameraScanActivity? = null
        @Volatile private var ready: CompletableDeferred<Boolean>? = null
        @Volatile private var created: CompletableDeferred<Unit>? = null
        /** Android blocks a window started from the background without an exemption, silently; slow devices need a while. */
        private const val CREATE_TIMEOUT_MS = 10_000L

        /**
         * Opens the window and waits until it is shown with the CAMERA permission granted; false if it was refused,
         * Android did not open the window within [CREATE_TIMEOUT_MS] (blocked in the background) or show it in time, or
         * it closed.
         */
        suspend fun show(context: Context, timeoutMs: Long, allowPrompt: Boolean = true): Boolean {
            current?.let { if (!it.isFinishing && it.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return true }
            val waiting = CompletableDeferred<Boolean>()
            val opened = CompletableDeferred<Unit>()
            ready = waiting
            created = opened
            context.startActivity(
                Intent(context, CameraScanActivity::class.java)
                    .putExtra(EXTRA_ALLOW_PROMPT, allowPrompt)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
            if (withTimeoutOrNull(CREATE_TIMEOUT_MS) { opened.await() } == null) {
                Log.w("CameraScanner", "Android did not open the camera window (blocked in the background?)")
                return false
            }
            return withTimeoutOrNull(timeoutMs) { waiting.await() } ?: false
        }

        /** Closes the window, if open. */
        fun hide() {
            ready = null
            created = null
            current?.let { activity -> activity.runOnUiThread { activity.finish() } }
        }
    }
}
