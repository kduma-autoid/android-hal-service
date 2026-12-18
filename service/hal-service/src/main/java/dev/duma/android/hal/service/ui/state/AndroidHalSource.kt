package dev.duma.android.hal.service.ui.state

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.duma.android.hal.contract.KeyboardFilter
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.contract.isInterfaceDefinerOnly
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.service.HalServiceControl
import dev.duma.android.hal.service.service.ServiceStopLog
import dev.duma.android.hal.service.ui.hardware.HardwareMapper
import dev.duma.android.hal.service.ui.hardware.PluginStatus
import dev.duma.android.hal.service.ui.hardware.ResourceInterfaceNamer
import dev.duma.android.hal.service.ui.hardware.accessStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [HalSource] over the real thing: the `HalService.Companion` statics, Android permission state and
 * Settings.Secure (keyboard filter). When the service is stopped the registries are null, so plugin and
 * interface lists are empty then.
 */
class AndroidHalSource(private val context: Context) : HalSource {

    private val stopLog = ServiceStopLog.of(context)
    private val interfaceNamer = ResourceInterfaceNamer(context)

    /** Tokens are read from Room, which is heavier than the statics, so they are refreshed less often. */
    private var tokensAt = 0L
    private var notShownAt = 0L
    private var notShown = 0
    private var dirtyExitResolved = false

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

        val permissions = DevicePermissions.pluginRows()
        val plugins = descriptors.map { d ->
            // Same precedence as the Hardware list: a pure definer whose contracts are all honoured has nothing of its own.
            val held = registry?.heldInterfaces(d.pluginId).orEmpty()
            val contractIgnored = d.definesInterfaces.any { it.interfaceId !in held }
            val access = accessStatus(d.pluginId, permissions, DevicePermissions.reason(d.pluginId))
            val kind = when {
                d.isInterfaceDefinerOnly && !contractIgnored -> PluginKind.InterfaceDefiner
                d.pluginId in unsupported -> PluginKind.NotSupported
                access == PluginStatus.DriverError -> PluginKind.DriverError
                access == PluginStatus.PermissionPending || access == PluginStatus.PermissionMissing -> PluginKind.PermissionPending
                access != null -> PluginKind.PermissionProblem
                d.pluginId in unavailable -> PluginKind.NotConnected
                contractIgnored -> PluginKind.ContractIgnored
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
            // Same notion of "ready" as Hardware: an experimental provider the user has not opted in to does not count.
            val ready = impls.filter { HardwareMapper.isReady(it, HalService.experimentalConfig) }
            val switchedOff = impls.filter { it.available && it.supported && !it.enabled }
            val definerName = registry.definerForInterface(contract.interfaceId)?.let { names[it] }
            InterfaceFact(
                id = contract.interfaceId,
                name = interfaceNamer.name(contract.interfaceId, definerName),
                total = impls.size,
                ready = ready.size,
                defaultProviderName = impls.firstOrNull { it.isDefault }?.let { names[it.pluginId] ?: it.pluginId },
                brokenProviderName = impls.firstOrNull { it.supported && !it.available }?.let { names[it.pluginId] ?: it.pluginId },
                switchedOff = switchedOff.size,
                switchedOffProviderName = switchedOff.firstOrNull()?.let { names[it.pluginId] ?: it.pluginId },
            )
        }.sortedBy { it.id }

        val command = transports?.getCommandTransports().orEmpty()
        val event = transports?.getEventTransports().orEmpty()
        val broadcast = event.firstOrNull { it.transportId.contains("broadcast", ignoreCase = true) }

        val tokenFacts = readTokens()
        val bundleProblems = registry?.let { HardwareMapper.bundleApps(it.bundleStates.snapshot()).count { app -> app.isIssue } } ?: 0
        // A process that died while the service ran (OOM kill, native crash, ...) is classified here, on the
        // first read of the next process; crashes and startup failures were recorded by the service itself.
        // That can mean an ActivityManager IPC (API 30+), so once per process and off the main thread.
        if (!dirtyExitResolved) {
            dirtyExitResolved = true
            if (!running) withContext(Dispatchers.IO) { stopLog.resolveDirtyExit() }
        }

        return HalSnapshot(
            service = if (running) ServiceState.Running else ServiceState.Stopped,
            host = host,
            port = HalService.boundPort,
            lanAddresses = if (host == HalSnapshot.ALL_INTERFACES) HalServiceControl.deviceLanAddresses() else emptyList(),
            device = readDeviceSetup(context),
            plugins = plugins,
            interfaces = interfaces,
            tokenCount = tokenFacts.count,
            fullAccessTokenCount = tokenFacts.full,
            tokenGrants = tokenFacts.grants,
            bundleAppProblems = bundleProblems,
            transportsOn = command.count { it.isRunning } + event.count { it.isRunning },
            transportsTotal = command.size + event.size,
            broadcastOn = broadcast?.isRunning,
            lastStop = if (!running) stopLog.lastStop() else null,
            requestsNotShown = readNotShown(),
        )
    }

    private class TokenFacts(val count: Int, val full: Int, val grants: List<TokenGrant>)

    private var tokenFacts = TokenFacts(0, 0, emptyList())

    private suspend fun readTokens(): TokenFacts {
        val dao = HalService.tokenDao ?: return TokenFacts(0, 0, emptyList())
        val now = System.currentTimeMillis()
        if (now - tokensAt > TOKEN_REFRESH_MS) {
            tokenFacts = try {
                val all = dao.getAll()
                val parsed = all.map { it to dev.duma.android.hal.service.auth.parsePermissions(it.permissions) }
                TokenFacts(
                    all.size,
                    parsed.count { "*" in it.second },
                    parsed.filter { (t, perms) -> "*" !in perms && (t.expiresAt == null || t.expiresAt > now) }
                        .map { (t, perms) -> TokenGrant(t.clientId, perms) },
                )
            } catch (_: Exception) {
                tokenFacts
            }
            tokensAt = now
        }
        return tokenFacts
    }

    /** Requests of the last 24 h that no one could see (improvement #11); same refresh rate as the token counts. */
    private suspend fun readNotShown(): Int {
        val now = System.currentTimeMillis()
        if (now - notShownAt > TOKEN_REFRESH_MS) {
            notShown = try {
                TokenDatabase.get(context).accessRequestDao().countNotShownSince(now - NOT_SHOWN_WINDOW_MS)
            } catch (_: Exception) {
                notShown
            }
            notShownAt = now
        }
        return notShown
    }

    override fun start() {
        stopLog.clear()
        HalServiceControl.start(context)
    }

    override fun stop() {
        HalServiceControl.stop(context) // records the user's stop
    }

    companion object {
        private const val TOKEN_REFRESH_MS = 5_000L
        private const val NOT_SHOWN_WINDOW_MS = 24L * 60 * 60 * 1000

        /** "[Interface] Printer" (definer plugin name) -> "Printer"; no definer -> the id, capitalised. */
        internal fun interfaceDisplayName(interfaceId: String, definerName: String?): String =
            definerName?.removePrefix("[Interface]")?.trim()?.takeIf { it.isNotEmpty() }
                ?: interfaceId.replaceFirstChar { it.uppercase() }
    }
}

/** Also used to recheck the onboarding footer without waiting for the next repository poll. */
internal fun readDeviceSetup(context: Context): DeviceSetup {
    val required = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    return DeviceSetup(
        notificationsRequired = required,
        permissions = DevicePermissions.rows(context),
        notificationState = DevicePermissions.notificationState.value,
        overlayState = DevicePermissions.overlayState.value,
        keyboardState = DevicePermissions.keyboardState.value,
        setupReady = DevicePermissions.setupReady.value,
        // Notification permission check; below Android 13 there is nothing to grant.
        notificationsGranted = !required ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        overlayGranted = Settings.canDrawOverlays(context),
        // Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES: reflects the setting, not that events arrive.
        keyboardFilterEnabled = KeyboardFilter.isEnabled(context),
    )
}
