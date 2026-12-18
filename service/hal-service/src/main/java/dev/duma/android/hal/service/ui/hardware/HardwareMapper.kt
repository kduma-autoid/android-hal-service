package dev.duma.android.hal.service.ui.hardware

import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.SetupCode
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.contract.isInterfaceDefinerOnly
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.PluginSettingsConfig
import dev.duma.android.hal.service.plugin.BundleBindState
import dev.duma.android.hal.service.plugin.BundleRecord
import dev.duma.android.hal.routing.CandidateState
import dev.duma.android.hal.routing.ImplementationSelector
import dev.duma.android.hal.routing.PluginCandidate
import dev.duma.android.hal.routing.PluginSource
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.service.ui.components.EventDocUi
import dev.duma.android.hal.service.ui.components.MethodDocUi
import dev.duma.android.hal.service.ui.state.InterfaceHint
import dev.duma.android.hal.service.ui.state.Severity

/**
 * Reads the real [PluginRegistry] into the Hardware UI models and writes user changes back through the
 * same calls the old Dashboard/detail activities used (`setInterfaceOrder`, `setInterfaceEnabled`,
 * [ExperimentalConfig], [PluginSettingsConfig]). Everything is looked up on each call, so a read after
 * a write sees the change.
 *
 * Differences from the old activities are deliberate and listed in the spec (2.4 to 2.6): pure
 * definers leave the plugin list, unavailable plugins are marked in the detail, the experimental opt-in
 * also covers experimental events, unsupported providers neither move nor switch, and provider state
 * keeps hardware and user preference apart.
 */
class HardwareMapper(
    private val registry: () -> PluginRegistry?,
    private val experimental: () -> ExperimentalConfig?,
    private val settings: PluginSettingsConfig?,
    private val keyboardFilterEnabled: () -> Boolean,
    private val namer: InterfaceNamer = InterfaceNamer.Raw,
) : HardwareBackend {

    // ------------------------------------------------------------------ lists

    override fun readLists(): HardwareListsUi? {
        val reg = registry() ?: return null
        val facts = Facts(reg)
        val filterOn = keyboardFilterEnabled()
        val plugins = facts.descriptors.mapNotNull { d ->
            val held = reg.heldInterfaces(d.pluginId)
            // A pure definer whose contracts are all honoured has nothing of its own to show; the interface is
            // listed under Interfaces. One whose contract was refused stays, as "Contract ignored".
            if (d.isInterfaceDefinerOnly && d.definesInterfaces.all { it.interfaceId in held }) return@mapNotNull null
            val notices = reg.noticesOf(d.pluginId)
            PluginListItem(
                id = d.pluginId,
                name = d.name,
                status = facts.status(d),
                source = sourceOf(reg, d.pluginId),
                version = d.version,
                methods = d.allMethods.size,
                events = d.allEvents.size,
                keyboardFilterOff = !filterOn && reg.keyboardFilterRulesOf(d.pluginId).isNotEmpty(),
                description = d.description,
                warningNotices = notices.count { it.level == PluginNotice.Level.WARNING },
                errorNotices = notices.count { it.level == PluginNotice.Level.ERROR },
            )
        }.sortedBy { it.name.lowercase() }

        val interfaces = reg.getRegisteredInterfaces().map { contract ->
            val impls = reg.getAllInterfaceImplementors(contract.interfaceId)
            val ready = impls.count { isReady(it, experimental()) }
            val switchedOff = impls.filter { it.available && it.supported && !it.enabled }
            InterfaceListItem(
                id = contract.interfaceId,
                name = interfaceName(reg, facts, contract.interfaceId),
                ready = ready,
                total = impls.size,
                defaultProviderName = impls.firstOrNull { it.isDefault }?.let { facts.nameOf(it.pluginId) },
                switchedOff = switchedOff.size,
                hint = InterfaceHint.of(
                    ready,
                    switchedOff.firstOrNull()?.let { facts.nameOf(it.pluginId) },
                    impls.firstOrNull { it.supported && !it.available }?.let { facts.nameOf(it.pluginId) },
                ),
                description = namer.description(contract.interfaceId, contract.description),
            )
        }.sortedWith(compareBy({ it.severity != Severity.Problem }, { !it.available }, { it.name.lowercase() }))
        return HardwareListsUi(PluginListUi(plugins, bundleApps(reg.bundleStates.snapshot())), InterfaceListUi(interfaces))
    }

    // ------------------------------------------------------------------ plugin detail

    override fun readPlugin(id: String): DetailState<PluginDetailUi> {
        val reg = registry() ?: return DetailState.ServiceStopped
        val facts = Facts(reg)
        val d = facts.descriptors.find { it.pluginId == id } ?: return DetailState.NotFound
        val status = facts.status(d)
        val info = reg.getPluginInfo(id)

        val plugin = reg.getPlugin(id)
        val declared = try { plugin?.getSettings().orEmpty() } catch (_: Exception) { emptyList() }
        val setupCodes = plugin?.let(::setupCodesOf).orEmpty()
        val codeIds = setupCodes.map { it.id }.toSet()
        val notices = reg.noticesOf(id)
            .map { n -> n.copy(setupCodes = n.setupCodes.filter { it in codeIds }) }
            .sortedByDescending { it.level.ordinal }

        val allMethods = d.groups.flatMap { g -> g.methods.map { g.name.orEmpty() to it } }
        val allEvents = d.groups.flatMap { g -> g.events.map { g.name.orEmpty() to it } }
        // The old screen flagged only methods; an experimental event needs the opt-in just the same.
        val expMethods = allMethods.count { d.experimental || it.second.experimental }
        val expEvents = allEvents.count { d.experimental || it.second.experimental }
        val expConfig = experimental()

        val rules = reg.keyboardFilterRulesOf(id).map { it.toString() }.sorted()

        val provides = d.interfaces.map { b ->
            val contract = reg.getInterfaceContract(b.interfaceId)
            val unsupported = contract?.methods.orEmpty().mapNotNull { m ->
                val gate = contract?.features?.firstOrNull { m.name in it.methods }?.key
                if (gate == null || gate in b.features) null else m.name to gate
            }
            ProvidedInterfaceUi(
                id = b.interfaceId,
                name = interfaceName(reg, facts, b.interfaceId),
                version = contract?.version,
                priority = b.priority,
                features = b.features,
                registered = contract != null,
                supportedMethods = (contract?.methods?.size ?: 0) - unsupported.size,
                totalMethods = contract?.methods?.size ?: 0,
                unsupported = unsupported,
            )
        }

        val held = reg.heldInterfaces(id)
        val defines = d.definesInterfaces.map { c ->
            val reason = if (c.interfaceId in held) null else when (val holder = reg.definerForInterface(c.interfaceId)) {
                null -> IgnoredReason.NotRegistered
                id -> IgnoredReason.Displaced
                else -> IgnoredReason.DefinedBy(holder, facts.nameOf(holder))
            }
            DefinedInterfaceUi(
                id = c.interfaceId,
                name = interfaceName(reg, facts, c.interfaceId, fallbackDefiner = d.name),
                version = c.version,
                methodCount = c.methods.size,
                features = c.features.map { it.key },
                ignored = reason,
            )
        }

        return DetailState.Ready(
            PluginDetailUi(
                id = id,
                name = d.name,
                version = d.version,
                source = sourceOf(reg, id),
                packageName = info?.packageName,
                status = status,
                wholePluginExperimental = d.experimental,
                capabilities = d.capabilities.filter { it.isNotBlank() }.let { if (it.singleOrNull() == id) emptyList() else it },
                settings = declared.map { s ->
                    SettingUi(s.key, s.title, s.description, settings?.getBoolean(id, s.key, s.default) ?: s.default)
                },
                // The instance is gone (a race with a disconnect); an unsupported plugin never has one and says so already.
                settingsUnavailable = plugin == null && status != PluginStatus.NotSupported,
                keyboardFilter = rules.takeIf { it.isNotEmpty() }?.let { KeyboardFilterUi(it, keyboardFilterEnabled()) },
                experimental = if ((d.experimental || expMethods > 0 || expEvents > 0) && expConfig != null) {
                    ExperimentalUi(expConfig.isPluginEnabled(id), expMethods, expEvents)
                } else null,
                methods = allMethods.map { (group, m) -> methodItem(m, group, d.experimental, id) },
                events = allEvents.map { (group, e) -> eventItem(e, group, d.experimental, id) },
                provides = provides,
                defines = defines,
                // The plugin's own service, not its app: a sibling service rejected for a duplicate id says nothing about this one.
                bundle = info?.packageName?.let { pkg ->
                    ownRecord(reg.bundleStates.snapshot(), pkg, id)?.let { bundleApps(listOf(it)).single() }
                },
                description = d.description,
                notices = notices,
                setupCodes = setupCodes,
                implementation = reg.getPluginSlot(id)?.let(::implementation),
            ),
        )
    }

    /** Setup codes per plugin instance: constant for an instance, and over Binder for a bundle, so asked once. */
    private val setupCodeCache = java.util.WeakHashMap<HalPlugin, List<SetupCode>>()

    /** A plugin that fails to answer has none; the failure is not remembered, so the next read asks again. */
    private fun setupCodesOf(plugin: HalPlugin): List<SetupCode> {
        synchronized(setupCodeCache) { setupCodeCache[plugin] }?.let { return it }
        val codes = try { plugin.getSetupCodes() } catch (_: Exception) { return emptyList() }
        synchronized(setupCodeCache) { setupCodeCache[plugin] = codes }
        return codes
    }

    // ------------------------------------------------------------------ interface detail

    override fun readInterface(id: String): DetailState<InterfaceDetailUi> {
        val reg = registry() ?: return DetailState.ServiceStopped
        val contract = reg.getInterfaceContract(id) ?: return DetailState.NotFound
        val facts = Facts(reg)
        val providers = reg.getAllInterfaceImplementors(id).map { ref ->
            ProviderUi(
                pluginId = ref.pluginId,
                name = facts.nameOf(ref.pluginId),
                source = sourceOf(reg, ref.pluginId),
                isDefault = ref.isDefault,
                available = ref.available,
                supported = ref.supported,
                enabled = ref.enabled,
                experimentalOff = ref.experimental && experimental()?.isPluginEnabled(ref.pluginId) != true,
            )
        }
        val methods = contract.methods.map { m ->
            val gate = contract.features.firstOrNull { m.name in it.methods }?.key
            methodItem(m, "", contract.experimental, id, needs = gate)
        }
        val permissions = contract.methods.map { it.requiredPermission }.distinct()
        return DetailState.Ready(
            InterfaceDetailUi(
                id = id,
                name = interfaceName(reg, facts, id),
                version = contract.version,
                features = contract.features.map { it.key },
                definedBy = reg.definerForInterface(id)?.let { DefinerUi(it, facts.nameOf(it)) },
                order = providers.filter { it.supported },
                unsupported = providers.filter { !it.supported },
                methods = methods,
                events = contract.events.map { eventItem(it, "", contract.experimental, id) },
                commonPermission = if (contract.methods.size >= 2) permissions.singleOrNull() else null,
                description = namer.description(id, contract.description),
            ),
        )
    }

    // ------------------------------------------------------------------ writes

    override fun setPluginSetting(pluginId: String, key: String, value: Boolean) {
        settings?.setBoolean(pluginId, key, value)
        try { registry()?.getPlugin(pluginId)?.onSettingChanged(key, value) } catch (_: Exception) { /* a plugin must not break the UI */ }
    }

    override fun setExperimental(pluginId: String, enabled: Boolean) {
        val config = experimental() ?: return
        if (enabled) config.enablePlugin(pluginId) else config.disablePlugin(pluginId)
    }

    override fun setProviderEnabled(interfaceId: String, pluginId: String, enabled: Boolean) {
        registry()?.setInterfaceEnabled(interfaceId, pluginId, enabled)
    }

    override fun moveProvider(interfaceId: String, pluginId: String, delta: Int) {
        val reg = registry() ?: return
        val all = reg.getAllInterfaceImplementors(interfaceId)
        val order = all.filter { it.supported }.map { it.pluginId }.toMutableList()
        val from = order.indexOf(pluginId)
        val to = from + delta
        if (from < 0 || to < 0 || to >= order.size) return
        order[from] = order[to].also { order[to] = order[from] }
        // setInterfaceOrder takes the full list: unsupported providers keep their relative order, at the end.
        reg.setInterfaceOrder(interfaceId, order + all.filter { !it.supported }.map { it.pluginId })
    }

    override fun setImplementation(pluginId: String, choice: ImplementationChoice) {
        registry()?.setPreferredImplementation(pluginId, (choice as? ImplementationChoice.Specific)?.sourceId)
    }

    // ------------------------------------------------------------------ helpers

    /** One read of the registry's descriptor and state sets, shared by everything a call maps. */
    private inner class Facts(val reg: PluginRegistry) {
        val descriptors: List<PluginDescriptor> = reg.getAllDescriptors()
        private val byId = descriptors.associateBy { it.pluginId }
        private val unsupported = reg.getUnsupportedPluginIds()
        private val unavailable = reg.getUnavailablePluginIds()

        fun nameOf(pluginId: String) = byId[pluginId]?.name ?: pluginId

        fun status(d: PluginDescriptor): PluginStatus = when {
            d.pluginId in unsupported -> PluginStatus.NotSupported
            d.pluginId in unavailable -> PluginStatus.NotConnected
            reg.heldInterfaces(d.pluginId).let { held -> d.definesInterfaces.any { it.interfaceId !in held } } -> PluginStatus.ContractIgnored
            d.experimental ->
                if (experimental()?.isPluginEnabled(d.pluginId) == true) PluginStatus.Experimental else PluginStatus.ExperimentalOff
            else -> PluginStatus.Active
        }

        fun definerName(interfaceId: String): String? = reg.definerForInterface(interfaceId)?.let { byId[it]?.name }
    }

    private fun interfaceName(reg: PluginRegistry, facts: Facts, interfaceId: String, fallbackDefiner: String? = null) =
        namer.name(interfaceId, facts.definerName(interfaceId) ?: fallbackDefiner)

    private fun sourceOf(reg: PluginRegistry, pluginId: String) = kindOf(reg.getPluginInfo(pluginId)?.source)

    private fun methodItem(m: MethodDescriptor, group: String, wholeExperimental: Boolean, prefix: String, needs: String? = null) =
        MethodItem(
            MethodDocUi(
                id = m.name, description = m.description, permission = m.requiredPermission,
                params = m.exampleParameters, result = m.exampleOutput, group = group,
                isSuper = m.superRequired, experimental = wholeExperimental || m.experimental, needs = needs,
            ),
            relativeName(m.name, prefix),
        )

    private fun eventItem(e: EventDescriptor, group: String, wholeExperimental: Boolean, prefix: String) =
        EventItem(
            EventDocUi(e.name, e.description, e.exampleEvent, wholeExperimental || e.experimental, group),
            relativeName(e.name, prefix),
        )

    companion object {
        fun kindOf(source: PluginSource?) = when (source) {
            PluginSource.BUILT_IN -> SourceKind.BuiltIn
            PluginSource.EXTERNAL -> SourceKind.External
            PluginSource.APP_EMBEDDED -> SourceKind.AppEmbedded
            null -> SourceKind.Unknown
        }

        /**
         * The "Implementation source" section of one slot. Null while there is nothing to choose or explain:
         * a single candidate that is serving. A lone candidate that is not serving, failed or unsupported
         * still gets the section, because it is the only place that says why the plugin does not work.
         * Usable candidates come in the selector's order, the others after them.
         */
        fun implementation(view: PluginRegistry.PluginSlotView): ImplementationUi? {
            val slot = view.slot
            val only = slot.candidates.singleOrNull()
            if (only != null && only.sourceId == slot.activeSourceId && slot.preferredSourceId.let { it == null || it == only.sourceId } && only.state != CandidateState.FAILED && only.state != CandidateState.UNSUPPORTED) return null
            val ranked = view.selection.ranking
            val rankedIds = ranked.mapTo(HashSet()) { it.sourceId }
            val ordered = ranked + slot.candidates.filter { it.sourceId !in rankedIds }
            val real = ordered.map { it.toUi(it.sourceId == slot.activeSourceId) }
            // A pin whose source is gone (app uninstalled) is kept by the registry; show it, so the radio group
            // always has the selected row it reports.
            val pinned = slot.preferredSourceId
            val candidates = if (pinned != null && real.none { it.sourceId == pinned }) real + missing(pinned) else real
            val automatic = ImplementationSelector.select(slot.candidates, null).winner
            val active = candidates.firstOrNull { it.active }
            return ImplementationUi(
                choice = slot.preferredSourceId?.let { ImplementationChoice.Specific(it) } ?: ImplementationChoice.Automatic,
                candidates = candidates,
                reason = view.selection.reason,
                automaticName = automatic?.displayName(),
                automaticBuiltIn = automatic?.source == PluginSource.BUILT_IN,
                preferredUnavailable = view.selection.preferredUnavailable,
                activeName = active?.name,
                activeBuiltIn = active?.source == SourceKind.BuiltIn,
            )
        }

        /** What the UI calls a candidate: its app label, else its package, else the raw sourceId. */
        private fun PluginCandidate.displayName() = label?.takeIf { it.isNotBlank() } ?: packageName ?: sourceId

        /** The pinned source is not a candidate any more; its sourceId is `package/class`, so the package names it. */
        private fun missing(sourceId: String) = ImplementationCandidateUi(
            sourceId = sourceId,
            name = sourceId.substringBefore('/').ifEmpty { sourceId },
            source = SourceKind.Unknown,
            packageName = null,
            version = "",
            active = false,
            state = ImplementationState.Missing,
        )

        private fun PluginCandidate.toUi(active: Boolean) = ImplementationCandidateUi(
            sourceId = sourceId,
            name = if (source == PluginSource.BUILT_IN) null else displayName(),
            source = kindOf(source),
            packageName = packageName.takeIf { source != PluginSource.BUILT_IN },
            version = buildVersionName?.takeIf { it.isNotBlank() } ?: pluginVersion.toString(),
            active = active,
            state = when {
                state == CandidateState.FAILED -> ImplementationState.Failed
                state == CandidateState.UNSUPPORTED || !supported -> ImplementationState.Unsupported
                !contractCompatible -> ImplementationState.ContractIncompatible
                !connectable || state == CandidateState.REMOVED -> ImplementationState.NotConnected
                state == CandidateState.DISCOVERED || state == CandidateState.INSPECTING -> ImplementationState.Inspecting
                state == CandidateState.ACTIVATING -> ImplementationState.Connecting
                state == CandidateState.STANDBY -> ImplementationState.Standby
                else -> ImplementationState.Ready
            },
            error = lastError.takeIf { state == CandidateState.FAILED },
        )

        /**
         * Groups per-service records into one row per app. [BundleAppUi.problemServices] counts the services in
         * a problem state (Failed, Disconnected, NoPlugin). When only some services have a problem the app's
         * [BundleAppUi.state] is the worst state among the others, so one rejected service (say a duplicate
         * plugin id) does not mark the whole app Failed; when all of them do, the worst state decides.
         * The error shown is the one of the worst problem service.
         */
        fun bundleApps(records: List<BundleRecord>): List<BundleAppUi> =
            records.groupBy { it.packageName }.map { (pkg, rs) ->
                val problems = rs.filter { it.state.toApp().isProblem }
                val basis = if (problems.size < rs.size) rs - problems.toSet() else rs
                val state = basis.minOf { it.state.toApp() }
                val worstProblem = problems.minOfOrNull { it.state.toApp() }
                val failing = problems.filter { it.state.toApp() == worstProblem }.firstNotNullOfOrNull { it.lastError }
                BundleAppUi(
                    packageName = pkg,
                    name = rs.firstNotNullOfOrNull { it.appLabel?.takeIf { l -> l.isNotBlank() } } ?: pkg,
                    versionName = rs.firstNotNullOfOrNull { it.versionName },
                    state = state,
                    connectedPlugins = rs.count { it.state == BundleBindState.Connected },
                    totalServices = rs.size,
                    problemServices = problems.size,
                    error = failing?.kind.takeIf { worstProblem == BundleAppState.Failed },
                    errorDetail = failing?.detail.takeIf { worstProblem == BundleAppState.Failed },
                    lastConnectedAtMillis = rs.mapNotNull { it.lastConnectedAtMillis }.maxOrNull(),
                )
            }.sortedWith(compareBy({ !it.isIssue }, { it.name.lowercase() }))

        /** The record of the plugin's own service: [pluginId] within [packageName], a connected one first. */
        fun ownRecord(records: List<BundleRecord>, packageName: String, pluginId: String): BundleRecord? =
            records.filter { it.packageName == packageName && it.pluginId == pluginId }
                .minByOrNull { it.state.toApp().let { s -> if (s == BundleAppState.Connected) 0 else 1 } }

        private fun BundleBindState.toApp() = when (this) {
            BundleBindState.Failed -> BundleAppState.Failed
            BundleBindState.Disconnected -> BundleAppState.Disconnected
            BundleBindState.Connecting -> BundleAppState.Connecting
            BundleBindState.NoPlugin -> BundleAppState.NoPlugin
            BundleBindState.Detected -> BundleAppState.Detected
            BundleBindState.Connected -> BundleAppState.Connected
            BundleBindState.Standby -> BundleAppState.Standby
        }

        /** `sunmi.printer.print` under `sunmi.printer` -> `print`. A name outside the prefix stays whole. */
        fun relativeName(name: String, prefix: String): String =
            if (name.length > prefix.length + 1 && name.startsWith("$prefix.")) name.substring(prefix.length + 1) else name

        /**
         * A provider calls would reach right now: present, supported, switched on, and (for an experimental
         * plugin) opted in. Same rule as the registry's default, without the caller's own access.
         */
        fun isReady(ref: PluginRegistry.ProviderRef, experimental: ExperimentalConfig?): Boolean =
            ref.available && ref.supported && ref.enabled &&
                (!ref.experimental || experimental?.isPluginEnabled(ref.pluginId) == true)
    }
}
