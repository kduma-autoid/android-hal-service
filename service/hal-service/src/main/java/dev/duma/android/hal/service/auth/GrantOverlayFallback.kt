package dev.duma.android.hal.service.auth

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.util.UUID

/**
 * Remembers that the Compose overlay window ([GrantOverlayWindow]) failed on this device, so later
 * requests go straight to the platform [GrantOverlayDialog] (spike #1, plan B).
 *
 * Two kinds of evidence:
 *  - a recorded failure (exception while building or attaching the window);
 *  - an unfinished attempt left by a process that died: [markAttempt] is written before the window is
 *    attached and cleared by [markShown] once the first frame was drawn. A crash inside Compose can't be
 *    caught, but it leaves this marker behind, and the next process (different [processToken]) reads it
 *    as a failure instead of crashing in a loop.
 *
 * Both are tied to the app's install (`lastUpdateTime`), so installing a new build forgets them: that is
 * the automatic reset. Manual reset: [reset] (dev menu / tests), or `adb shell pm clear` / clearing the
 * `grant_overlay` preferences file.
 */
object GrantOverlayFallback {
    private const val TAG = "GrantOverlay"
    private const val PREFS = "grant_overlay"
    private const val KEY_FAILED_INSTALL = "failed_install"
    private const val KEY_FAILURE = "failure"
    private const val KEY_ATTEMPT_INSTALL = "attempt_install"
    private const val KEY_ATTEMPT_PROCESS = "attempt_process"

    /** Identifies this process: an attempt marker of another process that never finished means that one died. */
    private val processToken: String = UUID.randomUUID().toString()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun installStamp(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    } catch (_: Exception) {
        0L
    }

    /** True when the legacy dialog must be used without trying Compose. */
    fun legacyForced(context: Context): Boolean {
        val p = prefs(context)
        val install = installStamp(context)
        if (p.getLong(KEY_FAILED_INSTALL, -1L) == install) return true
        val attemptProcess = p.getString(KEY_ATTEMPT_PROCESS, null)
        if (attemptProcess != null && attemptProcess != processToken && p.getLong(KEY_ATTEMPT_INSTALL, -1L) == install) {
            Log.w(TAG, "A previous process died while showing the Compose overlay: using the legacy dialog from now on")
            record(context, "previous process died with the overlay window on screen")
            return true
        }
        return false
    }

    /** What was remembered, for logs and the diagnostics; null when nothing is. */
    fun failure(context: Context): String? = prefs(context).getString(KEY_FAILURE, null)

    fun record(context: Context, reason: String) {
        prefs(context).edit()
            .putLong(KEY_FAILED_INSTALL, installStamp(context))
            .putString(KEY_FAILURE, reason.take(300))
            .remove(KEY_ATTEMPT_PROCESS)
            .remove(KEY_ATTEMPT_INSTALL)
            .apply()
    }

    fun markAttempt(context: Context) {
        prefs(context).edit()
            .putString(KEY_ATTEMPT_PROCESS, processToken)
            .putLong(KEY_ATTEMPT_INSTALL, installStamp(context))
            .commit() // synchronous: must survive the crash it guards against
    }

    fun markShown(context: Context) {
        prefs(context).edit().remove(KEY_ATTEMPT_PROCESS).remove(KEY_ATTEMPT_INSTALL).apply()
    }

    /** Forget a remembered failure; the next request tries the Compose window again. */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
