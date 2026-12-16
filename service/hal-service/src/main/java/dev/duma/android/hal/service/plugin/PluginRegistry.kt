package dev.duma.android.hal.service.plugin

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import dev.duma.android.hal.contract.AidlPluginAdapter
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.ConfirmedRelease
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.HandoverResult
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.contract.asPluginResult
import dev.duma.android.hal.routing.CandidateState
import dev.duma.android.hal.routing.ImplementationSelection
import dev.duma.android.hal.routing.ImplementationSelector
import dev.duma.android.hal.routing.PluginCandidate
import dev.duma.android.hal.routing.PluginSlot
import dev.duma.android.hal.routing.PluginSource
import dev.duma.android.hal.routing.ProviderCandidate
import dev.duma.android.hal.routing.ProviderResolution
import dev.duma.android.hal.routing.ProviderResolver
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.ImplementationPreferenceConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Registry of all hardware plugins and of every implementation (candidate) offered for them.
 * Manages plugin lifecycle: registration, external discovery via PackageManager, initialization with
 * PluginContext, and command routing. Reads are lock-free over concurrent maps so transports can call
 * in from any thread.
 *
 * ## Candidates and the active implementation
 *
 * A logical plugin (`pluginId`) can be offered by several sources at once: HAL itself (built-in), a
 * bundle APK (external) or an app embedding the SDK (app-embedded). Each offer is a *candidate*,
 * keyed by its `sourceId` inside the plugin's slot. Exactly one candidate per slot is *active*; it
 * alone lives in [plugins] (so routing, the interface index, availability and initialization
 * generations keep working per pluginId). [reselect] is the only thing that changes which one:
 * [ImplementationSelector] ranks the eligible candidates — user preference, newest build, then
 * built-in over external over app-embedded — from the candidate set alone, so the outcome never
 * depends on discovery, registration or bind-completion order.
 *
 * ## Locking
 *
 *  - Every mutation of the candidate layer (registration, discovery, binding callbacks, preference
 *    changes, [initializeAll], [disconnectAll]) runs under the registry monitor. Today all of them
 *    come from the main thread; the monitor keeps the check-then-act rules (who holds an interface,
 *    which candidate wins) true if that ever changes.
 *  - [availabilityLock] guards [plugins], [activeSource], [available], [activeInitialization],
 *    [failedInitialization] and [capabilityToPlugin] transitions, so a Binder callback
 *    (`setPluginAvailable`, event delivery, an initialization report) sees ownership and token
 *    together. It is never held across a plugin or Binder call.
 *  - Binder calls into a plugin happen outside [availabilityLock] but, for activation and
 *    deactivation, inside the registry monitor — as `registerExternal` always did. Inspection of a
 *    freshly bound service (id, version, support, build info, descriptor) is read *before* taking
 *    the monitor. No Binder callback of a plugin re-enters a monitor-guarded method.
 *  - Candidate metadata ([CandidateRecord.meta]) is an immutable snapshot swapped through a volatile
 *    field, so the Dashboard reads slots without locking.
 */
class PluginRegistry {

    companion object {
        private const val TAG = "PluginRegistry"
        private const val ACTION_HARDWARE_PLUGIN = "dev.duma.android.hal.HARDWARE_PLUGIN"
        const val EVENT_PLUGINS_CHANGED = "system.plugins.changed"
        const val EVENT_INTERFACES_CHANGED = "system.interfaces.changed"

        /** `change` values of [EVENT_PLUGINS_CHANGED]. */
        const val CHANGE_AVAILABILITY = "availability"
        const val CHANGE_CONNECTED = "connected"
        const val CHANGE_DISCONNECTED = "disconnected"
        /** The active implementation of a plugin switched to another source; the payload adds `sourceId`. */
        const val CHANGE_IMPLEMENTATION = "implementation"

        /** Manifest `<meta-data>` of a plugin service, read by discovery without binding. */
        const val META_PLUGIN_ID = "plugin.id"
        const val META_SOURCE = "plugin.source"
        const val META_VERSION = "plugin.version"
        const val META_BUILD_VERSION_CODE = "plugin.build.versionCode"
        const val META_BUILD_VERSION_NAME = "plugin.build.versionName"
        const val META_LABEL = "plugin.label"

        /** Upper bound of select/activate rounds for one plugin (each failing round marks a candidate FAILED). */
        private const val MAX_RESELECT_ROUNDS = 16

        /** Left out of the time a provider is given for a hand-over, so its answer beats the registry's deadline. */
        private const val HANDOVER_MARGIN_MS = 500L
        private const val LISTED = "\u0000listed"

        /** sourceId of an in-process plugin: the class is unique per build, the pluginId may be shared. */
        fun builtInSourceId(plugin: HalPlugin): String = "builtin:" + plugin.javaClass.name
    }

    /** The active implementation of a plugin: where it comes from. Routing's [PluginSource]. */
    data class PluginInfo(
        val source: PluginSource,
        val packageName: String? = null
    )

    /** Which implementation serves a plugin, for `system.status`/`system.describe` (plan section 12). */
    data class ImplementationInfo(
        val source: PluginSource,
        val sourceId: String,
        val packageName: String?,
        val buildVersionCode: Long?,
        val buildVersionName: String?,
    )

    /** One plugin's candidates and how the selector ranks them. [selection] is computed on read. */
    data class PluginSlotView(val slot: PluginSlot, val selection: ImplementationSelection)

    /** A provider of an interface, as surfaced to callers/clients (see [getInterfaceProviders]). */
    data class ProviderRef(
        val pluginId: String,
        val source: PluginSource?,
        val version: Int,
        val priority: Int,
        val features: List<String>,
        val isDefault: Boolean,
        val available: Boolean,
        val supported: Boolean = true,
        val enabled: Boolean = true,
        /** The provider *plugin* is experimental — gated by settings or the caller's token. */
        val experimental: Boolean = false
    )

    /**
     * One candidate. [meta] is the immutable view the selector and the UI read; everything else is
     * registry-internal and only touched under the registry monitor.
     */
    private inner class CandidateRecord(
        val sourceId: String,
        /** The service of an external/app-embedded candidate; null for a built-in. */
        val component: ComponentName?,
        initial: PluginCandidate,
    ) {
        @Volatile var meta: PluginCandidate = initial

        val pluginId: String get() = meta.pluginId
        val source: PluginSource get() = meta.source

        /**
         * The instance the registry can call right now: a built-in always, an external one while its
         * binding is connected. Null for an external candidate that is not bound.
         */
        @Volatile var plugin: HalPlugin? = null

        /** The last instance a connection produced; only the identity is used (see [unregisterExternal]). */
        @Volatile var lastInstance: HalPlugin? = null

        /** Descriptor read at inspection, for listing an unsupported candidate that is not kept bound. */
        @Volatile var descriptor: PluginDescriptor? = null

        /** Inspected, and its build leaves it no API at all (see [isEmptyApi]); never listed anywhere. */
        @Volatile var emptyApi = false

        /** What the manifest declared; the fallback until (and when) the service itself says nothing. */
        var declaredPluginId: String? = null
        var declaredBuildCode: Long? = null
        var declaredBuildName: String? = null

        /** A built-in waiting behind a non-built-in active implementation; holds its contracts (see [updateReserve]). */
        var reserved = false

        var binding: ExternalBinding? = null

        /**
         * `IHardwarePlugin.getContractVersion` read at inspection (null: not an AIDL provider, or never
         * inspected). Below 3 the provider cannot confirm a hand-over and is released best effort.
         */
        @Volatile var contractVersion: Int? = null

        fun update(f: (PluginCandidate) -> PluginCandidate) { meta = f(meta) }
        fun setState(state: CandidateState) = update { it.copy(state = state) }
    }

    /** An unconfirmed release blocks the slot, even after the caller's deadline. */
    private class Handover(
        val from: CandidateRecord,
        val token: Long,
        val timeoutMs: Long,
        val deadline: Runnable,
        val mayRetry: Boolean,
        val previousError: String?,
        var blocked: Boolean = false,
    )

    /** What reading a freshly bound service told us, without initializing it. */
    private class Inspection(
        val pluginId: String,
        val version: Int,
        val supported: Boolean,
        val build: PluginBuildInfo?,
        val contractVersion: Int?,
        val descriptor: PluginDescriptor?,
        val empty: Boolean,
    )

    /** The live plugin of every slot: at most one per id (see class doc). Written under [availabilityLock]. */
    private val plugins = ConcurrentHashMap<String, HalPlugin>()
    /** pluginId to the sourceId of the candidate in [plugins]. Written together with it. */
    private val activeSource = ConcurrentHashMap<String, String>()

    /** The active sourceId clients were last told about, per plugin (absent: nothing; [LISTED]: only an unsupported copy). */
    private val announcedState = ConcurrentHashMap<String, String>()

    /** The release ([buildKey]) of the implementation in [announcedState], so an update of the same source is announced. */
    private val announcedBuild = ConcurrentHashMap<String, String>()

    /** Hand-overs in flight by pluginId, see [Handover] (guarded by the registry monitor). */
    private val handovers = HashMap<String, Handover>()
    private val nextHandoverToken = AtomicLong(0L)

    /** Deadline for one release attempt. A late confirmation can still unblock the slot. */
    @Volatile var handoverTimeoutMs: Long = 7_000L

    /**
     * The Binder calls of confirmed releases. One thread per call: a provider that never answers must not
     * hold up the hand-over of any other plugin.
     */
    private val handoverCalls: ExecutorService by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val n = AtomicInteger()
        Executors.newCachedThreadPool { r -> Thread(r, "hal-handover-${n.incrementAndGet()}").apply { isDaemon = true } }
    }

    /** Test seam: hand-overs in flight (all must have ended, or been cleared, when a test is over). */
    internal fun pendingHandoverCount(): Int = synchronized(this) { handovers.size }

    /** Test seam: how many hand-overs were ever started (monotonic), to tell "nothing happened meanwhile". */
    internal fun startedHandoverCount(): Long = nextHandoverToken.get()

    /** Nesting of [reselect] calls (guarded by the registry monitor); only depth 0 announces. */
    private var reselectDepth = 0

    /** Plugin ids reselected while a call was open; announced when the outermost one finishes. */
    private val touchedIds = LinkedHashSet<String>()
    /** pluginId to all its candidates by sourceId, including ones that lost. Mutated under the monitor. */
    private val slots = ConcurrentHashMap<String, ConcurrentHashMap<String, CandidateRecord>>()
    /** External and app-embedded candidates by their service. */
    private val externalRecords = ConcurrentHashMap<ComponentName, CandidateRecord>()
    private val capabilityToPlugin = ConcurrentHashMap<String, HalPlugin>()
    private var packageReceiver: Pair<Context, BroadcastReceiver>? = null
    @Volatile private var discoveryContext: Context? = null

    /**
     * How long an INSPECTING or ACTIVATING external candidate may wait for its service to answer
     * before it is marked FAILED ("bind timeout") and the slot selects again.
     */
    @Volatile var bindTimeoutMs: Long = 10_000L
    private val mainHandler by lazy(LazyThreadSafetyMode.PUBLICATION) { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** What discovery and binding of other apps' plugin services did, for the UI. Record only. */
    val bundleStates = BundleStateTracker()
    // Dynamic availability: a registered plugin whose value is false is loaded but its
    // capabilities are not routable/advertised (e.g. hardware currently absent).
    private val available = ConcurrentHashMap<String, Boolean>()

    // Interface layer (see InterfaceContract / InterfaceBinding). All keyed by interfaceId / pluginId.
    private val registeredInterfaces = ConcurrentHashMap<String, InterfaceContract>()
    private val interfaceProviders = ConcurrentHashMap<String, CopyOnWriteArraySet<String>>()
    private val interfaceBindings = ConcurrentHashMap<String, List<InterfaceBinding>>()
    private val interfaceDefinitionsByPlugin = ConcurrentHashMap<String, List<String>>()
    /** Which plugin's contract is the one currently registered for an interface. */
    private val interfaceDefinerOwner = ConcurrentHashMap<String, String>()
    /** Interfaces a built-in has defined in this process; never redefinable from outside. */
    private val builtInDefinedInterfaces = CopyOnWriteArraySet<String>()

    /** User ordering / enable-disable preferences per interface. Null until wired by the service. */
    var interfacePreferenceConfig: InterfacePreferenceConfig? = null

    /** User's experimental opt-ins; consulted when an experimental plugin provides an interface. */
    var experimentalConfig: ExperimentalConfig? = null

    /**
     * The user's pinned implementation per plugin. Wire it before registering plugins so the very
     * first selection honours it; assigning it later reselects every slot.
     */
    var implementationPreferenceConfig: ImplementationPreferenceConfig? = null
        set(value) {
            synchronized(this@PluginRegistry) {
                field = value
                slots.keys.toList().forEach { reselect(it) }
            }
        }

    /** Preferences when no [implementationPreferenceConfig] is wired (tests, embedded use). */
    private val memoryPreferences = ConcurrentHashMap<String, String>()

    /** Keyboard filter rules each registered plugin declared (see `HalPlugin.getKeyboardFilterRules`). */
    private val keyboardRulesByPlugin = ConcurrentHashMap<String, Set<KeyboardFilterRule>>()

    /**
     * Union of [keyboardRulesByPlugin], replaced as a whole on every change so the keyboard filter
     * reads it on each key event without locking.
     */
    @Volatile
    var keyboardFilterRules: Set<KeyboardFilterRule> = emptySet()
        private set

    /**
     * Notices each plugin published through its context ([PluginContext.setNotices]), for the UI only: clients never
     * see them. Written under [availabilityLock] together with the generation check, and dropped whenever the
     * instance or its initialize generation changes, so a displaced or re-initialized plugin's notices never stay.
     */
    private val noticesByPlugin = ConcurrentHashMap<String, List<PluginNotice>>()

    /** Where the *active* implementation of each plugin comes from. */
    private val pluginInfo = ConcurrentHashMap<String, PluginInfo>()
    @Volatile private var pendingInit: Pair<Context, EventBus>? = null

    /**
     * A PluginContext is scoped to both the plugin object and one initialize call. The id alone is
     * insufficient: a late USB/Binder callback from a displaced plugin could otherwise toggle the
     * replacement registered under the same id. These maps contain no Binder calls and are therefore
     * safe to consult from a Binder callback.
     */
    private class InitializationToken(
        val plugin: HalPlugin,
        val generation: Long
    )

    /** Process-lifetime monotonic generation; never reset on disconnect/re-register. */
    private val nextInitializationGeneration = AtomicLong(0L)
    private val activeInitialization = ConcurrentHashMap<String, InitializationToken>()

    /**
     * Initializations that reported failure and wait for the main thread to fail the candidate over (see
     * [onInitializationResult]). The token has already left [activeInitialization], so nothing the failed
     * instance does counts any more; this only remembers WHICH generation failed, until [deactivate] or the
     * failover consumes it. Guarded by [availabilityLock].
     */
    private val failedInitialization = ConcurrentHashMap<String, InitializationToken>()
    private val availabilityLock = Any()

    /** The active implementation's origin; for a plugin only listed as unsupported, that listing's. */
    fun getPluginInfo(pluginId: String): PluginInfo? =
        pluginInfo[pluginId] ?: listedUnsupportedRecord(pluginId)?.let { PluginInfo(it.source, it.meta.packageName) }

    /** The registered plugin instance (in-process or AIDL adapter), e.g. to read its settings. */
    fun getPlugin(pluginId: String): HalPlugin? = plugins[pluginId]

    /** Which implementation serves [pluginId] right now, or null when none does. */
    fun getImplementation(pluginId: String): ImplementationInfo? {
        val rec = activeRecord(pluginId) ?: return null
        val m = rec.meta
        return ImplementationInfo(m.source, m.sourceId, m.packageName, m.buildVersionCode, m.buildVersionName)
    }

    private fun activeRecord(pluginId: String): CandidateRecord? {
        val sourceId = activeSource[pluginId] ?: return null
        return slots[pluginId]?.get(sourceId)
    }

    // ---- Slots: the candidate view ------------------------------------------------------------

    private fun preferredOf(pluginId: String): String? =
        implementationPreferenceConfig?.getPreferred(pluginId) ?: memoryPreferences[pluginId]

    /** [pluginId]'s candidates, the active one and the user's preference; null for an unknown plugin. */
    fun getPluginSlot(pluginId: String): PluginSlotView? {
        val records = slots[pluginId]?.values?.toList()?.takeIf { it.isNotEmpty() } ?: return null
        val preferred = preferredOf(pluginId)
        val metas = records.map { it.meta }
        val slot = PluginSlot(
            pluginId = pluginId,
            candidates = metas.sortedWith(ImplementationSelector.comparator(preferred)),
            activeSourceId = activeSource[pluginId],
            preferredSourceId = preferred,
        )
        return PluginSlotView(slot, ImplementationSelector.select(metas, preferred))
    }

    private fun retryFailed(record: CandidateRecord) {
        record.update { it.copy(lastError = null, connectable = true) }
        if (record.component == null) {
            record.setState(if (record.plugin != null) CandidateState.STANDBY else CandidateState.FAILED)
        } else if (record.binding == null) {
            bindForInspection(record)
        }
    }

    fun getPluginSlots(): List<PluginSlotView> =
        slots.keys.sorted().mapNotNull { getPluginSlot(it) }

    /**
     * Pins [pluginId] to the candidate [sourceId], or back to automatic selection with null. The
     * choice is kept while that source is absent: selection falls back and returns when it is back.
     */
    @Synchronized
    fun setPreferredImplementation(pluginId: String, sourceId: String?) {
        val config = implementationPreferenceConfig
        if (config != null) {
            config.setPreferred(pluginId, sourceId)
        } else if (sourceId.isNullOrEmpty()) {
            memoryPreferences.remove(pluginId)
        } else {
            memoryPreferences[pluginId] = sourceId
        }
        // Choosing a FAILED candidate explicitly tries it once more, so the user can recover without
        // reinstalling anything.
        sourceId?.let { slots[pluginId]?.get(it) }?.takeIf { it.meta.state == CandidateState.FAILED }?.let { retryFailed(it) }
        reselect(pluginId)
    }

    // ---- Registration ---------------------------------------------------------------------------

    /**
     * A plugin that offers nothing at all has no reason to be registered. That is what a `stable`
     * build leaves behind for a plugin which is experimental as a whole: `stripExperimental()` empties
     * its descriptor, but the class itself is still on the classpath and still registers. Listing it
     * shows a plugin with an empty API in the Dashboard and in describe, so treat it as absent from
     * this build instead — it is kept as an UNSUPPORTED candidate (so the slot still tells what was
     * offered) but never listed, never selected.
     *
     * Interface work does not go through `groups`, so it must be checked separately: a definer's
     * entire contribution is [PluginDescriptor.definesInterfaces], and a provider implements the
     * contract's methods without redeclaring their descriptors, leaving only
     * [PluginDescriptor.interfaces]. Both legitimately have empty groups — judging them by
     * methods/events alone would unregister every definer and every pure provider, which silently
     * takes the whole interface layer down.
     */
    private fun isEmptyApi(descriptor: PluginDescriptor): Boolean {
        if (descriptor.definesInterfaces.isNotEmpty() || descriptor.interfaces.isNotEmpty()) return false
        return descriptor.allMethods.isEmpty() && descriptor.allEvents.isEmpty()
    }

    private fun readDescriptor(pluginId: String, plugin: HalPlugin): PluginDescriptor? = try {
        plugin.getDescriptor()
    } catch (e: Exception) {
        Log.w(TAG, "getDescriptor() failed for $pluginId: ${e.message}")
        null
    }

    private fun safeBuildInfo(plugin: HalPlugin): PluginBuildInfo? = try {
        plugin.buildInfo
    } catch (e: Exception) {
        Log.w(TAG, "buildInfo unavailable: ${e.message}")
        null
    }

    private fun addRecord(record: CandidateRecord) {
        slots.computeIfAbsent(record.pluginId) { ConcurrentHashMap() }[record.sourceId] = record
    }

    /**
     * Drops [record] from its slot (and the slot when it was the last one). Called once the record is
     * already ineligible and [reselect] has moved the slot on.
     */
    private fun dropRecord(record: CandidateRecord) {
        val id = record.pluginId
        slots[id]?.let { recs ->
            recs.remove(record.sourceId, record)
            if (recs.isEmpty()) slots.remove(id, recs)
        }
    }

    /*
     * Registration is serialized. Its ownership rules are check-then-act across several maps — "is
     * this interface free", then "take it" — so two registrations interleaving could both see it free
     * and the last writer would win over the first definer. Today every call comes from the main
     * thread (HalService.onCreate, ServiceConnection callbacks), so the lock costs nothing and keeps
     * the rules true if that ever changes.
     */
    @Synchronized
    fun registerBuiltIn(plugin: HalPlugin) {
        val id = plugin.pluginId
        val sourceId = builtInSourceId(plugin)
        if (slots[id]?.containsKey(sourceId) == true) {
            // The same class twice: built-in ids are unique by construction, so this is a repeat.
            Log.i(TAG, "Built-in plugin $id ($sourceId) already registered — ignored")
            return
        }
        val descriptor = readDescriptor(id, plugin)
        val empty = descriptor != null && isEmptyApi(descriptor)
        val supported = plugin.isSupported()
        val usable = supported && !empty
        val build = safeBuildInfo(plugin)
        val record = CandidateRecord(
            sourceId, null,
            PluginCandidate(
                pluginId = id, sourceId = sourceId, source = PluginSource.BUILT_IN,
                packageName = null, componentName = null,
                pluginVersion = plugin.version,
                buildVersionCode = build?.versionCode, buildVersionName = build?.versionName,
                supported = usable,
                state = if (usable) CandidateState.STANDBY else CandidateState.UNSUPPORTED,
                lastError = if (empty) "no API in this build" else null,
            )
        )
        record.lastInstance = plugin
        record.emptyApi = empty
        if (usable) record.plugin = plugin else record.descriptor = descriptor
        if (empty) {
            Log.i(TAG, "Plugin has no methods or events in this build, skipping: $id")
        } else if (!supported) {
            Log.i(TAG, "Plugin not supported on this device: $id")
        }
        addRecord(record)
        reselect(id)
        if (record.meta.state == CandidateState.ACTIVE) {
            Log.i(TAG, "Registered built-in plugin: $id v${plugin.version}")
        }
    }

    // ---- Selection ------------------------------------------------------------------------------

    /**
     * Brings the slot in line with what the selector ranks first. [mutate] runs first, under the same
     * monitor, for a caller that changes a candidate and wants the announcement computed around it.
     *
     * Only the outermost call for a plugin announces (a bind may complete inside the round and
     * reselect re-entrantly); see [announce].
     */
    private fun reselect(pluginId: String, mutate: (() -> Unit)? = null) = announcementScope {
        touchedIds += pluginId
        mutate?.invoke()
        var rounds = 0
        while (rounds++ < MAX_RESELECT_ROUNDS && reselectStep(pluginId)) { /* a candidate failed; select again */ }
        slots[pluginId]?.values?.forEach { refreshBundleState(it) }
    }

    /**
     * Runs [block] as one announcement scope: whatever it reselects (also for other plugin ids, and
     * from nested scopes) is announced once, when the outermost scope ends, relative to what clients
     * were last told. The drain also runs when [block] throws; the exception is then rethrown as is.
     */
    private fun <T> announcementScope(block: () -> T): T = synchronized(this) {
        reselectDepth++
        try {
            block()
        } finally {
            reselectDepth--
            if (reselectDepth == 0) drainAnnouncements()
        }
    }

    /** Announces every touched id; one failing announcement is logged and does not strand the others. */
    private fun drainAnnouncements() {
        while (touchedIds.isNotEmpty()) {
            val id = touchedIds.first()
            touchedIds.remove(id)
            try {
                announce(id)
            } catch (e: Exception) {
                Log.w(TAG, "Announcing $id failed: ${e.message}")
            }
        }
    }

    /**
     * Announces (`system.plugins.changed`) what clients have not been told yet. The announced state
     * of a slot is [announcedState]: an active sourceId, [LISTED] (only an unsupported copy is
     * listed) or absent (nothing). Only transitions emit:
     * NONE->ACTIVE(external) `connected`, NONE->LISTED `connected`(false), LISTED->ACTIVE `connected`,
     * ACTIVE->ACTIVE' `implementation`(sourceId), ACTIVE->NONE/LISTED and LISTED->NONE `disconnected`
     * (false). A built-in becoming active from NONE is silent. Leaving ACTIVE is deferred while a
     * replacement is still binding or being inspected: its connect (or failure) selects again.
     */
    private fun announce(pluginId: String) {
        val after = activeRecord(pluginId)
        val announced = announcedState[pluginId]
        if (after != null) {
            val build = buildKey(after)
            val sameImplementation = announced == after.sourceId
            if (sameImplementation && announcedBuild[pluginId] == build) return
            announcedState[pluginId] = after.sourceId
            announcedBuild[pluginId] = build
            when {
                // Another source, or the same one updated to another build: the active implementation changed.
                announced != null && announced != LISTED ->
                    emitPluginsChanged(pluginId, isAvailable(pluginId), CHANGE_IMPLEMENTATION, after.sourceId)
                announced == LISTED || after.source != PluginSource.BUILT_IN ->
                    emitPluginsChanged(pluginId, available = true, CHANGE_CONNECTED)
            }
            return
        }
        val now: String? = if (listedUnsupportedRecord(pluginId) != null) LISTED else null
        if (now == announced) return
        if (announced != null) {
            // Leaving what clients were told about: not yet while a candidate is still binding or being
            // inspected (a package update, a standby taking over); its outcome selects again.
            val replacementComing = slots[pluginId]?.values?.any {
                (it.meta.state == CandidateState.ACTIVATING || it.meta.state == CandidateState.INSPECTING) &&
                    it.binding != null && it.meta.connectable
            } == true || handovers[pluginId]?.let { handover ->
                // Defer only for an actual switch. A removed last copy or an unconfirmed
                // release must invalidate the clients' previous catalog immediately.
                !handover.blocked && slots[pluginId]?.values?.any {
                    ImplementationSelector.isEligible(it.meta)
                } == true
            } == true
            if (replacementComing) return
        }
        announcedBuild.remove(pluginId)
        if (now == null) announcedState.remove(pluginId) else announcedState[pluginId] = now
        if (announced == null) emitPluginsChanged(pluginId, available = false, CHANGE_CONNECTED) // NONE -> LISTED
        else emitPluginsChanged(pluginId, available = false, CHANGE_DISCONNECTED)
    }

    /** What identifies a release of the active implementation: its build code, else its plugin version. */
    private fun buildKey(record: CandidateRecord): String =
        record.meta.buildVersionCode?.let { "b$it" } ?: "v${record.meta.pluginVersion}"

    /** One select/swap round. Returns true when a candidate failed during it and another round is needed. */
    private fun reselectStep(pluginId: String): Boolean {
        // The previous copy has not confirmed its release yet: nothing else may activate meanwhile. The
        // hand-over's end selects again ([finishHandover]).
        if (handovers.containsKey(pluginId)) return false
        val records = slots[pluginId] ?: return false
        val selection = ImplementationSelector.select(records.values.map { it.meta }, preferredOf(pluginId))
        val winner = selection.winner?.let { records[it.sourceId] }
        var active = activeRecord(pluginId)
        if (active != null && !ImplementationSelector.isEligible(active.meta)) {
            // Dead, failed, removed or no longer supported: nothing is served until the next one is in.
            val gone = active
            deactivate(gone)
            active = null
            // A failed or unsupported external copy may still hold the device (a failed initialize is not
            // disposed until the unbind): it releases before the next copy initializes. A copy that is being
            // inspected or bound keeps its binding for that; a removed but still bound copy must release too.
            val inUse = gone.meta.state == CandidateState.INSPECTING || gone.meta.state == CandidateState.ACTIVATING
            if (!inUse && beginHandover(pluginId, gone)) return false
        }
        if (winner == null) {
            settle(pluginId, null)
            return false
        }
        if (winner === active) {
            settle(pluginId, winner)
            return false
        }
        if (winner.plugin == null) {
            // An external candidate that is not bound: bind it, and keep serving from the current one
            // until it connects (make-before-break for the binding only). The swap happens in
            // applyInspection once it is up.
            if (winner.meta.state != CandidateState.ACTIVATING) {
                winner.setState(CandidateState.ACTIVATING)
                if (!bind(winner)) return true
            }
            if (active == null) {
                // Nothing serves while the winner binds, and it may never answer: the best candidate
                // that is already connected (typically the built-in in reserve) serves meanwhile, and the
                // swap to the winner happens on connect through the normal path.
                val interim = selection.ranking
                    .mapNotNull { records[it.sourceId] }
                    .firstOrNull { it !== winner && it.plugin != null }
                if (interim != null) {
                    Log.i(TAG, "Plugin $pluginId: ${interim.sourceId} serves until ${winner.sourceId} is bound")
                    if (!activate(interim)) return true
                }
            }
            settle(pluginId, winner)
            return false
        }
        if (active != null) {
            // Only a built-in displaced by an outside implementation waits in reserve; one superseded
            // by another built-in has nothing to wait for (see [updateReserve]).
            if (active.source == PluginSource.BUILT_IN && winner.source != PluginSource.BUILT_IN) active.reserved = true
            Log.i(TAG, "Plugin $pluginId: replacing ${active.sourceId} with ${winner.sourceId}")
            deactivate(active)
            // An external previous copy must let go of the device before the successor initializes.
            if (beginHandover(pluginId, active)) return false
        }
        if (!activate(winner)) return true
        settle(pluginId, winner)
        return false
    }

    /** Starts release of the previous copy before a successor can initialize. */
    private fun beginHandover(pluginId: String, old: CandidateRecord): Boolean {
        if (old.component == null) return handovers.containsKey(pluginId)
        val confirmable = old.plugin as? ConfirmedRelease
        if (confirmable == null || (old.contractVersion ?: 0) < 3 || !old.meta.connectable) {
            if (old.meta.connectable) releaseBinding(old)
            return false
        }
        requestHandover(pluginId, old, confirmable, mayRetry = true)
        return true
    }

    private fun requestHandover(
        pluginId: String,
        old: CandidateRecord,
        confirmable: ConfirmedRelease,
        mayRetry: Boolean,
        previousError: String? = old.meta.lastError,
    ) {
        val token = nextHandoverToken.incrementAndGet()
        val timeoutMs = handoverTimeoutMs
        val deadline = Runnable { finishHandover(pluginId, token, null) }
        handovers[pluginId] = Handover(old, token, timeoutMs, deadline, mayRetry, previousError)
        mainHandler.postDelayed(deadline, timeoutMs)
        try {
            handoverCalls.execute {
                val result = try {
                    confirmable.releaseForHandover((timeoutMs - HANDOVER_MARGIN_MS).coerceAtLeast(1L))
                } catch (e: android.os.DeadObjectException) {
                    HandoverResult.GONE
                } catch (e: Throwable) {
                    HandoverResult.FAILED
                }
                mainHandler.post { finishHandover(pluginId, token, result) }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            mainHandler.post { finishHandover(pluginId, token, HandoverResult.FAILED) }
        }
    }

    private fun finishHandover(pluginId: String, token: Long, result: HandoverResult?) {
        synchronized(this) {
            val handover = handovers[pluginId] ?: return
            if (handover.token != token) return
            mainHandler.removeCallbacks(handover.deadline)
            val old = handover.from
            Log.i(TAG, "Plugin $pluginId: hand-over of ${old.sourceId} ended: ${result ?: "no answer in time"}")
            if (result == HandoverResult.RELEASED || result == HandoverResult.GONE) {
                handovers.remove(pluginId)
                reselect(pluginId) {
                    if (old.meta.lastError?.startsWith("release not confirmed:") == true) {
                        old.update { it.copy(lastError = handover.previousError) }
                    }
                    if (old.meta.state == CandidateState.FAILED || old.meta.state == CandidateState.REMOVED) releaseBinding(old)
                }
                return
            }

            old.update { it.copy(lastError = "release not confirmed: ${result ?: "deadline exceeded after ${handover.timeoutMs} ms"}") }
            // Retry a completed request once. A Binder call that has yet to answer retains its token
            // and may still confirm later. No extra calls are made to a wedged process.
            val provider = old.plugin as? ConfirmedRelease
            if (result != null && result != HandoverResult.UNSUPPORTED && handover.mayRetry && provider != null) {
                requestHandover(pluginId, old, provider, mayRetry = false, previousError = handover.previousError)
            } else {
                handover.blocked = true
                reselect(pluginId)
            }
        }
    }

    /** After a round: let go of bindings nobody needs, and keep the reserve in step with the active source. */
    private fun settle(pluginId: String, winner: CandidateRecord?) {
        val records = slots[pluginId] ?: return
        val active = activeRecord(pluginId)
        for (rec in records.values) {
            if (rec.binding == null) continue
            val needed = rec.meta.state == CandidateState.INSPECTING ||
                rec === active ||
                (rec === winner && rec.meta.state == CandidateState.ACTIVATING) ||
                // Died while serving: the binding stays so Android reconnects it and it can take over again.
                !rec.meta.connectable
            if (!needed) {
                releaseBinding(rec)
                if (rec.meta.state == CandidateState.ACTIVATING) rec.setState(CandidateState.STANDBY)
            }
        }
        updateReserve(pluginId)
    }

    /**
     * Makes [record] the active implementation: registers it, indexes what it declares and — once
     * [initializeAll] has run — initializes it with a fresh generation. The previous implementation
     * is already deactivated. Returns false when it failed instead (marked FAILED, nothing left in
     * the maps), so selection moves on to the next candidate.
     */
    private fun activate(record: CandidateRecord): Boolean {
        val id = record.pluginId
        val plugin = record.plugin ?: return false
        try {
            // Ownership and the active-context token are observed together by availability callbacks.
            // Do not hold this lock while calling plugin code: capability/descriptor calls below
            // may be Binder calls and can synchronously re-enter the registry.
            synchronized(availabilityLock) {
                plugins[id] = plugin
                activeSource[id] = record.sourceId
                available[id] = true
            }
            pluginInfo[id] = PluginInfo(record.source, record.meta.packageName)
            plugin.getCapabilities().forEach { capabilityToPlugin[it] = plugin }
            indexInterfaces(id, plugin, record.source)
            indexKeyboardRules(id, plugin)
            // It indexes its own contracts now; the reserve flag only covers a waiting built-in.
            record.reserved = false
            record.setState(CandidateState.ACTIVE)
            pendingInit?.let { (appContext, eventBus) -> initializePlugin(plugin, eventBus, appContext) }
        } catch (e: Exception) {
            Log.w(TAG, "Activating $id from ${record.sourceId} failed: ${e.message}")
            deactivate(record)
            if (isRemoteDeath(e)) {
                // Its process died under us: not the plugin's fault. Keep the binding, let another
                // candidate serve, and activate it again when Android reconnects it.
                record.update { it.copy(connectable = false) }
                record.plugin = null
                record.component?.let { bundleStates.disconnected(it) }
            } else {
                markFailed(record, BundleErrorKind.StartFailed, "activation failed: ${e.message}", releaseBinding = false)
                beginHandover(id, record)
            }
            return false
        }
        Log.i(TAG, "Plugin $id: ${record.sourceId} is now the active implementation")
        return true
    }

    /** A dead Binder reports that the provider process is gone. */
    private fun isRemoteDeath(e: Throwable): Boolean =
        generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(8).any { it is android.os.DeadObjectException }

    /**
     * Takes [record] out of service. Never calls into the plugin except `dispose()`, which tolerates a
     * dead remote: this also runs after the other process is gone. The old implementation is released
     * before the next one is initialized, so two never hold the hardware at once.
     */
    private fun deactivate(record: CandidateRecord) {
        val id = record.pluginId
        val plugin: HalPlugin?
        synchronized(availabilityLock) {
            if (activeSource[id] != record.sourceId) return
            plugin = plugins.remove(id)
            activeSource.remove(id)
            available.remove(id)
            // The old context can no longer change availability or emit, even when the next
            // implementation has the same plugin id.
            activeInitialization.remove(id)
            failedInitialization.remove(id)
            noticesByPlugin.remove(id)
            if (plugin != null) capabilityToPlugin.values.removeAll { it === plugin }
        }
        pluginInfo.remove(id)
        unindexInterfaces(id)
        unindexKeyboardRules(id)
        if (plugin != null && !safeDispose(plugin, id) && record.component == null) {
            // Built-ins have no Binder endpoint. Retry teardown on their lifecycle thread before
            // allowing the slot to initialize any other implementation.
            val token = nextHandoverToken.incrementAndGet()
            val retry = Runnable {
                synchronized(this) {
                    if (handovers[id]?.token != token) return@synchronized
                    val result = if (safeDispose(plugin, id)) HandoverResult.RELEASED else HandoverResult.FAILED
                    finishHandover(id, token, result)
                }
            }
            handovers[id] = Handover(record, token, handoverTimeoutMs, retry, mayRetry = false, previousError = record.meta.lastError)
            record.update { it.copy(lastError = "release not confirmed: FAILED") }
            mainHandler.post(retry)
        }
        if (record.meta.state == CandidateState.ACTIVE) record.setState(CandidateState.STANDBY)
    }

    /**
     * Marks [record] FAILED with a reason. A failed candidate is not eligible, so the next
     * [reselect] round moves on; only a package change retries an external one.
     */
    private fun markFailed(
        record: CandidateRecord,
        kind: BundleErrorKind,
        detail: String?,
        releaseBinding: Boolean = true
    ) {
        record.update { it.copy(state = CandidateState.FAILED, lastError = detail) }
        if (releaseBinding) releaseBinding(record)
        record.component?.let { bundleStates.failed(it, kind, detail) }
        Log.w(TAG, "Candidate ${record.sourceId} of ${record.pluginId} failed: $detail")
    }

    /** Unbinds an external candidate's service and forgets the instance; a built-in or a hand-fed instance stays. */
    private fun releaseBinding(record: CandidateRecord) {
        val b = record.binding ?: return
        record.binding = null
        b.unbind()
        record.plugin = null
    }

    private fun refreshBundleState(record: CandidateRecord) {
        val component = record.component ?: return
        val current = bundleStates[component]?.state ?: return
        when (record.meta.state) {
            CandidateState.ACTIVE -> if (current != BundleBindState.Connected) bundleStates.connected(component)
            CandidateState.STANDBY ->
                if (record.binding != null && !record.meta.connectable) bundleStates.disconnected(component)
                else if (record.binding == null) bundleStates.standby(component)
            CandidateState.UNSUPPORTED ->
                if (record.emptyApi) {
                    if (current != BundleBindState.Failed) bundleStates.failed(component, BundleErrorKind.NotKept, null)
                } else bundleStates.standby(component)
            CandidateState.ACTIVATING, CandidateState.INSPECTING ->
                if (current != BundleBindState.Connecting && current != BundleBindState.Failed) bundleStates.connecting(component)
            else -> {}
        }
    }

    // ---- Contract reserve -----------------------------------------------------------------------

    /**
     * A built-in displaced by an external or app-embedded implementation does not give up its
     * contracts: it waits in reserve and keeps holding the interfaces it defines — which are closed
     * to outside redefinition from then on — and takes over those an outside definer holds. It is
     * exactly what the external plugin under its id would have been refused had the built-in been
     * first, so the outcome does not depend on arrival order. The plugin itself is not initialized
     * while it waits.
     *
     * Only the best-ranked built-in of a slot waits, and only behind a non-built-in: one superseded by
     * another built-in has nothing to wait for, and kept in reserve it would still lend its contracts
     * to interfaces nobody defines any more.
     */
    private fun updateReserve(pluginId: String) {
        val records = slots[pluginId] ?: return
        val active = activeRecord(pluginId)
        val candidates = if (active != null && active.source != PluginSource.BUILT_IN) {
            records.values.filter {
                it.source == PluginSource.BUILT_IN && it.plugin != null && it.meta.state == CandidateState.STANDBY
            }.sortedWith { a, b -> ImplementationSelector.comparator(null).compare(a.meta, b.meta) }
        } else emptyList()
        val waiting = candidates.firstOrNull()
        for (rec in records.values) {
            if (rec === waiting) {
                if (!rec.reserved) {
                    rec.reserved = true
                    takeOverContracts(rec)
                    Log.i(TAG, "Built-in plugin $pluginId waits in reserve behind ${active?.sourceId}")
                }
            } else if (rec.reserved) {
                rec.reserved = false
                releaseReserve(rec)
            }
        }
    }

    /** What a waiting built-in's contracts do the moment it starts to wait. */
    private fun takeOverContracts(record: CandidateRecord) {
        val id = record.pluginId
        val contracts = definedContracts(id, record.plugin)
        contracts.forEach { contract ->
            val interfaceId = contract.interfaceId
            val owner = interfaceDefinerOwner[interfaceId]
            // pluginInfo[id] belongs to the implementation holding the slot, so name the source.
            val takesOver = mayDefineContract(id, interfaceId, owner, PluginSource.BUILT_IN)
            builtInDefinedInterfaces.add(interfaceId)
            if (takesOver) {
                registeredInterfaces[interfaceId] = contract
                interfaceDefinerOwner[interfaceId] = id
            }
        }
    }

    /** A built-in stops waiting without becoming active: whatever it held that nobody indexes goes to the next holder. */
    private fun releaseReserve(record: CandidateRecord) {
        val id = record.pluginId
        definedContracts(id, record.plugin).forEach { contract ->
            val interfaceId = contract.interfaceId
            if (interfaceDefinerOwner[interfaceId] != id) return@forEach
            if (interfaceId in (interfaceDefinitionsByPlugin[id] ?: emptyList())) return@forEach
            val handover = contractHolderAfter(id, interfaceId)
            if (handover != null) {
                registeredInterfaces[interfaceId] = handover.second
                interfaceDefinerOwner[interfaceId] = handover.first
            } else {
                registeredInterfaces.remove(interfaceId)
                interfaceDefinerOwner.remove(interfaceId)
            }
        }
    }

    private fun definedContracts(pluginId: String, plugin: HalPlugin?): List<InterfaceContract> = try {
        plugin?.getDescriptor()?.definesInterfaces ?: emptyList()
    } catch (e: Exception) {
        Log.w(TAG, "getDescriptor() failed for reserved built-in $pluginId: ${e.message}")
        emptyList()
    }

    /** The built-in of [pluginId]'s slot that waits in reserve, if any. */
    private fun reservedBuiltIn(pluginId: String): CandidateRecord? =
        slots[pluginId]?.values?.firstOrNull { it.reserved }

    // ---- Contract ownership ---------------------------------------------------------------------

    /** Indexes a plugin's defined interfaces (definer) and provided interfaces (bindings). */
    private fun indexInterfaces(pluginId: String, plugin: HalPlugin, source: PluginSource) {
        val descriptor = plugin.getDescriptor()
        if (descriptor.definesInterfaces.isNotEmpty()) {
            descriptor.definesInterfaces.forEach { contract ->
                val id = contract.interfaceId
                val owner = interfaceDefinerOwner[id]
                // Decided before this plugin marks the interface as built-in-defined: the mark closes
                // it to everyone but its holder, and would otherwise shut out a built-in taking it
                // over from an external definer — the one takeover the rules allow.
                val mayDefine = mayDefineContract(pluginId, id, owner, source)
                if (source == PluginSource.BUILT_IN) {
                    builtInDefinedInterfaces.add(id)
                }
                if (mayDefine) {
                    registeredInterfaces[id] = contract
                    interfaceDefinerOwner[id] = pluginId
                } else {
                    Log.w(TAG, "Interface '$id' is already defined by $owner; contract from $pluginId ignored")
                }
            }
            // Recorded even for contracts that lost, so unindexing knows what this plugin claimed and
            // can hand an interface over to it if the current owner goes away.
            interfaceDefinitionsByPlugin[pluginId] = descriptor.definesInterfaces.map { it.interfaceId }
        }
        if (descriptor.interfaces.isNotEmpty()) {
            interfaceBindings[pluginId] = descriptor.interfaces
            descriptor.interfaces.forEach { binding ->
                interfaceProviders.getOrPut(binding.interfaceId) { CopyOnWriteArraySet() }.add(pluginId)
            }
        }
    }

    /** [interfaceId]'s contract as [plugin] (registered as [pluginId]) defines it, or null — also when its descriptor cannot be read. */
    private fun definedContract(pluginId: String, plugin: HalPlugin?, interfaceId: String): InterfaceContract? = try {
        plugin?.getDescriptor()?.definesInterfaces?.firstOrNull { it.interfaceId == interfaceId }
    } catch (e: Exception) {
        Log.w(TAG, "getDescriptor() failed for definer $pluginId: ${e.message}")
        null
    }

    /**
     * Who holds [interfaceId]'s contract once [leavingId] no longer does, and which contract — or null
     * when nobody defines it any more. In order:
     *
     * 1. The built-in waiting in reserve under [leavingId]. The owner map is keyed by pluginId, and an
     *    outside implementation shares that key with the built-in it displaced: when the outside one is
     *    unindexed, the holder is not leaving. The same step keeps the contract when the built-in itself
     *    is being displaced, since [reselectStep] reserves it first. Without it the displaced definer
     *    either took the interface down (every call `not_found`) or lost it to a live definer that had
     *    come second.
     * 2. Another live definer, built-in first. External and app-embedded ones are out once a built-in
     *    defined it.
     * 3. A built-in waiting under another id.
     */
    private fun contractHolderAfter(leavingId: String, interfaceId: String): Pair<String, InterfaceContract>? {
        definedContract(leavingId, reservedBuiltIn(leavingId)?.plugin, interfaceId)?.let { return leavingId to it }
        interfaceDefinitionsByPlugin.entries
            .filter { interfaceId in it.value }
            .map { it.key }
            .sorted()
            .filter { mayDefineContract(it, interfaceId, null) }
            .minByOrNull { if (pluginInfo[it]?.source == PluginSource.BUILT_IN) 0 else 1 }
            ?.let { sid -> definedContract(sid, plugins[sid], interfaceId)?.let { return sid to it } }
        return slots.keys.sorted().firstNotNullOfOrNull { rid ->
            if (rid == leavingId) return@firstNotNullOfOrNull null
            reservedBuiltIn(rid)?.let { reserved -> definedContract(rid, reserved.plugin, interfaceId)?.let { rid to it } }
        }
    }

    /**
     * A contract carries the interface's method signatures and their `requiredPermission`, so a later
     * definer replacing one silently re-specifies the API — and an external plugin's descriptor
     * arrives over binder, from any app holding the HARDWARE_PLUGIN action. Only a built-in may take
     * over from an outside definer (external or app-embedded); otherwise the first definer keeps the
     * interface. This is deliberately the opposite of the plugin-slot rule where a newer outside build
     * wins: there a replacement swaps an implementation, here it would swap the contract everyone is
     * held to.
     */
    private fun mayDefineContract(
        candidateId: String,
        interfaceId: String,
        owner: String?,
        candidateSource: PluginSource? = pluginInfo[candidateId]?.source
    ): Boolean {
        val builtInDefined = interfaceId in builtInDefinedInterfaces
        // An interface a built-in defines is never redefined from outside — not even by a plugin that
        // took the built-in's own pluginId. Deactivating the displaced definer unindexes it before
        // the replacement is indexed, so at that moment the owner map alone would look free.
        if (candidateSource != PluginSource.BUILT_IN && builtInDefined) return false
        if (owner == null || owner == candidateId) return true
        // Once a built-in defined it, whoever owns it is a built-in: a built-in marking an interface
        // always takes it from an outside owner, and when a built-in owner goes, the contract only
        // passes to another built-in (outside ones are refused above). That owner may be waiting in
        // reserve under an id an outside plugin holds, so pluginInfo[owner] would read as outside and
        // the check below would hand the contract to a second built-in. The first one keeps it.
        if (builtInDefined) return false
        val ownerSource = pluginInfo[owner]?.source
        return candidateSource == PluginSource.BUILT_IN && ownerSource != null && ownerSource != PluginSource.BUILT_IN
    }

    /** Removes a plugin's interface registrations/bindings. Uses stored state (no getDescriptor call). */
    private fun unindexInterfaces(pluginId: String) {
        interfaceDefinitionsByPlugin.remove(pluginId)?.forEach { id ->
            if (interfaceDefinerOwner[id] != pluginId) return@forEach
            // Another plugin may still define this interface — hand the contract over rather than
            // unregistering it, so detaching one definer does not take the interface down with it.
            val handover = contractHolderAfter(pluginId, id)
            if (handover != null) {
                val (holder, contract) = handover
                registeredInterfaces[id] = contract
                interfaceDefinerOwner[id] = holder
                Log.i(TAG, "Interface '$id': contract kept, now held by $holder")
            } else {
                registeredInterfaces.remove(id)
                interfaceDefinerOwner.remove(id)
            }
        }
        interfaceBindings.remove(pluginId)?.forEach { binding ->
            interfaceProviders[binding.interfaceId]?.remove(pluginId)
        }
    }

    /**
     * Records the keyboard filter rules of a plugin that just took its slot. Asked once: the list is
     * constant per instance, and the filter must not call into a plugin (or over binder) per key.
     * A plugin failing to answer simply gets no filtering; registration goes on.
     */
    private fun indexKeyboardRules(pluginId: String, plugin: HalPlugin) {
        val rules = try {
            plugin.getKeyboardFilterRules().toSet()
        } catch (e: Exception) {
            Log.w(TAG, "getKeyboardFilterRules() failed for $pluginId: ${e.message}")
            emptySet()
        }
        if (rules.isEmpty()) {
            unindexKeyboardRules(pluginId)
            return
        }
        keyboardRulesByPlugin[pluginId] = rules
        publishKeyboardRules()
        Log.i(TAG, "Plugin $pluginId keyboard filter rules: ${rules.joinToString()}")
    }

    private fun unindexKeyboardRules(pluginId: String) {
        if (keyboardRulesByPlugin.remove(pluginId) != null) publishKeyboardRules()
    }

    private fun publishKeyboardRules() {
        keyboardFilterRules = keyboardRulesByPlugin.values.flatten().toSet()
    }

    /** Keyboard filter rules registered by [pluginId]; empty when it has none or is not registered. */
    fun keyboardFilterRulesOf(pluginId: String): Set<KeyboardFilterRule> =
        keyboardRulesByPlugin[pluginId] ?: emptySet()

    /**
     * Toggles a registered plugin's dynamic availability. When unavailable, its capabilities are
     * removed from routing and excluded from [getSupportedDescriptors] (so system.status/describe
     * hide it); when available again they are restored. Emits [EVENT_PLUGINS_CHANGED] on change.
     * This is the *logical* plugin: it never switches implementations (plan section 5.5).
     */
    fun setPluginAvailability(pluginId: String, isAvailable: Boolean) {
        setPluginAvailability(pluginId, isAvailable, null, null)
    }

    /** Called by a context carrying its plugin-instance/initialize-generation token. */
    internal fun setPluginAvailability(
        pluginId: String,
        isAvailable: Boolean,
        ownerPlugin: HalPlugin?,
        initializeGeneration: Long?
    ) {
        val plugin: HalPlugin
        val previous: Boolean
        synchronized(availabilityLock) {
            plugin = plugins[pluginId] ?: return
            if (!isContextCurrentLocked(pluginId, ownerPlugin, initializeGeneration)) return
            previous = available[pluginId] ?: true
            if (previous == isAvailable) return
            available[pluginId] = isAvailable

            // Removing routing entries needs no plugin/Binder call. Adding them does, so it is
            // deliberately performed below, after leaving this lock.
            if (!isAvailable) {
                capabilityToPlugin.entries.removeIf { it.value === plugin }
            }
        }

        if (isAvailable) {
            // A remote plugin's getCapabilities() is Binder I/O. Never perform it while holding
            // registry or availability locks; the remote side can synchronously call back here.
            val capabilities = try {
                plugin.getCapabilities()
            } catch (e: Exception) {
                Log.w(TAG, "getCapabilities() failed while restoring $pluginId availability: ${e.message}")
                emptyList()
            }
            synchronized(availabilityLock) {
                if (plugins[pluginId] === plugin && available[pluginId] == true &&
                    isContextCurrentLocked(pluginId, ownerPlugin, initializeGeneration)
                ) {
                    capabilities.forEach { capabilityToPlugin[it] = plugin }
                } else {
                    return
                }
            }
        }

        // The event is also scoped to the token. A displacement/reinitialize that happened during
        // the Binder call above must not announce the old instance's state to clients.
        if (plugins[pluginId] !== plugin ||
            !isContextCurrent(pluginId, ownerPlugin, initializeGeneration)
        ) return
        Log.i(TAG, "Plugin $pluginId availability -> $isAvailable")
        emitPluginsChanged(pluginId, isAvailable, CHANGE_AVAILABILITY)
    }

    /**
     * Tells clients the plugin list changed, so they re-read `system.status`/`system.describe`.
     * [available] is whether [pluginId] is routable afterwards; [change] says why: hot-plug
     * ([CHANGE_AVAILABILITY]), an outside implementation appeared ([CHANGE_CONNECTED]) or the last
     * one went away ([CHANGE_DISCONNECTED]), or the active implementation switched
     * ([CHANGE_IMPLEMENTATION], with its [sourceId]).
     * Nothing is sent before [initializeAll]: startup registration has no clients to tell.
     */
    private fun emitPluginsChanged(pluginId: String, available: Boolean, change: String, sourceId: String? = null) {
        pendingInit?.second?.emit(
            EVENT_PLUGINS_CHANGED,
            buildJsonObject {
                put("pluginId", pluginId)
                put("available", available)
                put("change", change)
                sourceId?.let { put("sourceId", it) }
            }.toString(),
            sourcePluginId = "system"
        )
    }

    /** True only for the currently registered plugin and its current initialize generation. */
    internal fun isContextCurrent(
        pluginId: String,
        ownerPlugin: HalPlugin?,
        initializeGeneration: Long?
    ): Boolean = synchronized(availabilityLock) {
        isContextCurrentLocked(pluginId, ownerPlugin, initializeGeneration)
    }

    /** The implementation an event was emitted by: the active candidate's [sourceId] and build (0 when unknown). */
    internal class EmitterIdentity(val sourceId: String?, val buildVersionCode: Long)

    /**
     * The identity to stamp on an event emitted through the context ([ownerPlugin], [initializeGeneration]), or null
     * when that context is no longer current (the event must then be dropped). The currency check and the read of the
     * active record share one critical section, so the identity is the one of the implementation that is still live.
     */
    internal fun currentEmitterIdentity(
        pluginId: String,
        ownerPlugin: HalPlugin?,
        initializeGeneration: Long?
    ): EmitterIdentity? = synchronized(availabilityLock) {
        if (!isContextCurrentLocked(pluginId, ownerPlugin, initializeGeneration)) return null
        val meta = activeRecord(pluginId)?.meta
        EmitterIdentity(meta?.sourceId, meta?.buildVersionCode ?: 0L)
    }

    private fun isContextCurrentLocked(
        pluginId: String,
        ownerPlugin: HalPlugin?,
        initializeGeneration: Long?
    ): Boolean {
        // Keep contexts constructed by older in-process callers source-compatible. All contexts
        // created by initializePlugin carry a non-null token and take the strict path.
        if (ownerPlugin == null && initializeGeneration == null) return true
        if (ownerPlugin == null || initializeGeneration == null) return false
        val token = activeInitialization[pluginId] ?: return false
        return token.plugin === ownerPlugin && token.generation == initializeGeneration &&
            plugins[pluginId] === ownerPlugin
    }

    private fun isAvailable(pluginId: String): Boolean = available[pluginId] ?: true

    // ---- External candidates --------------------------------------------------------------------

    /** What discovery read from one service's manifest. */
    private class Declared(
        val component: ComponentName,
        val pluginId: String,
        val source: PluginSource,
        val version: Int,
        val buildCode: Long?,
        val buildName: String?,
        val label: String?,
    )

    private fun Declared.sourceId() = component.flattenToShortString()

    @Suppress("DEPRECATION") // Bundle.get: a manifest int/string value is read as text either way
    private fun metaString(meta: android.os.Bundle?, key: String): String? =
        meta?.get(key)?.toString()?.takeIf { it.isNotBlank() }

    private fun newExternalRecord(d: Declared, packageLabel: String?): CandidateRecord {
        val record = CandidateRecord(
            d.sourceId(), d.component,
            PluginCandidate(
                pluginId = d.pluginId, sourceId = d.sourceId(), source = d.source,
                packageName = d.component.packageName, componentName = d.component.className,
                pluginVersion = d.version,
                buildVersionCode = d.buildCode, buildVersionName = d.buildName,
                supported = true, state = CandidateState.DISCOVERED,
                label = d.label ?: packageLabel,
            )
        )
        record.declaredPluginId = d.pluginId
        record.declaredBuildCode = d.buildCode
        record.declaredBuildName = d.buildName
        externalRecords[d.component] = record
        addRecord(record)
        return record
    }

    /**
     * Replaces [pluginId]'s notices; an empty list clears them. Only the context of the current instance and
     * initialize generation may do so (same rule as [setPluginAvailability]). No plugin or Binder call is made, so
     * this is safe from any thread, a Binder callback included. Availability does not matter: a plugin may well
     * explain why its hardware is unusable while it is.
     */
    internal fun setPluginNotices(
        pluginId: String,
        notices: List<PluginNotice>,
        ownerPlugin: HalPlugin?,
        initializeGeneration: Long?
    ) {
        synchronized(availabilityLock) {
            if (plugins[pluginId] == null) return
            if (!isContextCurrentLocked(pluginId, ownerPlugin, initializeGeneration)) return
            if (notices.isEmpty()) noticesByPlugin.remove(pluginId) else noticesByPlugin[pluginId] = notices.toList()
        }
    }

    /** The notices [pluginId] currently publishes; empty when none or not registered. Read by the UI on each poll. */
    fun noticesOf(pluginId: String): List<PluginNotice> = noticesByPlugin[pluginId] ?: emptyList()

    /**
     * Finds plugin services other apps declare ([ACTION_HARDWARE_PLUGIN] with `plugin.id` meta-data)
     * and makes every one a candidate of its plugin. A new candidate is bound once to inspect it —
     * id, version, support, build info and descriptor are read, nothing is initialized — and kept
     * bound only while it is the active implementation; a loser is unbound and remembered as STANDBY.
     * With [packageName] only that app is looked at — what [watchPackages] does when an app is
     * installed, updated, enabled or disabled while the service runs; a candidate that FAILED is
     * retried then, since the change may have fixed it. Services that no longer resolve (app removed or
     * disabled, component turned off) are dropped, and the slot selects again.
     *
     * Manifest meta-data (all optional except `plugin.id`): `plugin.source` (`app_embedded`, else
     * external), `plugin.version`, `plugin.build.versionCode`, `plugin.build.versionName`,
     * `plugin.label`. They stand in until the service itself answers.
     */
    @Synchronized
    fun discoverExternal(context: Context, packageName: String? = null) {
        discoveryContext = context
        val intent = Intent(ACTION_HARDWARE_PLUGIN).apply { packageName?.let { setPackage(it) } }
        val pm = context.packageManager
        val declared = pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        val found = LinkedHashMap<ComponentName, Declared>()
        for (info in declared) {
            val meta = info.serviceInfo.metaData
            val pluginId = metaString(meta, META_PLUGIN_ID) ?: continue
            val component = ComponentName(info.serviceInfo.packageName, info.serviceInfo.name)
            found[component] = Declared(
                component = component,
                pluginId = pluginId,
                source = if (metaString(meta, META_SOURCE).equals(PluginSource.APP_EMBEDDED.wireName, ignoreCase = true))
                    PluginSource.APP_EMBEDDED else PluginSource.EXTERNAL,
                version = metaString(meta, META_VERSION)?.toIntOrNull() ?: 0,
                buildCode = metaString(meta, META_BUILD_VERSION_CODE)?.toLongOrNull(),
                buildName = metaString(meta, META_BUILD_VERSION_NAME),
                label = metaString(meta, META_LABEL),
            )
        }
        // Record what was seen, including services that declare the intent but no plugin.id.
        val seen = HashSet<ComponentName>()
        val appLabels = HashMap<ComponentName, String?>()
        for (info in declared) {
            val component = ComponentName(info.serviceInfo.packageName, info.serviceInfo.name)
            seen += component
            val appLabel = appLabelOf(pm, info.serviceInfo)
            appLabels[component] = appLabel
            bundleStates.discovered(component, found[component]?.pluginId, appLabel, versionNameOf(pm, component.packageName))
        }
        bundleStates.retainOnly(packageName, seen)
        Log.i(TAG, "External plugin discovery${packageName?.let { " in $it" } ?: ""}: found ${found.size} services")

        externalRecords.values
            .filter { (packageName == null || it.component?.packageName == packageName) && it.component !in found }
            .forEach {
                Log.i(TAG, "External plugin service gone: ${it.pluginId} from ${it.meta.packageName}")
                removeCandidate(it)
            }

        for ((component, d) in found) {
            var record = externalRecords[component]
            if (record != null && record.declaredPluginId != d.pluginId) {
                // The service now declares another plugin: a different candidate altogether.
                removeCandidate(record)
                record = null
            }
            if (record == null) {
                bindForInspection(newExternalRecord(d, appLabels[component]))
                continue
            }
            refreshDeclared(record, d)
            val retry = record.meta.state == CandidateState.DISCOVERED ||
                (record.meta.state == CandidateState.FAILED && packageName != null)
            if (record.binding == null && retry) bindForInspection(record)
        }
    }

    /** Takes in what the manifest says now; a candidate that has not answered yet adopts the build numbers too. */
    private fun refreshDeclared(record: CandidateRecord, d: Declared) {
        record.declaredBuildCode = d.buildCode
        record.declaredBuildName = d.buildName
        val inspected = record.meta.state != CandidateState.DISCOVERED && record.meta.state != CandidateState.INSPECTING &&
            record.meta.state != CandidateState.FAILED
        record.update {
            it.copy(
                source = d.source,
                label = d.label ?: it.label,
                buildVersionCode = if (inspected) it.buildVersionCode else d.buildCode,
                buildVersionName = if (inspected) it.buildVersionName else d.buildName,
                pluginVersion = if (inspected) it.pluginVersion else d.version,
            )
        }
    }

    private fun bindForInspection(record: CandidateRecord) {
        record.setState(CandidateState.INSPECTING)
        val id = record.pluginId
        if (!bind(record)) reselect(id)
    }

    /**
     * Binds an external candidate's service. Returns false when it could not even start: the candidate
     * is FAILED and the caller selects again.
     */
    private fun bind(record: CandidateRecord): Boolean {
        val component = record.component ?: return false
        val context = discoveryContext
        if (context == null) {
            markFailed(record, BundleErrorKind.BindRefused, "no context to bind from")
            return false
        }
        val binding = ExternalBinding(context, record)
        record.binding = binding
        bundleStates.connecting(component)
        var denied: String? = null
        val bound = try {
            context.bindService(
                Intent(ACTION_HARDWARE_PLUGIN).setComponent(component),
                binding,
                Context.BIND_AUTO_CREATE
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to bind ${record.pluginId} from ${component.packageName}: ${e.message}")
            denied = e.message ?: "denied"
            false
        }
        if (!bound) {
            if (denied != null) markFailed(record, BundleErrorKind.BindDenied, denied)
            else markFailed(record, BundleErrorKind.BindRefused, "bind refused")
            return false
        }
        scheduleBindTimeout(record)
        return true
    }

    /** Fails [record] if, [bindTimeoutMs] from now, the same binding is still waiting for its service. */
    private fun scheduleBindTimeout(record: CandidateRecord) {
        val binding = record.binding ?: return
        mainHandler.postDelayed({
            synchronized(this) {
                val waiting = record.meta.state == CandidateState.INSPECTING || record.meta.state == CandidateState.ACTIVATING
                if (record.binding !== binding || !waiting) return@synchronized
                Log.w(TAG, "Bind timeout for ${record.sourceId}")
                reselect(record.pluginId) { markFailed(record, BundleErrorKind.StartFailed, "bind timeout") }
            }
        }, bindTimeoutMs)
    }

    private fun appLabelOf(pm: PackageManager, service: android.content.pm.ServiceInfo): String? = try {
        service.applicationInfo?.let { pm.getApplicationLabel(it).toString() }
    } catch (_: Exception) { null }

    @Suppress("DEPRECATION")
    private fun versionNameOf(pm: PackageManager, packageName: String): String? = try {
        pm.getPackageInfo(packageName, 0).versionName
    } catch (_: Exception) { null }

    /**
     * Re-runs [discoverExternal] for an app whenever it is installed, updated, enabled, disabled or
     * removed, so a bundle APK takes effect without restarting the service. Stopped by [disconnectAll].
     */
    fun watchPackages(context: Context) {
        if (packageReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                if (pkg == context.packageName) return
                when (intent.action) {
                    // An update arrives as REMOVED(replacing) + ADDED(replacing) + REPLACED; act once.
                    Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_ADDED ->
                        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                }
                // One broadcast is one announcement scope: the candidates are read again and bound
                // again before anything is announced, so an update that changes nothing says nothing.
                announcementScope {
                    // REPLACED: the old process is gone, its bindings may not have reported it yet, and what it
                    // offers may have changed. Inspect every candidate of the app again.
                    if (intent.action == Intent.ACTION_PACKAGE_REPLACED) reinspectPackage(pkg)
                    discoverExternal(context, pkg)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        // Package broadcasts come from the system only; nothing else needs to reach this receiver.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        packageReceiver = context to receiver
    }

    /** Forgets what is known of every candidate of [packageName] except that they exist; discovery binds them again. */
    @Synchronized
    private fun reinspectPackage(packageName: String) {
        externalRecords.values.filter { it.component?.packageName == packageName }.forEach { record ->
            reselect(record.pluginId) {
                releaseBinding(record)
                record.update { it.copy(state = CandidateState.DISCOVERED, connectable = true, lastError = null) }
            }
        }
    }

    /**
     * A service connected: read what it is, without initializing it, and let the slot decide. All
     * Binder reads happen here, before the registry monitor is taken.
     */
    private fun inspect(plugin: HalPlugin): Inspection {
        val id = plugin.pluginId
        val version = plugin.version
        val supported = plugin.isSupported()
        val build = plugin.buildInfo
        val contractVersion = (plugin as? AidlPluginAdapter)?.contractVersion
        val descriptor = plugin.getDescriptor()
        return Inspection(id, version, supported, build, contractVersion, descriptor, isEmptyApi(descriptor))
    }

    /**
     * Applies an inspection and reselects. The candidate ends ACTIVE (it won and keeps its binding),
     * STANDBY (it lost: unbound, metadata kept), UNSUPPORTED (listed only, unbound) or FAILED.
     *
     * @return true when the registry makes use of the service: active, or listed as unsupported with
     *   nothing else under its id. False when nothing of it is in use.
     */
    @Synchronized
    private fun applyInspection(record: CandidateRecord, plugin: HalPlugin, result: Result<Inspection>, via: ExternalBinding?): Boolean {
        val component = record.component ?: return false
        if (externalRecords[component] !== record) {
            via?.unbind() // removed while the bind was pending
            return false
        }
        if (via != null && record.binding !== via) return false // released while the bind was pending
        val inspection = result.getOrElse { e ->
            Log.w(TAG, "Inspecting ${record.sourceId} failed: ${e.message}")
            if (isRemoteDeath(e)) {
                // The process died while being read: keep the binding, inspect again on reconnect.
                reselect(record.pluginId) { record.update { it.copy(connectable = false) }; record.plugin = null }
                scheduleBindTimeout(record)
            } else {
                reselect(record.pluginId) { markFailed(record, BundleErrorKind.StartFailed, "inspection failed: ${e.message}") }
            }
            return false
        }
        if (inspection.pluginId != record.pluginId) {
            // The service answers to another id than its manifest says; trust the service, as always.
            Log.w(TAG, "Service ${record.sourceId} declared ${record.pluginId} but answers ${inspection.pluginId}")
            // Detach it from the old slot first and move it, still INSPECTING, into the new one: the old
            // slot's reselect must not see it (its settle would release the binding this record is about
            // to keep using).
            val oldId = record.pluginId
            dropRecord(record)
            record.update { it.copy(pluginId = inspection.pluginId, state = CandidateState.INSPECTING) }
            addRecord(record)
            reselect(oldId)
        }
        val id = record.pluginId
        record.lastInstance = plugin
        record.contractVersion = inspection.contractVersion
        val usable = inspection.supported && !inspection.empty
        reselect(id) {
            // A reconnect while the old instance still serves (the disconnect was never reported).
            if (activeSource[id] == record.sourceId) deactivate(record)
            record.emptyApi = inspection.empty
            record.descriptor = if (!inspection.supported && !inspection.empty) inspection.descriptor else null
            record.update {
                it.copy(
                    pluginVersion = inspection.version,
                    buildVersionCode = inspection.build?.versionCode ?: record.declaredBuildCode,
                    buildVersionName = inspection.build?.versionName ?: record.declaredBuildName,
                    supported = usable,
                    connectable = true,
                    lastError = if (inspection.empty) "no API in this build" else null,
                    state = if (usable) CandidateState.STANDBY else CandidateState.UNSUPPORTED,
                )
            }
            if (usable) {
                record.plugin = plugin
            } else {
                // Listed (unsupported) or ignored (no API); either way nothing keeps running for it.
                Log.i(TAG, "External plugin ${record.sourceId} ${if (inspection.empty) "has no methods or events" else "is not supported on this device"}: $id")
                releaseBinding(record)
                record.plugin = null
            }
        }
        val kept = record.meta.state == CandidateState.ACTIVE || (!usable && !inspection.empty && listedUnsupportedRecord(id) === record)
        if (kept) Log.i(TAG, "Connected external plugin: $id v${inspection.version} from ${record.meta.packageName}")
        return kept
    }

    /** The process behind [record] died. Its binding stays (Android reconnects it); another candidate serves meanwhile. */
    @Synchronized
    private fun onExternalDisconnected(record: CandidateRecord, via: ExternalBinding?) {
        if (via != null && record.binding !== via) return
        Log.w(TAG, "Disconnected external plugin service: ${record.pluginId} from ${record.meta.packageName}")
        record.component?.let { bundleStates.disconnected(it) }
        handovers[record.pluginId]?.takeIf { it.from === record }?.let {
            mainHandler.removeCallbacks(it.deadline)
            handovers.remove(record.pluginId)
            if (record.meta.state == CandidateState.REMOVED) releaseBinding(record)
        }
        reselect(record.pluginId) {
            record.update { it.copy(connectable = false) }
            record.plugin = null
        }
    }

    /** Bind refused its service for good: [kind]/[detail] are recorded and the slot selects again. */
    @Synchronized
    private fun onExternalBindingFailed(record: CandidateRecord, via: ExternalBinding, kind: BundleErrorKind, detail: String) {
        if (record.binding !== via) return
        reselect(record.pluginId) { markFailed(record, kind, detail) }
    }

    /** A service is gone for good (package removed or disabled): drops the candidate, and selects again if it served. */
    @Synchronized
    private fun removeCandidate(record: CandidateRecord) {
        val component = record.component
        if (component != null) externalRecords.remove(component, record)
        val id = record.pluginId
        reselect(id) {
            record.update { it.copy(state = CandidateState.REMOVED) }
        }
        if (handovers[id]?.from !== record) releaseBinding(record)
        dropRecord(record)
        slots[id]?.let { updateReserve(id) }
    }

    /** One bound plugin service of another app. Callbacks run on the main thread. */
    private inner class ExternalBinding(
        private val context: Context,
        private val record: CandidateRecord
    ) : ServiceConnection {

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (record.binding !== this) return // released while the bind was pending
            val plugin = AidlPluginAdapter(IHardwarePlugin.Stub.asInterface(service))
            val inspection = runCatching { inspect(plugin) }
            applyInspection(record, plugin, inspection, this)
        }

        /** The process died; the binding stays and Android reconnects when it restarts it. */
        override fun onServiceDisconnected(name: ComponentName?) {
            onExternalDisconnected(record, this)
        }

        /**
         * The binding will never reconnect by itself: the app was updated, disabled or force-stopped.
         * The candidate FAILED; bind again if its service still resolves.
         */
        override fun onBindingDied(name: ComponentName) {
            Log.w(TAG, "Binding died for external plugin service: ${record.pluginId} from ${name.packageName}")
            onExternalBindingFailed(record, this, BundleErrorKind.BindingDied, "binding died")
            discoverExternal(context, name.packageName)
        }

        override fun onNullBinding(name: ComponentName) {
            Log.w(TAG, "External plugin service returned no binder: ${record.pluginId} from ${name.packageName}")
            onExternalBindingFailed(record, this, BundleErrorKind.NullBinding, "service returned no binder")
        }

        /** Unbinds without touching the registry. */
        fun unbind() {
            try {
                context.unbindService(this)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "unbindService failed for ${record.pluginId}: ${e.message}")
            }
        }
    }

    /**
     * Test seam for [onServiceConnected]: feeds a service's plugin to the registry as if it had bound
     * and been inspected, without binding anything. The instance is held by the candidate (there is no
     * binding to release), so a loser can win later. [className] and [packageName] give the sourceId.
     *
     * @return true when the registry makes use of [plugin]: it is the active implementation, or
     *   listed as unsupported with nothing else under its id. False when nothing of it is in use.
     */
    @Synchronized
    internal fun registerExternal(
        plugin: HalPlugin,
        packageName: String,
        className: String = plugin.javaClass.name,
        source: PluginSource = PluginSource.EXTERNAL,
    ): Boolean {
        val component = ComponentName(packageName, className)
        val record = externalRecords[component] ?: newExternalRecord(
            Declared(component, plugin.pluginId, source, plugin.version, null, null, null), null
        ).also { it.setState(CandidateState.INSPECTING) }
        record.update { it.copy(source = source) }
        return applyInspection(record, plugin, runCatching { inspect(plugin) }, null)
    }

    /** Test seam: the service of [plugin] is gone for good (package removed). Identified by instance, never calls into it. */
    @Synchronized
    internal fun unregisterExternal(plugin: HalPlugin) {
        val record = externalRecords.values.firstOrNull { it.lastInstance === plugin || it.plugin === plugin } ?: return
        removeCandidate(record)
    }

    /** Test seam: the process behind [plugin] died while its binding stays. */
    @Synchronized
    internal fun externalProcessDied(plugin: HalPlugin) {
        val record = externalRecords.values.firstOrNull { it.lastInstance === plugin || it.plugin === plugin } ?: return
        onExternalDisconnected(record, null)
    }

    /** Test seam: the package of [plugin]'s service failed to bind or died for good. */
    @Synchronized
    internal fun externalFailed(plugin: HalPlugin, detail: String) {
        val record = externalRecords.values.firstOrNull { it.lastInstance === plugin || it.plugin === plugin } ?: return
        reselect(record.pluginId) { markFailed(record, BundleErrorKind.BindingDied, detail) }
    }

    // ---- Initialization -------------------------------------------------------------------------

    /**
     * Initializes every active implementation. A plugin whose `initialize` throws is marked FAILED and
     * the slot selects its next candidate (initialized right away, since startup has begun).
     */
    @Synchronized
    fun initializeAll(appContext: Context, eventBus: EventBus) {
        pendingInit = appContext to eventBus
        for (plugin in plugins.values.toList()) {
            try {
                initializePlugin(plugin, eventBus, appContext)
            } catch (e: Exception) {
                onInitializationFailed(plugin, e)
            }
        }
        Log.i(TAG, "Initialized ${plugins.size} plugins")
    }

    private fun onInitializationFailed(plugin: HalPlugin, e: Exception) {
        val id = plugins.entries.firstOrNull { it.value === plugin }?.key ?: return
        val record = activeRecord(id) ?: return
        reselect(id) {
            if (isRemoteDeath(e)) {
                // The process died, the plugin did not fail: keep the binding, inspect again on reconnect.
                record.update { it.copy(connectable = false) }
                record.plugin = null
                record.component?.let { bundleStates.disconnected(it) }
            } else {
                // The binding stays: the slot's hand-over asks the provider to release the device and
                // unbinds it afterwards, before the next copy initializes ([reselectStep]).
                markFailed(record, BundleErrorKind.StartFailed, "initialization failed: ${e.message}", releaseBinding = false)
            }
        }
    }

    /**
     * The provider's report of how one initialize ended (`IPluginContext.onInitialized`), scoped like every
     * context callback to the plugin instance and initialize generation that produced it. Called on a
     * Binder thread, so it never takes the registry monitor.
     *
     * A success is only logged: the candidate is already active. A failure means the plugin could not start,
     * which is NOT "no hardware" (`setPluginAvailable(false)`, plan 5.5): the candidate must be failed and the
     * slot must select the next copy, exactly as when `initialize` throws synchronously. The generation's
     * token is dropped right here, under [availabilityLock], so the `setPluginAvailable(false)` an older-style
     * provider sends right after is rejected (no `availability` flap), and the failover itself runs on the
     * main thread under the monitor, as every change of the candidate layer does.
     *
     * A report of a displaced or already reported generation is ignored. A missing report is not a failure:
     * a slow initialize must not fail over and thereby put a second copy on the hardware.
     */
    internal fun onInitializationResult(
        pluginId: String,
        ownerPlugin: HalPlugin?,
        generation: Long?,
        success: Boolean,
        error: String?
    ) {
        if (ownerPlugin == null || generation == null) return
        val token: InitializationToken
        synchronized(availabilityLock) {
            if (!isContextCurrentLocked(pluginId, ownerPlugin, generation)) {
                Log.d(TAG, "Plugin $pluginId: ignoring a late initialization report (success=$success)")
                return
            }
            if (success) {
                Log.i(TAG, "Plugin $pluginId: initialization confirmed by the provider")
                return
            }
            token = activeInitialization.remove(pluginId) ?: return
            failedInitialization[pluginId] = token
        }
        Log.w(TAG, "Plugin $pluginId: initialization failed in the provider: $error")
        mainHandler.post {
            synchronized(this) {
                val failed = synchronized(availabilityLock) {
                    val pending = failedInitialization[pluginId]
                    if (pending === token && plugins[pluginId] === ownerPlugin) {
                        failedInitialization.remove(pluginId)
                        true
                    } else false
                }
                if (failed) onInitializationFailed(ownerPlugin, IllegalStateException(error ?: "initialize failed"))
            }
        }
    }

    private fun initializePlugin(plugin: HalPlugin, eventBus: EventBus, appContext: Context) {
        val pluginId = synchronized(availabilityLock) { plugins.entries.firstOrNull { it.value === plugin }?.key } ?: return
        val generation: Long
        synchronized(availabilityLock) {
            if (plugins[pluginId] !== plugin) return
            generation = nextInitializationGeneration.incrementAndGet()
            activeInitialization[pluginId] = InitializationToken(plugin, generation)
            // Notices belong to one initialize; the new one publishes its own (possibly from initialize itself).
            noticesByPlugin.remove(pluginId)
            failedInitialization.remove(pluginId) // a report of the previous generation no longer applies
        }
        val context = PluginContextImpl(
            ownerPluginId = pluginId,
            registry = this,
            eventBus = eventBus,
            applicationContext = appContext,
            ownerPlugin = plugin,
            initializeGeneration = generation
        )
        plugin.setEventCallback(object : HalPluginEventCallback {
            override fun onEvent(eventName: String, jsonData: String) {
                currentEmitterIdentity(pluginId, plugin, generation)?.let {
                    eventBus.emit(eventName, jsonData, pluginId, it.sourceId, it.buildVersionCode)
                }
            }
            override fun onError(deviceType: String, code: Int, message: String) {
                if (isContextCurrent(pluginId, plugin, generation)) {
                    Log.w(TAG, "Plugin $pluginId error [$deviceType]: $code $message")
                }
            }
        })
        plugin.initialize(context)
    }

    // ---- Native routing -------------------------------------------------------------------------

    fun findForMethod(method: String): HalPlugin? {
        // Method format: "capability.operation" e.g. "sunmi.printer.print"
        // Try progressively shorter prefixes to find the capability
        val parts = method.split(".")
        for (i in parts.size - 1 downTo 1) {
            val capability = parts.subList(0, i).joinToString(".")
            val plugin = capabilityToPlugin[capability]
            if (plugin != null) return plugin
        }
        return null
    }

    /**
     * The plugin handling [method] together with the sourceId of its active candidate, resolved in ONE critical
     * section ([availabilityLock], which every slot swap and deactivation holds). The instance a call is dispatched to
     * and the label it gets therefore always belong together, however the slot changes afterwards. The `?: return null`
     * for an instance that is not the live one of its slot is defensive: deactivation already unindexes the capability
     * under this same lock, so it is not expected to be reachable.
     */
    private fun resolveNative(method: String): Pair<HalPlugin, String?>? = synchronized(availabilityLock) {
        val plugin = findForMethod(method) ?: return null
        val id = plugins.entries.firstOrNull { it.value === plugin }?.key ?: return null
        plugin to activeSource[id]
    }

    suspend fun executeOnPlugin(method: String, params: String): CommandResult {
        val (plugin, sourceId) = resolveNative(method)
            ?: return CommandResult.notFound("No plugin handles method: $method")
        // The descriptor is the single source of truth for what is invocable. Methods absent from a
        // plugin's (possibly stability-filtered) descriptor — e.g. experimental methods stripped in a
        // `stable` plugin build — are not callable, even by name.
        if (plugin.getDescriptor().allMethods.none { it.name == method }) {
            return CommandResult.unsupportedMethod(method)
        }
        // Dispatched to exactly the instance resolved above, and labelled with its sourceId.
        val result = runPlugin(plugin, method, params)
        return if (result is CommandResult.Success) result.withSourceId(sourceId) else result
    }

    /**
     * The one place a plugin is invoked for a caller. What it returns is normalized by [asPluginResult], so a
     * plugin cannot answer with HAL's reserved `unauthorized` (a client would re-run the command) and a future
     * execute path cannot forget to do it.
     */
    private suspend fun runPlugin(plugin: HalPlugin, method: String, params: String): CommandResult =
        plugin.execute(method, params).asPluginResult()

    fun getMethodDescriptor(method: String): MethodDescriptor? {
        // Interface methods are owned by the registered contract, not by any provider descriptor.
        for (contract in registeredInterfaces.values) {
            contract.methods.find { it.name == method }?.let { return it }
        }
        val plugin = findForMethod(method) ?: return null
        return plugin.getDescriptor().allMethods.find { it.name == method }
    }

    // ---- Interface layer ------------------------------------------------------------------------

    /** All currently registered interface contracts. */
    fun getRegisteredInterfaces(): List<InterfaceContract> = registeredInterfaces.values.toList()

    /** The plugin that registered [interfaceId] — the settings key gating an experimental interface. */
    fun definerForInterface(interfaceId: String): String? = interfaceDefinerOwner[interfaceId]

    /**
     * The interfaces whose registered contract the plugin registered as [pluginId] actually holds —
     * as opposed to [PluginDescriptor.definesInterfaces], which is what it claims. A definer whose
     * contract was refused (another definer came first, or it is outside and the interface is a
     * built-in's) claims the interface and holds nothing.
     *
     * Under an id an outside implementation took from a built-in, the owner map names that id for both
     * of them. A built-in-defined interface is then held by the built-in waiting in reserve — never by
     * the outside implementation in the slot — so it is not counted for the live plugin.
     */
    fun heldInterfaces(pluginId: String): Set<String> {
        val liveIsBuiltIn = pluginInfo[pluginId]?.source == PluginSource.BUILT_IN
        return interfaceDefinerOwner.entries
            .filter { (interfaceId, owner) ->
                owner == pluginId && (liveIsBuiltIn || interfaceId !in builtInDefinedInterfaces)
            }
            .map { it.key }
            .toSet()
    }

    /** Whether [pluginId]'s own descriptor marks it experimental. */
    private fun isPluginExperimental(pluginId: String): Boolean {
        val plugin = plugins[pluginId] ?: return false
        return try { plugin.getDescriptor().experimental } catch (_: Exception) { false }
    }

    /**
     * Whether an experimental provider is usable by this caller: either the user enabled the plugin
     * in settings, or the caller holds experimental access. A provider failing this gate is not part
     * of the interface for that caller — not the default, not routable, not listed.
     */
    private fun passesExperimentalGate(pluginId: String, callerHasExperimental: Boolean): Boolean =
        !isPluginExperimental(pluginId) ||
            callerHasExperimental ||
            experimentalConfig?.isPluginEnabled(pluginId) == true

    /** The registered contract for [interfaceId], or null if no plugin defines it. */
    fun getInterfaceContract(interfaceId: String): InterfaceContract? = registeredInterfaces[interfaceId]

    /**
     * The registered interface a method belongs to, or null. A method is an interface method only
     * when its interface is registered — so an unregistered interface's methods are never routed
     * here even if a provider is present.
     */
    fun interfaceIdForMethod(method: String): String? {
        for ((id, contract) in registeredInterfaces) {
            if (contract.methods.any { it.name == method }) return id
        }
        return null
    }

    /**
     * The two grouping facts of provider ordering (plan section 6), from the candidates of the
     * provider's slot — not from the active implementation, so a standard provider whose newest copy
     * comes from an app stays standard. A candidate counts unless REMOVED or UNSUPPORTED.
     * Returns (standard, externalPreferred).
     */
    private fun providerGrouping(pluginId: String): Pair<Boolean, Boolean> {
        val live = slots[pluginId]?.values?.map { it.meta }
            ?.filter { it.state != CandidateState.REMOVED && it.state != CandidateState.UNSUPPORTED }
            ?: return false to false
        val hasBuiltIn = live.any { it.source == PluginSource.BUILT_IN }
        val hasExternal = live.any { it.source == PluginSource.EXTERNAL }
        return (hasBuiltIn || hasExternal) to (hasExternal && !hasBuiltIn)
    }

    /** A provider as ordering sees it, plus what callers are shown of it. */
    private class ProviderEntry(val ref: ProviderRef, val candidate: ProviderCandidate)

    private fun providerEntry(
        interfaceId: String,
        pluginId: String,
        version: Int,
        binding: InterfaceBinding,
        config: InterfacePreferenceConfig?,
        callerHasExperimental: Boolean,
        supported: Boolean = true,
        unsupportedDescriptor: PluginDescriptor? = null,
    ): ProviderEntry {
        val isAvail = supported && isAvailable(pluginId)
        val enabled = config?.isEnabled(interfaceId, pluginId) != false
        val experimental = if (supported) isPluginExperimental(pluginId) else unsupportedDescriptor?.experimental == true
        // The gate is only consulted for a provider that could otherwise be used: it can be a Binder call.
        val authorized = if (supported && isAvail && enabled) {
            !experimental || callerHasExperimental || experimentalConfig?.isPluginEnabled(pluginId) == true
        } else true
        val (standard, externalPreferred) = providerGrouping(pluginId)
        val source = if (supported) pluginInfo[pluginId]?.source else getPluginInfo(pluginId)?.source
        return ProviderEntry(
            ProviderRef(
                pluginId = pluginId, source = source, version = version,
                priority = binding.priority, features = binding.features,
                isDefault = false, available = isAvail, supported = supported, enabled = enabled,
                experimental = experimental
            ),
            ProviderCandidate(
                pluginId = pluginId, priority = binding.priority, features = binding.features,
                version = version, standard = standard, externalPreferred = externalPreferred,
                available = isAvail, enabled = enabled, authorized = authorized
            )
        )
    }

    /** The providers of [interfaceId] that are registered, supported and bound to it, unfiltered. */
    private fun registeredProviderEntries(
        interfaceId: String,
        config: InterfacePreferenceConfig?,
        callerHasExperimental: Boolean
    ): List<ProviderEntry> {
        val ids = interfaceProviders[interfaceId] ?: return emptyList()
        return ids.mapNotNull { id ->
            val plugin = plugins[id] ?: return@mapNotNull null
            val binding = interfaceBindings[id]?.firstOrNull { it.interfaceId == interfaceId } ?: return@mapNotNull null
            providerEntry(interfaceId, id, plugin.version, binding, config, callerHasExperimental)
        }
    }

    /**
     * Providers of [interfaceId], usable ones only, preferred first ([ProviderResolver]: user order,
     * then standard providers — HAL's own and bundle APKs — before ones only an app provides, then
     * priority desc, external over built-in, version desc). The first is marked [ProviderRef.isDefault].
     *
     * Experimental provider plugins are omitted unless the user enabled them in settings or
     * [callerHasExperimental] is set, so an experimental backend never becomes the silent default.
     * The default is conservative: callers serving a token pass the caller's access explicitly.
     */
    fun getInterfaceProviders(interfaceId: String, callerHasExperimental: Boolean = false): List<ProviderRef> {
        val config = interfacePreferenceConfig
        val entries = registeredProviderEntries(interfaceId, config, callerHasExperimental).associateBy { it.ref.pluginId }
        val ordered = ProviderResolver.order(entries.values.map { it.candidate }, config?.getOrder(interfaceId) ?: emptyList())
        return ordered.mapIndexed { index, c -> entries.getValue(c.pluginId).ref.copy(isDefault = index == 0) }
    }

    /**
     * ALL implementors of [interfaceId] for the Dashboard — including dynamically unavailable ones
     * and unsupported ones (which are not in the interface index, so they are scanned from the listed
     * unsupported candidates' descriptors). Sorted in effective order; [ProviderRef.isDefault] marks the
     * one routing would pick for a caller with this [callerHasExperimental] access (first available
     * and enabled that also clears the experimental gate). Carries
     * `available`/`supported`/`enabled`/`experimental` flags.
     */
    fun getAllInterfaceImplementors(interfaceId: String, callerHasExperimental: Boolean = false): List<ProviderRef> {
        val config = interfacePreferenceConfig
        val order = config?.getOrder(interfaceId) ?: emptyList()
        val result = LinkedHashMap<String, ProviderEntry>()
        registeredProviderEntries(interfaceId, config, callerHasExperimental).forEach { result[it.ref.pluginId] = it }
        // Unsupported plugins are never indexed — scan their descriptors for a binding.
        listedUnsupportedRecords().forEach { record ->
            val id = record.pluginId
            if (result.containsKey(id)) return@forEach
            val descriptor = record.descriptor ?: return@forEach
            val binding = descriptor.interfaces.firstOrNull { it.interfaceId == interfaceId } ?: return@forEach
            result[id] = providerEntry(
                interfaceId, id, record.meta.pluginVersion, binding, config, callerHasExperimental,
                supported = false, unsupportedDescriptor = descriptor
            )
        }
        val ordered = ProviderResolver.comparator(order).let { cmp -> result.values.sortedWith { a, b -> cmp.compare(a.candidate, b.candidate) } }
        // `isDefault` must name the provider a call would actually reach, so it is computed with the
        // same experimental gate routing applies — otherwise an experimental provider sitting first
        // either takes the flag with it when the caller's listing filters it out, or is advertised as
        // the default for a call that would never go there.
        val defaultId = ordered.firstOrNull { it.candidate.usable }?.ref?.pluginId
        return ordered.map { it.ref.copy(isDefault = it.ref.pluginId == defaultId) }
    }

    /** Sets the user provider order for an interface and notifies clients. */
    fun setInterfaceOrder(interfaceId: String, order: List<String>) {
        interfacePreferenceConfig?.setOrder(interfaceId, order)
        emitInterfacesChanged(interfaceId)
    }

    /** Enables/disables a provider for an interface and notifies clients. */
    fun setInterfaceEnabled(interfaceId: String, pluginId: String, enabled: Boolean) {
        interfacePreferenceConfig?.setEnabled(interfaceId, pluginId, enabled)
        emitInterfacesChanged(interfaceId)
    }

    private fun emitInterfacesChanged(interfaceId: String) {
        // Built, not concatenated: `interfaceId` arrives in `system.interface.setOrder`/`setEnabled`
        // params from any client holding a token, and a value containing a quote would otherwise
        // break the frame for every subscriber.
        pendingInit?.second?.emit(
            EVENT_INTERFACES_CHANGED,
            buildJsonObject { put("interfaceId", interfaceId) }.toString(),
            sourcePluginId = "system"
        )
    }

    /**
     * Executes an interface method. When [providerPluginId] is null the default provider is used.
     * Fails if the interface is not registered, the method is not part of the contract, or no
     * (matching, available) provider exists.
     */
    suspend fun executeInterface(
        interfaceId: String,
        providerPluginId: String?,
        method: String,
        params: String,
        callerHasExperimental: Boolean = false
    ): CommandResult {
        val contract = registeredInterfaces[interfaceId]
            ?: return CommandResult.notFound("Interface not registered: $interfaceId")
        if (contract.methods.none { it.name == method }) {
            return CommandResult.unsupportedMethod(method)
        }
        // Needed before the provider is chosen, so a feature-gated call can pick one that has it.
        val gatedFeature = contract.features.firstOrNull { method in it.methods }?.key
        val config = interfacePreferenceConfig
        val candidates = registeredProviderEntries(interfaceId, config, callerHasExperimental).map { it.candidate }
        // A pinned provider is never silently rerouted. An experimental provider the user has not
        // enabled is not part of the interface, so naming it explicitly is as unavailable as naming a
        // plugin that never bound to it. Without a pin, a feature-gated method resolves to the first
        // provider that actually advertises the feature, not blindly to the default: otherwise
        // `light.multiFlash` without a selector fails on a device whose default is `sunmi.tms.led`
        // (no multiFlash) even though the enabled `sunmi.statuslight` right behind it supports exactly that.
        val resolution = ProviderResolver.resolve(
            candidates, config?.getOrder(interfaceId) ?: emptyList(), providerPluginId, gatedFeature
        )
        val chosen = when (resolution) {
            is ProviderResolution.Resolved -> resolution.provider
            is ProviderResolution.Unavailable -> return CommandResult.unavailable(
                if (providerPluginId != null) "Provider '$providerPluginId' does not provide interface '$interfaceId'"
                else "No provider available for interface: $interfaceId"
            )
        }
        // Plugin and its sourceId are captured under one lock: they name the implementation that serves
        // this call even if the slot switches while it runs.
        val (plugin, servedBy) = synchronized(availabilityLock) {
            val p = plugins[chosen.pluginId]
            if (p == null) null else p to activeSource[chosen.pluginId]
        } ?: return CommandResult.unavailable("No provider available for interface: $interfaceId")
        // Method-level feature gate: if the method is gated by an interface feature (feature.methods),
        // the resolved provider must advertise it. Parameter-level features (features with no `methods`,
        // e.g. a "timeout" option) are NOT enforced here — the core forwards params opaquely, so the
        // provider validates its own parameters.
        val requiredFeature = gatedFeature
        if (requiredFeature != null) {
            val providerFeatures = interfaceBindings[chosen.pluginId]
                ?.firstOrNull { it.interfaceId == interfaceId }?.features ?: emptyList()
            if (requiredFeature !in providerFeatures) {
                return CommandResult.unavailable(
                    "Provider '${chosen.pluginId}' does not support feature '$requiredFeature' required by '$method'"
                )
            }
        }
        // Report which provider actually handled the call (resolved default, or the pinned one),
        // exposed in the response header so clients don't have to rely on the plugin echoing it.
        val result = runPlugin(plugin, method, params)
        return if (result is CommandResult.Success) result.copy(provider = chosen.pluginId).withSourceId(servedBy) else result
    }

    fun allCapabilities(): List<String> {
        return capabilityToPlugin.keys().toList()
    }

    /**
     * Descriptors of the plugins in effect, as callers should see them: `definesInterfaces` keeps only
     * the contracts each plugin holds ([heldInterfaces]). A definer whose contract was refused would
     * otherwise advertise, in `system.describe`, an interface it does not define — for an external
     * plugin trying to redefine a built-in one, exactly the claim the registry rejected.
     * [getAllDescriptors] stays raw, for the Dashboard to show what was claimed and ignored.
     */
    fun getSupportedDescriptors(): List<PluginDescriptor> {
        return plugins.filterKeys { isAvailable(it) }.map { (id, plugin) ->
            val desc = plugin.getDescriptor()
            if (desc.definesInterfaces.isEmpty()) return@map desc
            val held = heldInterfaces(id)
            if (desc.definesInterfaces.all { it.interfaceId in held }) desc
            else desc.copy(definesInterfaces = desc.definesInterfaces.filter { it.interfaceId in held })
        }
    }

    /**
     * A plugin whose descriptor cannot be read is left out: for an external plugin that is a binder call, and
     * the process may die before its disconnect is handled (`DeadObjectException`). One of them must not take
     * down the caller, which polls this. Its id is not logged for the same reason.
     */
    fun getAllDescriptors(): List<PluginDescriptor> {
        val active = plugins.values.mapNotNull { plugin ->
            try {
                plugin.getDescriptor()
            } catch (e: Exception) {
                Log.w(TAG, "getDescriptor() failed, plugin left out: ${e.message}")
                null
            }
        }
        return active + listedUnsupportedRecords().mapNotNull { it.descriptor }
    }

    /**
     * The unsupported candidates that are listed: one per plugin id, and only while nothing is active
     * under it — an unsupported copy never shadows or relabels a working one. Empty-API candidates are
     * not listed at all. Computed from the candidate set, so it does not depend on arrival order.
     */
    private fun listedUnsupportedRecords(): List<CandidateRecord> =
        slots.keys.sorted().mapNotNull { listedUnsupportedRecord(it) }

    private fun listedUnsupportedRecord(pluginId: String): CandidateRecord? {
        if (activeSource.containsKey(pluginId)) return null
        return slots[pluginId]?.values
            ?.filter { it.meta.state == CandidateState.UNSUPPORTED && !it.emptyApi }
            ?.minWithOrNull { a, b -> ImplementationSelector.comparator(null).compare(a.meta, b.meta) }
    }

    fun getUnsupportedPluginIds(): Set<String> {
        return listedUnsupportedRecords().map { it.pluginId }.toSet()
    }

    /** Registered plugins that are currently unavailable (loaded, but hardware/service absent right now). */
    fun getUnavailablePluginIds(): Set<String> {
        return plugins.keys.filter { available[it] == false }.toSet()
    }

    fun getExperimentalPluginIds(): Set<String> {
        val active = plugins.entries.filter { it.value.getDescriptor().experimental }.map { it.key }
        val listed = listedUnsupportedRecords().filter { it.descriptor?.experimental == true }.map { it.pluginId }
        return (active + listed).toSet()
    }

    @Synchronized
    fun disconnectAll(context: Context) {
        packageReceiver?.let { (ctx, receiver) ->
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) { }
        }
        packageReceiver = null
        handovers.values.forEach {
            mainHandler.removeCallbacks(it.deadline)
            if (it.from.meta.state == CandidateState.REMOVED) releaseBinding(it.from)
        }
        handovers.clear() // a late answer or deadline finds no hand-over and does nothing
        externalRecords.values.forEach { it.binding?.unbind(); it.binding = null }
        externalRecords.clear()
        bundleStates.clear()
        // Atomically detach ownership before calling plugin code. A late availability callback
        // therefore cannot observe a still-live owner while dispose is in progress; dispose itself
        // is intentionally outside this lock.
        val toDispose: List<Pair<String, HalPlugin>>
        synchronized(availabilityLock) {
            toDispose = plugins.entries.map { it.key to it.value } +
                slots.values.flatMap { it.values }.filter { it.reserved }.mapNotNull { r -> r.plugin?.let { r.pluginId to it } }
            activeInitialization.clear()
            noticesByPlugin.clear()
            failedInitialization.clear()
            plugins.clear()
            activeSource.clear()
            capabilityToPlugin.clear()
            available.clear()
        }
        toDispose.forEach { (id, plugin) -> safeDispose(plugin, id) }
        slots.clear()
        announcedState.clear()
        announcedBuild.clear()
        pluginInfo.clear()
        registeredInterfaces.clear()
        interfaceProviders.clear()
        interfaceBindings.clear()
        interfaceDefinitionsByPlugin.clear()
        interfaceDefinerOwner.clear()
        builtInDefinedInterfaces.clear()
        keyboardRulesByPlugin.clear()
        publishKeyboardRules()
        discoveryContext = null
        pendingInit = null
    }

    /**
     * [pluginId] comes from the caller rather than from [plugin]: for an [AidlPluginAdapter] every
     * member is a binder call, and when the remote side is already gone, reading the id for the log
     * line would throw a second `DeadObjectException` out of the handler.
     */
    private fun safeDispose(plugin: HalPlugin, pluginId: String): Boolean = try {
        plugin.dispose()
        true
    } catch (e: Exception) {
        Log.w(TAG, "dispose() failed for $pluginId: ${e.message}")
        false
    }
}
