package dev.duma.android.hal.service.config

import android.content.Context

/**
 * The implementation the user pinned for a logical plugin, stored in SharedPreferences
 * (`implementation_preferences`): key = pluginId, value = the candidate's sourceId. Absent means
 * "automatic" (newest build wins, plan section 5.2).
 *
 * The value is kept even while that source is not installed: the registry falls back to the best
 * available candidate and returns to the preferred one when it shows up again (plan section 5.3).
 * Thread-safe — SharedPreferences handles concurrent access internally.
 */
class ImplementationPreferenceConfig(context: Context) {

    companion object {
        private const val PREFS_NAME = "implementation_preferences"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The sourceId the user prefers for [pluginId], or null for automatic selection. */
    fun getPreferred(pluginId: String): String? = prefs.getString(pluginId, null)?.takeIf { it.isNotEmpty() }

    /** Pins [pluginId] to [sourceId]; null (or blank) goes back to automatic selection. */
    fun setPreferred(pluginId: String, sourceId: String?) {
        prefs.edit().apply {
            if (sourceId.isNullOrEmpty()) remove(pluginId) else putString(pluginId, sourceId)
        }.apply()
    }

    /** Every pinned plugin, pluginId to sourceId. */
    fun all(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
}
