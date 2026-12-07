package dev.duma.android.hal.plugins.sunmi.scanner.legacycamera

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.sunmi.scanner.sdk.CameraScanner
import kotlinx.coroutines.CompletableDeferred

/**
 * Transparent activity that starts Sunmi's camera scanner app for a result (a service cannot). It lives as long as
 * Sunmi's scanner is open; [Session.finish] closes the scanner the way its own back arrow does, so the scanner turns
 * its light off (killing the scanner app leaves the T2 Mini's LED on).
 */
class LegacyCameraProxyActivity : Activity() {

    /** One scan: what to start with, and how it ended. Completed exactly once. */
    internal class Session(val extras: Bundle) {
        /** The proxy is up (so Android let HAL open a window); false if it could not start the scanner. */
        val opened = CompletableDeferred<Boolean>()
        val result = CompletableDeferred<Outcome>()
        @Volatile var activity: LegacyCameraProxyActivity? = null

        /** Closes Sunmi's scanner; the session ends as [Outcome.Stopped]. */
        fun finish() {
            val proxy = activity
            if (proxy == null) {
                opened.complete(false)
                result.complete(Outcome.Stopped)
                return
            }
            proxy.runOnUiThread {
                stopping = true
                proxy.finishActivity(REQUEST_CODE)
                proxy.finish()
            }
        }

        @Volatile var stopping = false
    }

    internal sealed class Outcome {
        /** [symbology] is Sunmi's symbol name (e.g. "EAN-13"), [value] the code's text. */
        data class Read(val symbology: String, val value: String) : Outcome()
        object Cancelled : Outcome()
        object Stopped : Outcome()
        data class Failed(val message: String) : Outcome()
    }

    private var session: Session? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val current = pending
        // A restored proxy (after the process died) or a stale start has nothing to wait for.
        if (current == null || current.result.isCompleted || savedInstanceState != null) {
            finish()
            return
        }
        session = current
        current.activity = this
        try {
            CameraScanner.startCameraScannerActivityForResult(this, REQUEST_CODE, current.extras)
            current.opened.complete(true)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No Sunmi camera scanner app", e)
            current.result.complete(Outcome.Failed("Sunmi's camera scanner app is not installed"))
            current.opened.complete(false)
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE) return
        val current = session ?: return
        val outcome = if (resultCode == RESULT_OK) {
            try {
                // getScannerResult returns (TYPE, VALUE).
                CameraScanner.getScannerResult(data)?.let { Outcome.Read(it.first, it.second) }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unreadable scanner result", e)
                null
            }
        } else {
            null
        }
        current.result.complete(outcome ?: if (current.stopping) Outcome.Stopped else Outcome.Cancelled)
        finish()
    }

    override fun onDestroy() {
        session?.let { current ->
            current.result.complete(if (current.stopping) Outcome.Stopped else Outcome.Cancelled)
            if (current.activity === this) current.activity = null
        }
        super.onDestroy()
    }

    internal companion object {
        private const val TAG = "LegacyCameraScanner"
        const val REQUEST_CODE = 0x5C4

        /** The session the next proxy serves; set by the plugin before it starts the proxy. */
        @Volatile var pending: Session? = null
    }
}
