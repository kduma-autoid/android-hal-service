package dev.duma.android.hal.service.ui.state

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.contract.isInterfaceDefinerOnly
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.service.HalServiceControl

/**
 * [HalSource] over the real thing: the `HalService.Companion` statics, Android permission state and
 * Settings.Secure (keyboard filter). When the service is stopped the registries are null, so plugin and
 * interface lists are empty then.
 */
class AndroidHalSource(private val context: Context) : HalSource {

    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Tokens are read from Room, which is heavier than the statics, so they are refreshed less often. */
    private var tokensAt = 0L
    private var tokenCounts = 0 to 0

    override suspend fun read(): HalSnapshot {
        val running = HalService.isServiceRunning
        val host = HalService.boundHost
        val registry = HalService.pluginRegistry
        val transports = HalService.transportRegistry

        val descriptors = registry?.getAllDescriptors().orEmpty()
        val names = descriptors.associate { it.pluginId to it.name }
        val unsupported = registry?.getUnsupportedPluginIds().orEmpty()
        val unavailable = registry?.getUnavailablePluginIds().orEmpty()
        val experimental = registry?.getExperimentalPluginIds().orEmpty()

        val plugins = descriptors.map { d ->
            val kind = when {
                d.isInterfaceDefinerOnly -> PluginKind.InterfaceDefiner
                d.pluginId in unsupported -> PluginKind.NotSupported
                d.pluginId in unavailable -> PluginKind.NotConnected
                d.pluginId in experimental ->
                    if (HalService.experimentalConfig?.isPluginEnabled(d.pluginId) == true) PluginKind.Experimental
                    else PluginKind.ExperimentalOff
                else -> PluginKind.Active
            }
            PluginFact(
                d.pluginId, d.name, kind,
                usesKeyboardFilter = registry?.keyboardFilterRulesOf(d.pluginId)?.isNotEmpty() == true,
            )
        }

        val interfaces = registry?.getRegisteredInterfaces().orEmpty().map { contract ->
            val impls = registry!!.getAllInterfaceImplementors(contract.interfaceId)
            val ready = impls.filter { it.available && it.supported && it.enabled }
            val definerName = registry.definerForInterface(contract.interfaceId)?.let { names[it] }
            InterfaceFact(
                id = contract.interfaceId,
                name = interfaceDisplayName(contract.interfaceId, definerName),
                total = impls.size,
                ready = ready.size,
                defaultProviderName = ready.firstOrNull()?.let { names[it.pluginId] ?: it.pluginId },
                brokenProviderName = impls.firstOrNull { it.supported && !it.available }?.let { names[it.pluginId] ?: it.pluginId },
            )
        }.sortedBy { it.id }

        val command = transports?.getCommandTransports().orEmpty()
        val event = transports?.getEventTransports().orEmpty()
        val broadcast = event.firstOrNull { it.transportId.contains("broadcast", ignoreCase = true) }

        val (tokens, full) = readTokens()
        val stop = prefs.getString(KEY_STOPPED_BY, null)?.let { runCatching { StopReason.valueOf(it) }.getOrNull() }

        return HalSnapshot(
            service = if (running) ServiceState.Running else ServiceState.Stopped,
            host = host,
            port = HalService.boundPort,
            lanAddresses = if (host == HalSnapshot.ALL_INTERFACES) HalServiceControl.deviceLanAddresses() else emptyList(),
            device = readDevice(),
            plugins = plugins,
            interfaces = interfaces,
            tokenCount = tokens,
            fullAccessTokenCount = full,
            transportsOn = command.count { it.isRunning } + event.count { it.isRunning },
            transportsTotal = command.size + event.size,
            broadcastOn = broadcast?.isRunning,
            // Only the user's own Stop is recorded today; system/error exits need the backend (improvement #2).
            lastStop = if (!running && stop != null) LastStop(stop, prefs.getLong(KEY_STOPPED_AT, 0L)) else null,
        )
    }

    private fun readDevice(): DeviceSetup {
        val required = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        return DeviceSetup(
            notificationsRequired = required,
            // Same check as DashboardActivity's Security tab; below Android 13 there is nothing to grant.
            notificationsGranted = !required ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            overlayGranted = Settings.canDrawOverlays(context),
            // Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES: reflects the setting, not that events arrive.
            keyboardFilterEnabled = KeyboardFilter.isEnabled(context),
        )
    }

    private suspend fun readTokens(): Pair<Int, Int> {
        val dao = HalService.tokenDao ?: return 0 to 0
        val now = System.currentTimeMillis()
        if (now - tokensAt > TOKEN_REFRESH_MS) {
            tokenCounts = try {
                val all = dao.getAll()
                all.size to all.count { "*" in dev.duma.android.hal.service.auth.parsePermissions(it.permissions) }
            } catch (_: Exception) {
                tokenCounts
            }
            tokensAt = now
        }
        return tokenCounts
    }

    override fun start() {
        prefs.edit().remove(KEY_STOPPED_BY).apply()
        HalServiceControl.start(context)
    }

    override fun stop() {
        prefs.edit().putString(KEY_STOPPED_BY, StopReason.User.name).putLong(KEY_STOPPED_AT, System.currentTimeMillis()).apply()
        HalServiceControl.stop(context)
    }

    companion object {
        private const val PREFS = "hal_ui_state"
        private const val KEY_STOPPED_BY = "stopped_by"
        private const val KEY_STOPPED_AT = "stopped_at"
        private const val TOKEN_REFRESH_MS = 5_000L

        /** "[Interface] Printer" (definer plugin name) -> "Printer"; no definer -> the id, capitalised. */
        internal fun interfaceDisplayName(interfaceId: String, definerName: String?): String =
            definerName?.removePrefix("[Interface]")?.trim()?.takeIf { it.isNotEmpty() }
                ?: interfaceId.replaceFirstChar { it.uppercase() }
    }
}
