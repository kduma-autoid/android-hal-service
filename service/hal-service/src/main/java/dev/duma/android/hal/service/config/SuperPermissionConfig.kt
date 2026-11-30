package dev.duma.android.hal.service.config

import android.content.Context

/**
 * Whether a person may approve super permissions in the access request dialog (off by default). When off,
 * super permissions can only come from a service key. Shared by the service, the classic dashboard and the
 * new Access -> Sign-in screen.
 */
class SuperPermissionConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAllowedViaDialog(): Boolean = prefs.getBoolean(KEY, false)

    fun setAllowedViaDialog(allowed: Boolean) {
        prefs.edit().putBoolean(KEY, allowed).apply()
    }

    companion object {
        const val PREFS_NAME = "hal_super"
        private const val KEY = "allow_super_via_dialog"
    }
}
