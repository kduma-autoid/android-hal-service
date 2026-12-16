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
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginNotice
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.service.config.ExperimentalConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

/**
 * Registry of all hardware plugins (built-in and external). Manages plugin lifecycle:
 * registration, external discovery via PackageManager, initialization with PluginContext,
 * and command routing. Thread-safe via ConcurrentHashMap for concurrent access from transports.
 *
 * Conflict resolution: external plugins override built-in ones; when both are the same
 * source type, the higher [HalPlugin.version] wins. Displaced built-in plugins are
 * restored automatically when an external plugin disconnects.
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
    }

    enum class PluginSource { BUILT_IN, EXTERNAL }

    data class PluginInfo(
        val source: PluginSource,
        val packageName: String? = null
    )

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

    private val plugins = ConcurrentHashMap<String, HalPlugin>()
    private val unsupportedPlugins = ConcurrentHashMap<String, HalPlugin>()
    private val capabilityToPlugin = ConcurrentHashMap<String, HalPlugin>()
    /** Bound plugin services of other apps, by component; main thread only. */
    private val externalBindings = ConcurrentHashMap<ComponentName, ExternalBinding>()
    private var packageReceiver: Pair<Context, BroadcastReceiver>? = null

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

    private val pluginInfo = ConcurrentHashMap<String, PluginInfo>()
    private val displacedPlugins = ConcurrentHashMap<String, Pair<HalPlugin, PluginInfo>>()
    private var pendingInit: Pair<Context, EventBus>? = null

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
    private val availabilityLock = Any()

    fun getPluginInfo(pluginId: String): PluginInfo? = pluginInfo[pluginId]

    /** The registered plugin instance (in-process or AIDL adapter), e.g. to read its settings. */
    fun getPlugin(pluginId: String): HalPlugin? = plugins[pluginId]

    /**
     * A plugin that offers nothing at all has no reason to be registered. That is what a `stable`
     * build leaves behind for a plugin which is experimental as a whole: `stripExperimental()` empties
     * its descriptor, but the class itself is still on the classpath and still registers. Listing it
     * shows a plugin with an empty API in the Dashboard and in describe, so treat it as absent from
     * this build instead.
     *
     * Interface work does not go through `groups`, so it must be checked separately: a definer's
     * entire contribution is [PluginDescriptor.definesInterfaces], and a provider implements the
     * contract's methods without redeclaring their descriptors, leaving only
     * [PluginDescriptor.interfaces]. Both legitimately have empty groups — judging them by
     * methods/events alone would unregister every definer and every pure provider, which silently
     * takes the whole interface layer down.
     */
    private fun hasEmptyApi(plugin: HalPlugin): Boolean {
        val descriptor = try {
            plugin.getDescriptor()
        } catch (e: Exception) {
            Log.w(TAG, "getDescriptor() failed for ${plugin.pluginId}: ${e.message}")
            return false
        }
        if (descriptor.definesInterfaces.isNotEmpty() || descriptor.interfaces.isNotEmpty()) return false
        return descriptor.allMethods.isEmpty() && descriptor.allEvents.isEmpty()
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
        if (hasEmptyApi(plugin)) {
            Log.i(TAG, "Plugin has no methods or events in this build, skipping: ${plugin.pluginId}")
            return
        }
        if (plugin.isSupported()) {
            if (tryRegister(plugin, PluginInfo(PluginSource.BUILT_IN))) {
                Log.i(TAG, "Registered built-in plugin: ${plugin.pluginId} v${plugin.version}")
            }
        } else {
            // Same rule as for an unsupported external plugin: only listed, so it must not relabel a
            // plugin already known under this id, or leave a second entry for it in the unsupported list.
            val id = plugin.pluginId
            if (plugins.containsKey(id) || unsupportedPlugins.containsKey(id)) {
                Log.i(TAG, "Plugin not supported on this device, id already taken — ignored: $id")
                return
            }
            unsupportedPlugins[id] = plugin
            pluginInfo[id] = PluginInfo(PluginSource.BUILT_IN)
            Log.i(TAG, "Plugin not supported on this device: $id")
        }
    }

    private fun tryRegister(plugin: HalPlugin, info: PluginInfo): Boolean {
        val id = plugin.pluginId
        val existing = synchronized(availabilityLock) { plugins[id] }

        if (existing != null) {
            val existingInfo = pluginInfo[id]!!
            val shouldReplace = when {
                info.source == PluginSource.EXTERNAL && existingInfo.source == PluginSource.BUILT_IN -> true
                info.source == PluginSource.BUILT_IN && existingInfo.source == PluginSource.EXTERNAL -> false
                plugin.version > existing.version -> true
                plugin.version < existing.version -> false
                else -> false
            }

            if (!shouldReplace) {
                if (info.source == PluginSource.BUILT_IN && existingInfo.source == PluginSource.EXTERNAL) {
                    reserveBuiltIn(id, plugin, info)
                } else {
                    Log.i(TAG, "Plugin $id v${plugin.version} (${info.source}) skipped — existing v${existing.version} (${existingInfo.source}) has priority")
                }
                return false
            }

            // The old object may still have an event/USB callback in flight even when the new
            // object has the same plugin id. Invalidate its context before any ownership maps move.
            invalidateInitialization(id, existing)
            noticesByPlugin.remove(id)
            if (existingInfo.source == PluginSource.BUILT_IN) {
                // Only an external plugin displaces a built-in into reserve: the built-in waits for it
                // to disconnect. One superseded by a newer built-in has nothing to wait for; kept in
                // reserve it would still lend its contracts to interfaces nobody defines any more.
                if (info.source == PluginSource.EXTERNAL) displacedPlugins[id] = existing to existingInfo
            }
            // Release any displaced instance, including an external adapter replaced by a newer
            // external instance. AidlPluginAdapter.dispose unregisters its remote event callback.
            // This call is outside availabilityLock; stale contexts were invalidated above.
            safeDispose(existing, id)
            existing.getCapabilities().forEach { capabilityToPlugin.remove(it, existing) }
            unindexInterfaces(id)
            unindexKeyboardRules(id)
            Log.i(TAG, "Plugin $id: replacing v${existing.version} (${existingInfo.source}) with v${plugin.version} (${info.source})")
        }

        // Ownership and the active-context token are observed together by availability callbacks.
        // Do not hold this lock while calling plugin code: capability/descriptor calls above/below
        // may be Binder calls and can synchronously re-enter the registry.
        synchronized(availabilityLock) {
            plugins[id] = plugin
            available[id] = true
        }
        pluginInfo[id] = info
        plugin.getCapabilities().forEach { capabilityToPlugin[it] = plugin }
        indexInterfaces(plugin)
        indexKeyboardRules(plugin)
        return true
    }

    /**
     * A built-in arriving after an external plugin already took its pluginId. It is put where it would
     * be had it registered first and been displaced: in reserve, restored when the external one
     * disconnects. Built-ins normally register before external discovery, but nothing in the registry
     * guarantees that order, so the outcome must not depend on it.
     *
     * That includes its contracts. Waiting does not make them any less a built-in's: its interfaces
     * are closed to external redefinition from now on, and it takes over those an external definer
     * holds — which is what the external plugin under its id would have been refused had the built-in
     * come first. The plugin itself is not initialized here, since it never ran; [unregisterExternal]
     * initializes it on restore.
     *
     * Only one built-in waits per slot. A second one with the same pluginId is dropped: replacing the
     * waiting one would mean unwinding contracts it already took over, and built-in ids are unique by
     * construction.
     */
    private fun reserveBuiltIn(id: String, plugin: HalPlugin, info: PluginInfo) {
        val waiting = displacedPlugins[id]
        if (waiting != null) {
            Log.i(TAG, "Plugin $id v${plugin.version} (BUILT_IN) skipped — built-in v${waiting.first.version} already waits for this id")
            return
        }
        displacedPlugins[id] = plugin to info
        val contracts = try {
            plugin.getDescriptor().definesInterfaces
        } catch (e: Exception) {
            Log.w(TAG, "getDescriptor() failed for reserved built-in $id: ${e.message}")
            emptyList()
        }
        contracts.forEach { contract ->
            val interfaceId = contract.interfaceId
            val owner = interfaceDefinerOwner[interfaceId]
            // pluginInfo[id] belongs to the external plugin holding the slot, so name the source.
            val takesOver = mayDefineContract(id, interfaceId, owner, PluginSource.BUILT_IN)
            builtInDefinedInterfaces.add(interfaceId)
            if (takesOver) {
                registeredInterfaces[interfaceId] = contract
                interfaceDefinerOwner[interfaceId] = id
            }
        }
        Log.i(TAG, "Built-in plugin $id v${plugin.version} waits in reserve behind the external plugin holding its id")
    }

    /** Indexes a plugin's defined interfaces (definer) and provided interfaces (bindings). */
    private fun indexInterfaces(plugin: HalPlugin) {
        val descriptor = plugin.getDescriptor()
        if (descriptor.definesInterfaces.isNotEmpty()) {
            descriptor.definesInterfaces.forEach { contract ->
                val id = contract.interfaceId
                val owner = interfaceDefinerOwner[id]
                // Decided before this plugin marks the interface as built-in-defined: the mark closes
                // it to everyone but its holder, and would otherwise shut out a built-in taking it
                // over from an external definer — the one takeover the rules allow.
                val mayDefine = mayDefineContract(plugin.pluginId, id, owner)
                if (pluginInfo[plugin.pluginId]?.source == PluginSource.BUILT_IN) {
                    builtInDefinedInterfaces.add(id)
                }
                if (mayDefine) {
                    registeredInterfaces[id] = contract
                    interfaceDefinerOwner[id] = plugin.pluginId
                } else {
                    Log.w(TAG, "Interface '$id' is already defined by $owner; contract from ${plugin.pluginId} ignored")
                }
            }
            // Recorded even for contracts that lost, so unindexing knows what this plugin claimed and
            // can hand an interface over to it if the current owner goes away.
            interfaceDefinitionsByPlugin[plugin.pluginId] = descriptor.definesInterfaces.map { it.interfaceId }
        }
        if (descriptor.interfaces.isNotEmpty()) {
            interfaceBindings[plugin.pluginId] = descriptor.interfaces
            descriptor.interfaces.forEach { binding ->
                interfaceProviders.getOrPut(binding.interfaceId) { CopyOnWriteArraySet() }.add(plugin.pluginId)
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
     *    external plugin shares that key with the built-in it displaced: when the external one is
     *    unindexed, the holder is not leaving. The same step keeps the contract when the built-in itself
     *    is being displaced, since [tryRegister] reserves it first. Without it the displaced definer
     *    either took the interface down (every call `not_found`) or lost it to a live definer that had
     *    come second.
     * 2. Another live definer, built-in first. External ones are out once a built-in defined it.
     * 3. A built-in waiting under another id.
     */
    private fun contractHolderAfter(leavingId: String, interfaceId: String): Pair<String, InterfaceContract>? {
        definedContract(leavingId, displacedPlugins[leavingId]?.first, interfaceId)?.let { return leavingId to it }
        interfaceDefinitionsByPlugin.entries
            .filter { interfaceId in it.value }
            .map { it.key }
            .filter { mayDefineContract(it, interfaceId, null) }
            .minByOrNull { if (pluginInfo[it]?.source == PluginSource.BUILT_IN) 0 else 1 }
            ?.let { sid -> definedContract(sid, plugins[sid], interfaceId)?.let { return sid to it } }
        return displacedPlugins.entries.firstNotNullOfOrNull { (rid, reserved) ->
            definedContract(rid, reserved.first, interfaceId)?.let { rid to it }
        }
    }

    /**
     * A contract carries the interface's method signatures and their `requiredPermission`, so a later
     * definer replacing one silently re-specifies the API — and an external plugin's descriptor
     * arrives over binder, from any app holding the HARDWARE_PLUGIN action. Only a built-in may take
     * over from an external definer; otherwise the first definer keeps the interface. This is
     * deliberately the opposite of [tryRegister]'s rule for plugins, where external wins: there a
     * replacement swaps an implementation, here it would swap the contract everyone is held to.
     */
    private fun mayDefineContract(
        candidateId: String,
        interfaceId: String,
        owner: String?,
        candidateSource: PluginSource? = pluginInfo[candidateId]?.source
    ): Boolean {
        val builtInDefined = interfaceId in builtInDefinedInterfaces
        // An interface a built-in defines is never redefined from outside — not even by a plugin that
        // took the built-in's own pluginId. `tryRegister` unindexes the displaced definer before
        // indexing the replacement, so at that moment the owner map alone would look free.
        if (candidateSource == PluginSource.EXTERNAL && builtInDefined) return false
        if (owner == null || owner == candidateId) return true
        // Once a built-in defined it, whoever owns it is a built-in: a built-in marking an interface
        // always takes it from an external owner, and when a built-in owner goes, the contract only
        // passes to another built-in (external ones are refused above). That owner may be waiting in
        // reserve under an id an external plugin holds, so pluginInfo[owner] would read EXTERNAL and
        // the check below would hand the contract to a second built-in. The first one keeps it.
        if (builtInDefined) return false
        return candidateSource == PluginSource.BUILT_IN && pluginInfo[owner]?.source == PluginSource.EXTERNAL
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
    private fun indexKeyboardRules(plugin: HalPlugin) {
        val rules = try {
            plugin.getKeyboardFilterRules().toSet()
        } catch (e: Exception) {
            Log.w(TAG, "getKeyboardFilterRules() failed for ${plugin.pluginId}: ${e.message}")
            emptySet()
        }
        if (rules.isEmpty()) {
            unindexKeyboardRules(plugin.pluginId)
            return
        }
        keyboardRulesByPlugin[plugin.pluginId] = rules
        publishKeyboardRules()
        Log.i(TAG, "Plugin ${plugin.pluginId} keyboard filter rules: ${rules.joinToString()}")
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
            if (!isContextCurrent(pluginId, ownerPlugin, initializeGeneration)) return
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
                    isContextCurrent(pluginId, ownerPlugin, initializeGeneration)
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
     * ([CHANGE_AVAILABILITY]), or an external plugin bound ([CHANGE_CONNECTED]) or went away
     * ([CHANGE_DISCONNECTED]), which also covers a built-in it displaced or that came back.
     * Nothing is sent before [initializeAll]: startup registration has no clients to tell.
     */
    private fun emitPluginsChanged(pluginId: String, available: Boolean, change: String) {
        pendingInit?.second?.emit(
            EVENT_PLUGINS_CHANGED,
            buildJsonObject {
                put("pluginId", pluginId)
                put("available", available)
                put("change", change)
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

    private fun invalidateInitialization(pluginId: String, plugin: HalPlugin) {
        synchronized(availabilityLock) {
            invalidateInitializationLocked(pluginId, plugin)
        }
    }

    private fun invalidateInitializationLocked(pluginId: String, plugin: HalPlugin) {
        val token = activeInitialization[pluginId]
        if (token?.plugin === plugin) activeInitialization.remove(pluginId, token)
    }

    private fun isAvailable(pluginId: String): Boolean = available[pluginId] ?: true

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
     * and binds the ones not bound yet. With [packageName] only that app is looked at — what
     * [watchPackages] does when an app is installed, updated, enabled or disabled while the service
     * runs. Services that no longer resolve (app removed or disabled, component turned off) are
     * released, which unregisters their plugin and restores a built-in it displaced.
     *
     * A service that bound but was not kept (lost its pluginId, empty API) is not bound again until
     * its own app changes: an update may fix it, and nothing else would.
     */
    fun discoverExternal(context: Context, packageName: String? = null) {
        val intent = Intent(ACTION_HARDWARE_PLUGIN).apply { packageName?.let { setPackage(it) } }
        val pm = context.packageManager
        val declared = pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        val found = declared
            .mapNotNull { info ->
                val pluginId = info.serviceInfo.metaData?.getString("plugin.id") ?: return@mapNotNull null
                ComponentName(info.serviceInfo.packageName, info.serviceInfo.name) to pluginId
            }
            .toMap()
        // Record what was seen, including services that declare the intent but no plugin.id.
        val seen = HashSet<ComponentName>()
        for (info in declared) {
            val component = ComponentName(info.serviceInfo.packageName, info.serviceInfo.name)
            seen += component
            bundleStates.discovered(component, found[component], appLabelOf(pm, info.serviceInfo), versionNameOf(pm, component.packageName))
        }
        bundleStates.retainOnly(packageName, seen)
        Log.i(TAG, "External plugin discovery${packageName?.let { " in $it" } ?: ""}: found ${found.size} services")

        externalBindings.values
            .filter { (packageName == null || it.component.packageName == packageName) && it.component !in found }
            .forEach {
                Log.i(TAG, "External plugin service gone: ${it.pluginId} from ${it.component.packageName}")
                it.release()
            }

        for ((component, pluginId) in found) {
            if (externalBindings.containsKey(component)) continue
            val binding = ExternalBinding(context, component, pluginId)
            externalBindings[component] = binding
            bundleStates.connecting(component)
            var denied: String? = null
            val bound = try {
                context.bindService(
                    Intent(ACTION_HARDWARE_PLUGIN).setComponent(component),
                    binding,
                    Context.BIND_AUTO_CREATE
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Not allowed to bind $pluginId from ${component.packageName}: ${e.message}")
                denied = e.message
                false
            }
            if (!bound) {
                if (denied != null) bundleStates.failed(component, BundleErrorKind.BindDenied, denied)
                else bundleStates.failed(component, BundleErrorKind.BindRefused)
                binding.release()
            }
        }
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
                    Intent.ACTION_PACKAGE_REPLACED ->
                        // The old process is gone; its bindings may not have reported it yet. Start over.
                        externalBindings.values.filter { it.component.packageName == pkg }.forEach { it.release() }
                }
                discoverExternal(context, pkg)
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

    /** One bound plugin service of another app. Callbacks run on the main thread. */
    private inner class ExternalBinding(
        private val context: Context,
        val component: ComponentName,
        val pluginId: String
    ) : ServiceConnection {
        /** What this binding handed to the registry; the only handle left once the remote side is gone. */
        private var adapter: HalPlugin? = null

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (externalBindings[component] !== this) return // released while the bind was pending
            val plugin = AidlPluginAdapter(IHardwarePlugin.Stub.asInterface(service))
            if (registerExternal(plugin, name.packageName)) {
                adapter = plugin
                bundleStates.connected(component)
                return
            }
            bundleStates.failed(component, BundleErrorKind.NotKept)
            // Nothing of it is in use: it lost its pluginId to another plugin, or its build left it no
            // API. BIND_AUTO_CREATE would keep the other app's service alive for as long as this one
            // runs, so let it go.
            release()
            Log.i(TAG, "Released unused external plugin service: $pluginId from ${name.packageName}")
        }

        /** The process died; the binding stays and Android reconnects when it restarts it. */
        override fun onServiceDisconnected(name: ComponentName) {
            Log.w(TAG, "Disconnected external plugin service: $pluginId from ${name.packageName}")
            bundleStates.disconnected(component)
            dropAdapter()
        }

        /**
         * The binding will never reconnect by itself: the app was updated, disabled or force-stopped.
         * Bind again if its service still resolves.
         */
        override fun onBindingDied(name: ComponentName) {
            Log.w(TAG, "Binding died for external plugin service: $pluginId from ${name.packageName}")
            bundleStates.failed(component, BundleErrorKind.BindingDied)
            release()
            discoverExternal(context, component.packageName)
        }

        override fun onNullBinding(name: ComponentName) {
            Log.w(TAG, "External plugin service returned no binder: $pluginId from ${name.packageName}")
            bundleStates.failed(component, BundleErrorKind.NullBinding)
            release()
        }

        private fun dropAdapter() {
            adapter?.let { unregisterExternal(it) }
            adapter = null
        }

        /** Unregisters its plugin (restoring a displaced built-in) and unbinds. */
        fun release() {
            externalBindings.remove(component, this)
            dropAdapter()
            unbind()
        }

        /** Unbinds without touching the registry — for [disconnectAll], which clears it wholesale. */
        fun unbind() {
            try {
                context.unbindService(this)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "unbindService failed for $pluginId: ${e.message}")
            }
        }
    }

    /**
     * Registers a plugin served by another app — the whole of [discoverExternal]'s
     * `onServiceConnected`, kept out of the anonymous connection so the displacement and
     * contract-ownership rules can be exercised without binding a real service.
     *
     * @return true when the registry holds on to [plugin] — registered, or listed as unsupported,
     *   whose descriptor is still read over binder — so its binding must stay. False when nothing of
     *   it is in use (lost its pluginId, empty API, unsupported under an id already taken), and the
     *   caller should release the binding.
     */
    @Synchronized
    internal fun registerExternal(plugin: HalPlugin, packageName: String): Boolean {
        val pluginId = plugin.pluginId
        if (hasEmptyApi(plugin)) {
            // Same as a built-in: the other app's `stable` build emptied this plugin out.
            Log.i(TAG, "External plugin has no methods or events, skipping: $pluginId from $packageName")
            return false
        }
        val extInfo = PluginInfo(PluginSource.EXTERNAL, packageName)
        if (!plugin.isSupported()) {
            // Only listed, never routed, so it must not shadow anything already known under this id:
            // writing its info over a registered built-in's relabelled that built-in as external, and
            // the disconnect then deleted the built-in's info outright.
            if (plugins.containsKey(pluginId) || unsupportedPlugins.containsKey(pluginId)) {
                Log.i(TAG, "External plugin not supported on this device, id already taken — ignored: $pluginId from $packageName")
                return false
            }
            unsupportedPlugins[pluginId] = plugin
            pluginInfo[pluginId] = extInfo
            Log.i(TAG, "External plugin not supported on this device: $pluginId from $packageName")
            emitPluginsChanged(pluginId, available = false, CHANGE_CONNECTED)
            return true
        }
        if (!tryRegister(plugin, extInfo)) return false
        Log.i(TAG, "Connected external plugin: $pluginId v${plugin.version} from $packageName")
        pendingInit?.let { (appContext, eventBus) ->
            initializePlugin(plugin, eventBus, appContext)
        }
        emitPluginsChanged(pluginId, available = true, CHANGE_CONNECTED)
        return true
    }

    /**
     * Drops an external plugin that went away — [discoverExternal]'s `onServiceDisconnected` — and
     * restores the built-in it displaced, if any.
     *
     * The plugin is identified by instance, not by id. Two apps may serve the same pluginId, and the
     * one that lost [tryRegister] must not take the winner down when it disconnects. It also means
     * nothing here calls into [plugin]: this runs once the remote process is gone, when every member
     * of an [AidlPluginAdapter] is a binder call that throws `DeadObjectException`.
     */
    @Synchronized
    internal fun unregisterExternal(plugin: HalPlugin) {
        val unsupportedId = unsupportedPlugins.entries.firstOrNull { it.value === plugin }?.key
        if (unsupportedId != null) {
            unsupportedPlugins.remove(unsupportedId, plugin)
            // registerExternal wrote this info only because nothing else held the id; something
            // registered under it since then owns the info now.
            if (!plugins.containsKey(unsupportedId)) pluginInfo.remove(unsupportedId)
            Log.i(TAG, "Removed unsupported external plugin: $unsupportedId")
            emitPluginsChanged(unsupportedId, available = plugins.containsKey(unsupportedId), CHANGE_DISCONNECTED)
            return
        }

        var pluginId: String? = null
        var removed = false
        synchronized(availabilityLock) {
            val candidate = plugins.entries.firstOrNull { it.value === plugin }?.key
            if (candidate != null && plugins.remove(candidate, plugin)) {
                pluginId = candidate
                removed = true
                available.remove(candidate)
                invalidateInitializationLocked(candidate, plugin)
                noticesByPlugin.remove(candidate)
                capabilityToPlugin.values.removeAll { it === plugin }
            }
        }
        val id = pluginId
        if (!removed || id == null) {
            // Never registered (lost tryRegister, or had an empty API): nothing of it to remove.
            return
        }
        pluginInfo.remove(id)
        unindexInterfaces(id)
        unindexKeyboardRules(id)
        safeDispose(plugin, id)
        Log.i(TAG, "Removed external plugin: $id")

        val (builtInPlugin, builtInInfo) = displacedPlugins.remove(id) ?: run {
            emitPluginsChanged(id, available = false, CHANGE_DISCONNECTED)
            return
        }
        // The slot is empty now, so this is a plain registration, not a replacement.
        tryRegister(builtInPlugin, builtInInfo)
        // Re-initialize so the restored built-in re-acquires resources released on displacement.
        pendingInit?.let { (appContext, eventBus) ->
            initializePlugin(builtInPlugin, eventBus, appContext)
        }
        Log.i(TAG, "Restored built-in plugin: $id v${builtInPlugin.version}")
        emitPluginsChanged(id, available = isAvailable(id), CHANGE_DISCONNECTED)
    }

    fun initializeAll(appContext: Context, eventBus: EventBus) {
        pendingInit = appContext to eventBus
        for ((_, plugin) in plugins) {
            initializePlugin(plugin, eventBus, appContext)
        }
        Log.i(TAG, "Initialized ${plugins.size} plugins")
    }

    private fun initializePlugin(plugin: HalPlugin, eventBus: EventBus, appContext: Context) {
        val pluginId = plugin.pluginId
        val generation: Long
        synchronized(availabilityLock) {
            if (plugins[pluginId] !== plugin) return
            generation = nextInitializationGeneration.incrementAndGet()
            activeInitialization[pluginId] = InitializationToken(plugin, generation)
            // Notices belong to one initialize; the new one publishes its own (possibly from initialize itself).
            noticesByPlugin.remove(pluginId)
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
                if (isContextCurrent(pluginId, plugin, generation)) {
                    eventBus.emit(eventName, jsonData, pluginId)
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

    suspend fun executeOnPlugin(method: String, params: String): CommandResult {
        val plugin = findForMethod(method)
            ?: return CommandResult.notFound("No plugin handles method: $method")
        // The descriptor is the single source of truth for what is invocable. Methods absent from a
        // plugin's (possibly stability-filtered) descriptor — e.g. experimental methods stripped in a
        // `stable` plugin build — are not callable, even by name.
        if (plugin.getDescriptor().allMethods.none { it.name == method }) {
            return CommandResult.unsupportedMethod(method)
        }
        return plugin.execute(method, params)
    }

    fun getMethodDescriptor(method: String): MethodDescriptor? {
        // Interface methods are owned by the registered contract, not by any provider descriptor.
        for (contract in registeredInterfaces.values) {
            contract.methods.find { it.name == method }?.let { return it }
        }
        val plugin = findForMethod(method) ?: return null
        return plugin.getDescriptor().allMethods.find { it.name == method }
    }

    // ---- Interface layer ---------------------------------------------------------------------

    /** All currently registered interface contracts. */
    fun getRegisteredInterfaces(): List<InterfaceContract> = registeredInterfaces.values.toList()

    /** The plugin that registered [interfaceId] — the settings key gating an experimental interface. */
    fun definerForInterface(interfaceId: String): String? = interfaceDefinerOwner[interfaceId]

    /**
     * The interfaces whose registered contract the plugin registered as [pluginId] actually holds —
     * as opposed to [PluginDescriptor.definesInterfaces], which is what it claims. A definer whose
     * contract was refused (another definer came first, or it is external and the interface is a
     * built-in's) claims the interface and holds nothing.
     *
     * Under an id an external plugin took from a built-in, the owner map names that id for both of
     * them. A built-in-defined interface is then held by the built-in waiting in reserve — never by
     * the external plugin in the slot — so it is not counted for the live plugin.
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
     * Providers of [interfaceId], available ones only, preferred first (priority desc, then external
     * over built-in, then version desc). The first is marked [ProviderRef.isDefault].
     *
     * Experimental provider plugins are omitted unless the user enabled them in settings or
     * [callerHasExperimental] is set, so an experimental backend never becomes the silent default.
     * The default is conservative: callers serving a token pass the caller's access explicitly.
     */
    fun getInterfaceProviders(interfaceId: String, callerHasExperimental: Boolean = false): List<ProviderRef> {
        val ids = interfaceProviders[interfaceId] ?: return emptyList()
        val config = interfacePreferenceConfig
        val order = config?.getOrder(interfaceId) ?: emptyList()
        val refs = ids.mapNotNull { id ->
            if (!plugins.containsKey(id) || !isAvailable(id)) return@mapNotNull null
            if (config?.isEnabled(interfaceId, id) == false) return@mapNotNull null
            if (!passesExperimentalGate(id, callerHasExperimental)) return@mapNotNull null
            val binding = interfaceBindings[id]?.firstOrNull { it.interfaceId == interfaceId } ?: return@mapNotNull null
            val plugin = plugins[id] ?: return@mapNotNull null
            ProviderRef(
                pluginId = id,
                source = pluginInfo[id]?.source,
                version = plugin.version,
                priority = binding.priority,
                features = binding.features,
                isDefault = false,
                available = true,
                experimental = isPluginExperimental(id)
            )
        }.sortedWith(providerComparator(order))
        return refs.mapIndexed { index, ref -> ref.copy(isDefault = index == 0) }
    }

    /**
     * ALL implementors of [interfaceId] for the Dashboard — including dynamically unavailable ones
     * and unsupported ones (which are not in the interface index, so they are scanned from
     * [unsupportedPlugins] descriptors). Sorted in effective order; [ProviderRef.isDefault] marks the
     * one routing would pick for a caller with this [callerHasExperimental] access (first available
     * and enabled that also clears the experimental gate). Carries
     * `available`/`supported`/`enabled`/`experimental` flags.
     */
    fun getAllInterfaceImplementors(interfaceId: String, callerHasExperimental: Boolean = false): List<ProviderRef> {
        val config = interfacePreferenceConfig
        val order = config?.getOrder(interfaceId) ?: emptyList()
        val result = LinkedHashMap<String, ProviderRef>()
        interfaceProviders[interfaceId]?.forEach { id ->
            val plugin = plugins[id] ?: return@forEach
            val binding = interfaceBindings[id]?.firstOrNull { it.interfaceId == interfaceId } ?: return@forEach
            result[id] = ProviderRef(
                pluginId = id,
                source = pluginInfo[id]?.source,
                version = plugin.version,
                priority = binding.priority,
                features = binding.features,
                isDefault = false,
                available = isAvailable(id),
                supported = true,
                enabled = config?.isEnabled(interfaceId, id) != false,
                experimental = isPluginExperimental(id)
            )
        }
        // Unsupported plugins are never indexed — scan their descriptors for a binding.
        unsupportedPlugins.values.forEach { plugin ->
            if (result.containsKey(plugin.pluginId)) return@forEach
            val binding = try {
                plugin.getDescriptor().interfaces.firstOrNull { it.interfaceId == interfaceId }
            } catch (_: Exception) {
                null
            } ?: return@forEach
            result[plugin.pluginId] = ProviderRef(
                pluginId = plugin.pluginId,
                source = pluginInfo[plugin.pluginId]?.source,
                version = plugin.version,
                priority = binding.priority,
                features = binding.features,
                isDefault = false,
                available = false,
                supported = false,
                enabled = config?.isEnabled(interfaceId, plugin.pluginId) != false,
                experimental = try { plugin.getDescriptor().experimental } catch (_: Exception) { false }
            )
        }
        val sorted = result.values.sortedWith(providerComparator(order))
        // `isDefault` must name the provider a call would actually reach, so it is computed with the
        // same experimental gate routing applies — otherwise an experimental provider sitting first
        // either takes the flag with it when the caller's listing filters it out, or is advertised as
        // the default for a call that would never go there.
        val defaultId = sorted.firstOrNull {
            it.available && it.enabled && passesExperimentalGate(it.pluginId, callerHasExperimental)
        }?.pluginId
        return sorted.map { it.copy(isDefault = it.pluginId == defaultId) }
    }

    /** User order first (by index), then priority desc, external over built-in, version desc. */
    private fun providerComparator(order: List<String>): Comparator<ProviderRef> {
        fun rank(id: String): Int = order.indexOf(id).let { if (it >= 0) it else Int.MAX_VALUE }
        return compareBy<ProviderRef> { rank(it.pluginId) }
            .thenByDescending { it.priority }
            .thenByDescending { it.source == PluginSource.EXTERNAL }
            .thenByDescending { it.version }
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
        val plugin = if (providerPluginId != null) {
            val bound = interfaceBindings[providerPluginId]?.any { it.interfaceId == interfaceId } == true
            val enabled = interfacePreferenceConfig?.isEnabled(interfaceId, providerPluginId) != false
            // An experimental provider the user has not enabled is not part of the interface, so
            // naming it explicitly is as unavailable as naming a plugin that never bound to it.
            val experimentalOk = passesExperimentalGate(providerPluginId, callerHasExperimental)
            val p = plugins[providerPluginId]
            if (p == null || !isAvailable(providerPluginId) || !bound || !enabled || !experimentalOk) {
                return CommandResult.unavailable("Provider '$providerPluginId' does not provide interface '$interfaceId'")
            }
            p
        } else {
            val candidates = getInterfaceProviders(interfaceId, callerHasExperimental)
            // A feature-gated method resolves to the first provider that actually advertises the
            // feature, not blindly to the default. Otherwise `light.multiFlash` without a selector
            // fails on a device whose default is `sunmi.tms.led` (no multiFlash) even though the
            // enabled `sunmi.statuslight` right behind it supports exactly that.
            val chosen = if (gatedFeature != null) {
                candidates.firstOrNull { gatedFeature in it.features } ?: candidates.firstOrNull()
            } else {
                candidates.firstOrNull()
            }
            val defaultId = chosen?.pluginId
                ?: return CommandResult.unavailable("No provider available for interface: $interfaceId")
            plugins[defaultId] ?: return CommandResult.unavailable("No provider available for interface: $interfaceId")
        }
        // Method-level feature gate: if the method is gated by an interface feature (feature.methods),
        // the resolved provider must advertise it. Parameter-level features (features with no `methods`,
        // e.g. a "timeout" option) are NOT enforced here — the core forwards params opaquely, so the
        // provider validates its own parameters.
        val requiredFeature = gatedFeature
        if (requiredFeature != null) {
            val providerFeatures = interfaceBindings[plugin.pluginId]
                ?.firstOrNull { it.interfaceId == interfaceId }?.features ?: emptyList()
            if (requiredFeature !in providerFeatures) {
                return CommandResult.unavailable(
                    "Provider '${plugin.pluginId}' does not support feature '$requiredFeature' required by '$method'"
                )
            }
        }
        // Report which provider actually handled the call (resolved default, or the pinned one),
        // exposed in the response header so clients don't have to rely on the plugin echoing it.
        val result = plugin.execute(method, params)
        return if (result is CommandResult.Success) result.copy(provider = plugin.pluginId) else result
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
        return (plugins.values + unsupportedPlugins.values).mapNotNull { plugin ->
            try {
                plugin.getDescriptor()
            } catch (e: Exception) {
                Log.w(TAG, "getDescriptor() failed, plugin left out: ${e.message}")
                null
            }
        }
    }

    fun getUnsupportedPluginIds(): Set<String> {
        return unsupportedPlugins.keys.toSet()
    }

    /** Registered plugins that are currently unavailable (loaded, but hardware/service absent right now). */
    fun getUnavailablePluginIds(): Set<String> {
        return plugins.keys.filter { available[it] == false }.toSet()
    }

    fun getExperimentalPluginIds(): Set<String> {
        return (plugins.values + unsupportedPlugins.values)
            .filter { it.getDescriptor().experimental }
            .map { it.pluginId }
            .toSet()
    }

    @Synchronized
    fun disconnectAll(context: Context) {
        packageReceiver?.let { (ctx, receiver) ->
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) { }
        }
        packageReceiver = null
        externalBindings.values.forEach { it.unbind() }
        externalBindings.clear()
        bundleStates.clear()
        // Atomically detach ownership before calling plugin code. A late availability callback
        // therefore cannot observe a still-live owner while dispose is in progress; dispose itself
        // is intentionally outside this lock.
        val toDispose: List<Pair<String, HalPlugin>>
        synchronized(availabilityLock) {
            toDispose = plugins.entries.map { it.key to it.value } +
                displacedPlugins.entries.map { it.key to it.value.first }
            activeInitialization.clear()
            noticesByPlugin.clear()
            plugins.clear()
            capabilityToPlugin.clear()
            available.clear()
        }
        toDispose.forEach { (id, plugin) -> safeDispose(plugin, id) }
        plugins.clear()
        pluginInfo.clear()
        displacedPlugins.clear()
        registeredInterfaces.clear()
        interfaceProviders.clear()
        interfaceBindings.clear()
        interfaceDefinitionsByPlugin.clear()
        interfaceDefinerOwner.clear()
        builtInDefinedInterfaces.clear()
        pendingInit = null
    }

    /**
     * [pluginId] comes from the caller rather than from [plugin]: for an [AidlPluginAdapter] every
     * member is a binder call, and when the remote side is already gone, reading the id for the log
     * line would throw a second `DeadObjectException` out of the handler.
     */
    private fun safeDispose(plugin: HalPlugin, pluginId: String) {
        try {
            plugin.dispose()
        } catch (e: Exception) {
            Log.w(TAG, "dispose() failed for $pluginId: ${e.message}")
        }
    }
}
