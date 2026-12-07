package dev.duma.android.hal.plugins.common.camerascanner

/**
 * Which camera scanner holds the camera. Several camera scanner plugins may run in one process (HAL builds in more than
 * one decoder), but only one may read at a time: Android gives the camera to the latest client of the app and takes it
 * from the session already running.
 */
class CameraLock {
    @Volatile var holder: String? = null
        private set

    /** Takes the camera for [owner]; returns the plugin holding it instead, or null if [owner] has it now. */
    @Synchronized
    fun claim(owner: String): String? {
        val current = holder
        if (current != null && current != owner) return current
        holder = owner
        return null
    }

    @Synchronized
    fun release(owner: String) {
        if (holder == owner) holder = null
    }

    companion object {
        /** The lock of this process. */
        val process = CameraLock()
    }
}
