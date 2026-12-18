package dev.duma.android.hal.service.permissions

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.SYSTEM_ALERT_WINDOW
import android.Manifest.permission.WRITE_SETTINGS
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.provider.Settings
import dev.duma.android.hal.contract.AidlPluginAdapter
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.plugin.PluginRegistry
import kotlinx.coroutines.CompletableDeferred

data class PermissionRow(
    val key: String,
    val owner: String,
    val ownerLabel: String,
    val permission: String,
    val label: String,
    val pluginIds: Set<String>,
    val plugins: List<String>,
    val purpose: String,
    val required: Boolean,
    val state: PermissionState,
    val settingsOnly: Boolean,
) {
    val problem: Boolean get() = required && state in setOf(
        PermissionState.Denied, PermissionState.TimedOut, PermissionState.SettingsRequired, PermissionState.Restricted,
    )
    val actionable: Boolean get() = state != PermissionState.Granted && state != PermissionState.Pending &&
        state != PermissionState.Queued && state != PermissionState.NotApplicable
}

internal class PermissionOwner(
    val id: String,
    val generation: Long,
    val plugin: HalPlugin,
    val pkg: String,
    val embedded: Boolean,
) {
    val removed = CompletableDeferred<Unit>()
    val remote get() = plugin as? AidlPluginAdapter
    @Volatile var appLabel = pkg
    @Volatile var displayName = id
        private set
    val name by lazy { runCatching { plugin.getDescriptor().name }.getOrDefault(id).also { displayName = it } }
    val requirements by lazy { runCatching { plugin.getPermissionRequirements() }.getOrDefault(emptyList()) }
    fun current(registry: PluginRegistry) = registry.isContextCurrent(id, plugin, generation)
}

internal data class Target(
    val row: PermissionRow,
    val owner: PermissionOwner? = null,
    val device: String? = null,
) {
    val key get() = row.key
    val settings get() = row.settingsOnly || row.state == PermissionState.SettingsRequired
}

internal fun runtimeKey(pkg: String, permission: String) = "$pkg:$permission"

internal fun Context.grant(pkg: String, permission: String): PermissionState = try {
    val result = if (pkg == packageName) checkSelfPermission(permission) else packageManager.checkPermission(permission, pkg)
    if (result == PackageManager.PERMISSION_GRANTED)
        PermissionState.Granted else PermissionState.Missing
} catch (_: RuntimeException) {
    PermissionState.Unknown
}

/** Called on IO. Never dereference a remote adapter while holding a registry lock. */
internal class PermissionInventory(private val app: Context) {
    private val pm = app.packageManager

    fun read(owners: List<PermissionOwner>): List<Target> {
        owners.forEach { it.name }
        val groups = owners.groupBy { it.pkg }.toMutableMap()
        groups.putIfAbsent(app.packageName, emptyList())
        return groups.flatMap { (pkg, sources) ->
            try {
                packageRows(pkg, sources)
            } catch (_: PackageManager.NameNotFoundException) {
                emptyList() // Package removed during inspection.
            } catch (_: SecurityException) {
                emptyList()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun packageRows(pkg: String, sources: List<PermissionOwner>): List<Target> {
        val local = pkg == app.packageName
        val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        val label = info.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
        sources.forEach { it.appLabel = label }
        val declarations = sources.flatMap { owner -> owner.requirements.map { owner to it } }
            .groupBy { it.second.permission }
        return info.requestedPermissions.orEmpty().distinct().mapNotNull { name ->
            if (name == POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33) return@mapNotNull null
            val permission = try { pm.getPermissionInfo(name, 0) } catch (_: PackageManager.NameNotFoundException) {
                return@mapNotNull null
            }
            val special = name == SYSTEM_ALERT_WINDOW || name == WRITE_SETTINGS
            if (!special && permission.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE != PermissionInfo.PROTECTION_DANGEROUS) {
                return@mapNotNull null
            }
            val users = declarations[name].orEmpty()
            // An app sharing a plugin may have many unrelated permissions of its own.
            if (!local && users.isEmpty() && sources.all { it.embedded }) return@mapNotNull null
            // Sunmi's SDK declares WRITE_SETTINGS but the card reader does not require it.
            if (name == WRITE_SETTINGS && users.isEmpty()) return@mapNotNull null
            val provider = if (local) null else users.firstOrNull()?.first ?: sources.first()
            val needsSettings = special || (!local && users.isEmpty()) ||
                (name == android.Manifest.permission.ACCESS_BACKGROUND_LOCATION && Build.VERSION.SDK_INT >= 30)
            val state = when {
                !special -> app.grant(pkg, name)
                !local -> runCatching { provider?.remote?.specialPermissionState(name) }.getOrNull() ?: PermissionState.Unknown
                (if (name == WRITE_SETTINGS) Settings.System.canWrite(app) else Settings.canDrawOverlays(app)) -> PermissionState.Granted
                else -> PermissionState.Missing
            }
            val key = if (local && name in setOf(POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW)) name else runtimeKey(pkg, name)
            Target(PermissionRow(
                key, pkg, label, name, permission.loadLabel(pm).toString(),
                users.map { it.first.id }.toSet(), users.map { it.first.name }.distinct(),
                users.firstOrNull()?.second?.purpose.orEmpty(), users.any { it.second.required },
                state, needsSettings,
            ), provider)
        }
    }
}
