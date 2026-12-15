package dev.duma.android.hal.client.embedded

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

/**
 * Finds the provider services of this very app (declared with the `HARDWARE_PLUGIN` intent filter and
 * `plugin.id` meta-data) so a SHARED plugin knows the `sourceId` HAL reports for it.
 */
internal object OwnProviderComponents {
    const val ACTION_HARDWARE_PLUGIN = "dev.duma.android.hal.HARDWARE_PLUGIN"
    const val META_PLUGIN_ID = "plugin.id"
    private const val TAG = "HalEmbedded"

    /** pluginId -> `ComponentName.flattenToShortString()`. */
    fun resolve(context: Context): Map<String, String> = try {
        val intent = Intent(ACTION_HARDWARE_PLUGIN).setPackage(context.packageName)
        val pm = context.packageManager
        val infos = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        }
        val result = LinkedHashMap<String, String>()
        for (info in infos) {
            val service = info.serviceInfo ?: continue
            // aapt2 stores a digits-only android:value as an Integer, so getString would return null.
            val id = service.metaData?.get(META_PLUGIN_ID)?.toString()?.takeIf { it.isNotBlank() } ?: continue
            val component = android.content.ComponentName(service.packageName, service.name).flattenToShortString()
            if (result.putIfAbsent(id, component) != null) Log.w(TAG, "Plugin $id is declared by several services; keeping the first")
        }
        result
    } catch (e: Exception) {
        Log.w(TAG, "Could not query own provider services: ${e.message}")
        emptyMap()
    }
}
