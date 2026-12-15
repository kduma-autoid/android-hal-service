package dev.duma.android.hal.client.provider

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins

/** A provider service of this app as found in the manifest. */
data class DeclaredSlotService(val component: String, val pluginId: String?)

/** Result of [HalProviderDiagnostics.check]; every list is empty when the setup is consistent. */
data class ProviderDiagnosticsReport(
    /** False when `HalEmbeddedPlugins.install` was not called (nothing else can be checked then). */
    val hostInstalled: Boolean,
    /** SHARED plugins without a service that declares them: HAL can never discover them. */
    val sharedWithoutSlot: List<String> = emptyList(),
    /** Services whose `plugin.id` names no registered plugin: HAL would record a null binding. */
    val slotsForUnknownPlugin: List<DeclaredSlotService> = emptyList(),
    /** Services pointing at a PRIVATE plugin: they refuse to bind. */
    val slotsForPrivatePlugin: List<DeclaredSlotService> = emptyList(),
    /** Plugin id -> components declaring it more than once. */
    val duplicateSlots: Map<String, List<String>> = emptyMap(),
    /** Provider services without a `plugin.id` meta-data. */
    val slotsWithoutPluginId: List<String> = emptyList(),
    /** The manifest query failed, so slot checks were skipped (not "every plugin lacks a slot"). */
    val manifestUnreadable: Boolean = false,
) {
    val isHealthy: Boolean
        get() = hostInstalled && !manifestUnreadable && sharedWithoutSlot.isEmpty() && slotsForUnknownPlugin.isEmpty() &&
            slotsForPrivatePlugin.isEmpty() && duplicateSlots.isEmpty() && slotsWithoutPluginId.isEmpty()

    /** Human-readable problems, one per line item. */
    val problems: List<String>
        get() = buildList {
            if (!hostInstalled) add("Embedded plugin host is not installed: call HalEmbeddedPlugins.install(...) in Application.onCreate")
            sharedWithoutSlot.forEach { add("SHARED plugin '$it' has no provider service in the manifest (declare an HalPluginSlotN with plugin.id=$it)") }
            slotsForUnknownPlugin.forEach { add("Service ${it.component} declares plugin.id='${it.pluginId}' which is not registered in HalEmbeddedPlugins") }
            slotsForPrivatePlugin.forEach { add("Service ${it.component} exports PRIVATE plugin '${it.pluginId}': register it as SHARED or remove the service") }
            duplicateSlots.forEach { (id, components) -> add("Plugin '$id' is declared by several services: ${components.joinToString()}") }
            if (manifestUnreadable) add("Could not read this app's provider services from PackageManager; slot declarations were not checked")
            slotsWithoutPluginId.forEach { add("Provider service $it has no plugin.id meta-data") }
        }
}

/**
 * Runtime self-check of the provider declaration. Run it in debug builds (e.g. from `Application.onCreate`
 * after `install`) to catch mismatches between the manifest and `HalEmbeddedPlugins.install` before HAL
 * does: HAL records a service that does not bind as a null binding and the plugin silently never appears.
 */
object HalProviderDiagnostics {
    private const val TAG = "HalProvider"

    /** Reads this app's manifest and the installed host. Never throws. */
    fun check(context: Context): ProviderDiagnosticsReport {
        val host = HalEmbeddedPlugins.host
        val plugins = host?.catalog?.value?.plugins?.associate { it.pluginId to it.shared }
        return evaluate(plugins, declaredServices(context))
    }

    /** [check] plus a log line (error level) per problem; returns the report. */
    fun checkAndLog(context: Context): ProviderDiagnosticsReport =
        check(context).also { report ->
            if (report.isHealthy) Log.i(TAG, "Provider declaration is consistent")
            else report.problems.forEach { Log.e(TAG, it) }
        }

    /**
     * The pure part. [plugins] maps every registered plugin id to "is SHARED" (null = host not installed);
     * [declared] are the app's provider services in manifest order, or null when they could not be read.
     */
    fun evaluate(plugins: Map<String, Boolean>?, declared: List<DeclaredSlotService>?): ProviderDiagnosticsReport {
        if (plugins == null) return ProviderDiagnosticsReport(hostInstalled = false)
        if (declared == null) return ProviderDiagnosticsReport(hostInstalled = true, manifestUnreadable = true)
        val withId = declared.filter { it.pluginId != null }
        val byId = withId.groupBy { it.pluginId!! }
        return ProviderDiagnosticsReport(
            hostInstalled = true,
            sharedWithoutSlot = plugins.filterValues { it }.keys.filter { it !in byId }.sorted(),
            slotsForUnknownPlugin = withId.filter { it.pluginId !in plugins },
            slotsForPrivatePlugin = withId.filter { plugins[it.pluginId] == false },
            duplicateSlots = byId.filterValues { it.size > 1 }.mapValues { (_, v) -> v.map { it.component } },
            slotsWithoutPluginId = declared.filter { it.pluginId == null }.map { it.component },
        )
    }

    private fun declaredServices(context: Context): List<DeclaredSlotService>? = try {
        val intent = Intent(ProviderManifestGenerator.ACTION_HARDWARE_PLUGIN).setPackage(context.packageName)
        val pm = context.packageManager
        val infos = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        }
        infos.mapNotNull { it.serviceInfo }.map { service ->
            @Suppress("DEPRECATION")
            val id = service.metaData?.get(HalSharedPluginService.META_PLUGIN_ID)?.toString()?.takeIf { it.isNotBlank() }
            DeclaredSlotService(ComponentName(service.packageName, service.name).flattenToShortString(), id)
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not query own provider services: ${e.message}")
        null
    }
}
