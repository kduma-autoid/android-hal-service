package dev.duma.android.hal.service.service

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import dev.duma.android.hal.service.surface.HalSurfaces
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason

/** One entry of `ActivityManager.getHistoricalProcessExitReasons`, reduced to what the classifier needs. */
data class ExitInfo(val pid: Int, val timestamp: Long, val reason: Int, val description: String?)

/** Outcome of [StopClassifier.classify]: what to record, or null when the exit says nothing about the service. */
data class StopClassification(val reason: StopReason, val message: String)

/**
 * Maps a process exit reason (`ApplicationExitInfo.REASON_*`, API 30+) to what the Overview should say.
 * The numbers are the framework's constants, spelled out so this stays a pure function that unit tests
 * can call on any API level.
 */
object StopClassifier {
    const val REASON_EXIT_SELF = 1
    const val REASON_SIGNALED = 2
    const val REASON_LOW_MEMORY = 3
    const val REASON_CRASH = 4
    const val REASON_CRASH_NATIVE = 5
    const val REASON_ANR = 6
    const val REASON_INITIALIZATION_FAILURE = 7
    const val REASON_PERMISSION_CHANGE = 8
    const val REASON_EXCESSIVE_RESOURCE_USAGE = 9
    const val REASON_USER_REQUESTED = 10
    const val REASON_USER_STOPPED = 11
    const val REASON_DEPENDENCY_DIED = 12
    const val REASON_OTHER = 13
    const val REASON_FREEZER = 14
    const val REASON_PACKAGE_STATE_CHANGE = 15
    const val REASON_PACKAGE_UPDATED = 16

    /** Null: an app update, which `MY_PACKAGE_REPLACED` handles — not "stopped unexpectedly". */
    fun classify(reason: Int, description: String?): StopClassification? {
        val detail = description?.takeIf { it.isNotBlank() }
        fun msg(base: String) = if (detail != null) "$base: $detail" else base
        return when (reason) {
            REASON_PACKAGE_UPDATED, REASON_PACKAGE_STATE_CHANGE -> null
            REASON_USER_REQUESTED, REASON_USER_STOPPED -> StopClassification(StopReason.User, "Force-stopped by the user")
            REASON_CRASH -> StopClassification(StopReason.Error, msg("Crashed"))
            REASON_CRASH_NATIVE -> StopClassification(StopReason.Error, msg("Native crash"))
            REASON_ANR -> StopClassification(StopReason.Error, msg("Not responding"))
            REASON_INITIALIZATION_FAILURE -> StopClassification(StopReason.Error, msg("Failed to start"))
            REASON_LOW_MEMORY -> StopClassification(StopReason.System, "Closed by Android: low memory")
            REASON_EXCESSIVE_RESOURCE_USAGE -> StopClassification(StopReason.System, "Closed by Android: excessive resource use")
            REASON_FREEZER -> StopClassification(StopReason.System, "Closed by Android: app was frozen")
            REASON_PERMISSION_CHANGE -> StopClassification(StopReason.System, "Closed by Android: a permission changed")
            REASON_SIGNALED, REASON_DEPENDENCY_DIED, REASON_OTHER, REASON_EXIT_SELF ->
                StopClassification(StopReason.System, msg("Closed by Android"))
            else -> StopClassification(StopReason.System, msg("Closed by Android"))
        }
    }

    /**
     * Chooses the exit entry of the process that died: same pid, else the newest one, among the entries since the
     * service came up. Older entries are dropped first: Android reuses pids, so an old exit with the same number
     * says nothing about this one.
     */
    fun pickExit(exits: List<ExitInfo>, deadPid: Int, since: Long): ExitInfo? {
        val recent = exits.filter { it.timestamp >= since }
        return recent.firstOrNull { it.pid == deadPid } ?: recent.maxByOrNull { it.timestamp }
    }
}

/**
 * Why the service last stopped (improvement #2), persisted in the `hal_ui_state` preferences that the
 * Overview reads through `AndroidHalSource`.
 *
 *  - user stop: [recordUserStop] (Stop in the app, the notification, the old dashboard);
 *  - crash: [recordCrash] from an uncaught-exception handler;
 *  - startup failure (e.g. the server cannot bind): [recordStartupFailure];
 *  - anything else that kills the process (OOM killer, vendor task killer, native crash): while the
 *    service runs, a "running" marker (pid + time) is stored. A marker left behind by a dead process
 *    means it never stopped cleanly, and [resolveDirtyExit] classifies it (with the exit reasons on API 30+).
 */
class ServiceStopLog(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pid: Int = Process.myPid(),
    private val exitReasons: () -> List<ExitInfo> = { emptyList() },
    /** When the installed build was last replaced (`PackageInfo.lastUpdateTime`); 0 when unknown. */
    private val lastUpdateTime: () -> Long = { 0L },
) {
    /** The service came up in this process: it is "running" until [markStoppedCleanly] or a recorded failure. */
    fun markStarted() {
        val editor = prefs.edit().putInt(KEY_RUNNING_PID, pid).putLong(KEY_RUNNING_SINCE, clock())
        // A stop the user asked for is history once the service is up again; crashes stay for diagnostics.
        if (prefs.getString(KEY_STOPPED_BY, null) == StopReason.User.name) clearStop(editor)
        editor.apply()
    }

    /** `onDestroy` ran: not a kill, so the marker goes. */
    fun markStoppedCleanly() {
        prefs.edit().remove(KEY_RUNNING_PID).remove(KEY_RUNNING_SINCE).apply()
    }

    fun recordUserStop() {
        write(StopReason.User, null, commit = false)
    }

    /** Called from the uncaught-exception handler of a dying process, so it is written synchronously. */
    fun recordCrash(error: Throwable): Boolean {
        // A crash of the UI part while the service was not running says nothing about the service.
        if (prefs.getInt(KEY_RUNNING_PID, -1) != pid) return false
        write(StopReason.Error, describe("Crashed", error), commit = true)
        return true
    }

    fun recordStartupFailure(error: Throwable) {
        write(StopReason.Error, describe("Couldn't start", error), commit = true)
    }

    /** The user pressed Start: forget the previous stop. */
    fun clear() {
        val editor = prefs.edit()
        clearStop(editor)
        editor.apply()
    }

    /** Whether a process marked the service as running and has not stopped it cleanly since. */
    fun wasRunning(): Boolean = prefs.getInt(KEY_RUNNING_PID, -1) != -1

    /** Whether the running marker belongs to this process, i.e. the service already came up here. */
    fun isMarkedRunningHere(): Boolean = prefs.getInt(KEY_RUNNING_PID, -1) == pid

    /**
     * The app was updated: the old process died by design, which is not a failure. Called before the restart.
     *
     * Only the old process's marker goes. `MY_PACKAGE_REPLACED` reaches the new process late, often after the
     * service was already started in it (`adb install` + `am start-foreground-service`, Android Studio's Run
     * launching the app): dropping that marker would leave the tile and widget saying "stopped" while it runs.
     */
    fun markUpdated() {
        if (isMarkedRunningHere()) return
        prefs.edit().remove(KEY_RUNNING_PID).remove(KEY_RUNNING_SINCE).apply()
    }

    /**
     * If a previous process left its "running" marker behind, it died without a clean stop: classify and
     * record that. Cheap when there is nothing to do (one preference read), so the UI can call it freely.
     */
    fun resolveDirtyExit() {
        val deadPid = prefs.getInt(KEY_RUNNING_PID, -1)
        if (deadPid == -1 || deadPid == pid) return
        val since = prefs.getLong(KEY_RUNNING_SINCE, 0L)
        // The package was replaced after the service came up: this process died because of the update, and
        // PackageReplacedReceiver (which runs after HalApplication already refreshed the surfaces, i.e. after
        // the first caller of this function) still needs the marker to know the service has to come back.
        if (since > 0L && runCatching(lastUpdateTime).getOrDefault(0L) >= since) return
        val exit = StopClassifier.pickExit(runCatching(exitReasons).getOrDefault(emptyList()), deadPid, since)
        val editor = prefs.edit().remove(KEY_RUNNING_PID).remove(KEY_RUNNING_SINCE)
        val result = if (exit == null) {
            StopClassification(StopReason.System, "The service stopped without a clean shutdown")
        } else {
            StopClassifier.classify(exit.reason, exit.description)
        }
        if (result != null) {
            editor.putString(KEY_STOPPED_BY, result.reason.name)
                .putLong(KEY_STOPPED_AT, exit?.timestamp ?: clock())
            if (result.reason == StopReason.User) editor.remove(KEY_STOPPED_ERROR)
            else editor.putString(KEY_STOPPED_ERROR, result.message)
        }
        editor.apply()
    }

    fun lastStop(): LastStop? {
        val reason = prefs.getString(KEY_STOPPED_BY, null)?.let { runCatching { StopReason.valueOf(it) }.getOrNull() } ?: return null
        return LastStop(reason, prefs.getLong(KEY_STOPPED_AT, 0L), prefs.getString(KEY_STOPPED_ERROR, null))
    }

    private fun write(reason: StopReason, message: String?, commit: Boolean) {
        val editor = prefs.edit()
            .putString(KEY_STOPPED_BY, reason.name)
            .putLong(KEY_STOPPED_AT, clock())
            // The service is no longer running: the marker must not turn this into a second, "system" entry.
            .remove(KEY_RUNNING_PID).remove(KEY_RUNNING_SINCE)
        if (message != null) editor.putString(KEY_STOPPED_ERROR, message) else editor.remove(KEY_STOPPED_ERROR)
        if (commit) editor.commit() else editor.apply()
    }

    private fun clearStop(editor: SharedPreferences.Editor) {
        editor.remove(KEY_STOPPED_BY).remove(KEY_STOPPED_AT).remove(KEY_STOPPED_ERROR)
    }

    companion object {
        const val PREFS = "hal_ui_state"
        const val KEY_STOPPED_BY = "stopped_by"
        const val KEY_STOPPED_AT = "stopped_at"
        const val KEY_STOPPED_ERROR = "stopped_error"
        private const val KEY_RUNNING_PID = "running_pid"
        private const val KEY_RUNNING_SINCE = "running_since"
        private const val MAX_MESSAGE = 160
        private const val CRASH_REFRESH_MS = 1_000L

        /** "Crashed: IllegalStateException: boom", one short line. */
        internal fun describe(prefix: String, error: Throwable): String {
            // Wrappers (ExecutionException, ...) say less than their cause.
            var root: Throwable = error
            while (root.cause != null && root.cause !== root) root = root.cause!!
            val text = root.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
            val name = root.javaClass.simpleName
            return (if (text.isNotEmpty()) "$prefix: $name: $text" else "$prefix: $name").take(MAX_MESSAGE)
        }

        fun of(context: Context): ServiceStopLog {
            val app = context.applicationContext
            return ServiceStopLog(
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                exitReasons = { historicalExits(app) },
                lastUpdateTime = {
                    app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
                },
            )
        }

        private fun historicalExits(context: Context): List<ExitInfo> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
            val am = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
            return am.getHistoricalProcessExitReasons(null, 0, 10).map {
                ExitInfo(it.pid, it.timestamp, it.reason, it.description)
            }
        }

        /**
         * Installs (once) a handler that records a crash of the service process and then hands over to the
         * previous handler, so the system still shows its crash dialog and logs the stack trace.
         */
        fun installCrashRecorder(context: Context) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            if (previous is CrashRecorder) return
            val log = of(context)
            val app = context.applicationContext
            // The process is about to die: give the tile and widgets a short moment to learn about it.
            Thread.setDefaultUncaughtExceptionHandler(
                CrashRecorder(log, previous) { HalSurfaces.refreshBlocking(app, CRASH_REFRESH_MS) },
            )
        }
    }

    private class CrashRecorder(
        private val log: ServiceStopLog,
        private val previous: Thread.UncaughtExceptionHandler?,
        private val onServiceCrash: () -> Unit,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                if (log.recordCrash(e)) onServiceCrash()
            } catch (_: Throwable) {
                // Never let the bookkeeping hide the real crash.
            }
            previous?.uncaughtException(t, e)
        }
    }
}
