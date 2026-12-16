package dev.duma.android.hal.client.provider

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.HostedPluginAccess
import dev.duma.android.hal.contract.PackageCallerPolicy
import dev.duma.android.hal.contract.PluginServiceWrapper

/**
 * Exports one SHARED embedded plugin of this app to HAL Service. The app declares up to 16 concrete
 * subclasses ([HalPluginSlot0] .. [HalPluginSlot15]) in its manifest, each with the `HARDWARE_PLUGIN`
 * intent filter and `plugin.id` meta-data naming the plugin it serves (see [ProviderManifestGenerator]).
 *
 * HAL starts this process on its own, without any UI. That only works if the app installs the embedded
 * host in `Application.onCreate` (`HalEmbeddedPlugins.install(this) { ... }`): Application.onCreate runs
 * before any Service is created. If the host is missing, [onBind] logs an error and returns null, which
 * HAL records as a null binding (the plugin is then not offered from this app).
 *
 * Lifecycle:
 * - [onBind] reads the meta-data, verifies the plugin is SHARED and returns a hosted
 *   [PluginServiceWrapper]. It takes no lease and initializes nothing: HAL inspects candidates by binding
 *   and reading metadata, then unbinds the losers.
 * - Every transaction is checked against the caller policy ([AllowedCallers]): own uid and HAL Service by
 *   default; others get a `SecurityException`.
 * - HAL's `initialize(...)` takes the REMOTE lease; [onUnbind] (also when HAL dies) and [onDestroy]
 *   release it. A LOCAL lease of the app's own UI keeps the instance alive throughout.
 */
abstract class HalSharedPluginService : Service() {

    private var wrapper: PluginServiceWrapper? = null

    /** The embedded host's provider-facing view; overridable for tests. */
    protected open fun hostedAccess(): HostedPluginAccess? = HalEmbeddedPlugins.hostedAccess

    override fun onBind(intent: Intent?): IBinder? {
        wrapper?.let { return it }
        val name = javaClass.name
        val pluginId = readPluginId()
        if (pluginId == null) {
            Log.e(TAG, "$name: no '$META_PLUGIN_ID' meta-data on the <service> element; refusing to bind")
            return null
        }
        val access = hostedAccess()
        if (access == null) {
            Log.e(
                TAG,
                "$name ($pluginId): the embedded plugin host is not installed. Call " +
                    "HalEmbeddedPlugins.install(this) { ... } in Application.onCreate; HAL starts this process " +
                    "without any Activity. Refusing to bind"
            )
            return null
        }
        // plugin() is non-null for every registered SHARED plugin, supported or not: HAL must be able to
        // read isSupported() == false and list the plugin as UNSUPPORTED instead of retrying a failed bind.
        if (access.plugin(pluginId) == null) {
            Log.e(
                TAG,
                "$name: plugin '$pluginId' is not registered as SHARED in this app (PRIVATE or unknown); " +
                    "refusing to bind. Register it with exposure = PluginExposure.SHARED or fix the manifest."
            )
            return null
        }
        val created = try {
            PluginServiceWrapper(HostedPluginInstance(access, pluginId), applicationContext).also {
                // Only HAL Service (and the allow-listed packages) may use a hosted plugin.
                it.callerPolicy = PackageCallerPolicy(applicationContext, AllowedCallers.fromManifest(applicationContext))
            }
        } catch (e: Exception) {
            Log.e(TAG, "$name: cannot serve '$pluginId': ${e.message}")
            return null
        }
        wrapper = created
        return created
    }

    /** HAL (or its process) is gone: drop only HAL's lease; the service may be bound again. */
    override fun onUnbind(intent: Intent?): Boolean {
        wrapper?.release()
        return false
    }

    override fun onDestroy() {
        wrapper?.dispose()
        wrapper = null
        super.onDestroy()
    }

    private fun readPluginId(): String? = try {
        val component = ComponentName(this, javaClass)
        val info = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getServiceInfo(component, PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getServiceInfo(component, PackageManager.GET_META_DATA)
        }
        @Suppress("DEPRECATION")
        info.metaData?.get(META_PLUGIN_ID)?.toString()?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        Log.e(TAG, "Cannot read meta-data of ${javaClass.name}: ${e.message}")
        null
    }

    internal companion object {
        const val TAG = "HalProvider"
        const val META_PLUGIN_ID = "plugin.id"
    }
}
