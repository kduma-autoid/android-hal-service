package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.HalErrors
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalInterfaceBinding
import dev.duma.android.hal.client.core.LocalPluginEntry
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.HandoverException
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.contract.asPluginResult
import dev.duma.android.hal.routing.EventPatterns
import dev.duma.android.hal.routing.MethodSelector
import dev.duma.android.hal.routing.ProviderCandidate
import dev.duma.android.hal.routing.ProviderResolution
import dev.duma.android.hal.routing.ProviderResolver
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Where lifecycle work runs; replaceable so tests can use another thread. */
internal interface MainThread {
    fun isCurrent(): Boolean
    fun post(r: Runnable)
    fun postDelayed(r: Runnable, delayMs: Long)
}

internal object AndroidMainThread : MainThread {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    override fun isCurrent(): Boolean = Looper.myLooper() === Looper.getMainLooper()
    override fun post(r: Runnable) {
        handler.post(r)
    }
    override fun postDelayed(r: Runnable, delayMs: Long) {
        handler.postDelayed(r, delayMs)
    }
}

/** A listener registered by a plugin through `PluginContext.onEvent`; valid for one initialize generation. */
internal class EventListener(val generation: Long, val pattern: String, val callback: (String, String) -> Unit)

/** Everything the host knows about one hosted plugin. Fields marked (lock) are guarded by the host's lock. */
internal class HostedEntry(
    val plugin: HalPlugin,
    val pluginId: String,
    val version: Int,
    val descriptor: PluginDescriptor,
    val descriptorJson: String,
    val exposure: PluginExposure,
    val supported: Boolean,
    val buildInfo: PluginBuildInfo?,
    val sourceId: String?,
) {
    /** 0 while not initialized, else the generation of the live initialize. Written under the lock. */
    @Volatile var activeGeneration: Long = 0L
    /** (lock) Root leases (LOCAL, REMOTE, CLIENT, EVENTS) on this plugin. */
    val leases = HashSet<PluginLease>()
    /** (lock) Dependency leases this plugin's current generation holds on other plugins, by target id. */
    val dependencies = HashMap<String, PluginLease>()
    /** (lock) Executions running per generation. */
    val inFlight = HashMap<Long, Int>()
    // (lock) Keep unconfirmed teardown state after the live generation ends.
    var disposing = false
    var disposalFailure: Throwable? = null
    var draining = false
    var drainExpired = false
    var initFailed = false
    var released = false
    @Volatile var available = true
    /** (publishLock) Last availability told to remote observers. */
    var observerState = true
    @Volatile var lastError: String? = null
    val listeners = CopyOnWriteArrayList<EventListener>()
    val observers = CopyOnWriteArrayList<RemoteObserver>()
    // Serialized separately from the catalog. Observer notifications enqueue work, never call Binder inline.
    val usbStates = mutableMapOf<String, PermissionState>()
    @Volatile var permissions: PermissionObserver? = null
    var reason = UnavailableReason.None
    /** (lock) Callers of [EmbeddedPluginHost.releaseOwnershipAndAwait] waiting for the live generation to be disposed. */
    val disposeWaiters = ArrayList<CompletableDeferred<Unit>>()
}

/** The plugin (and generation) on whose behalf a context call is made. */
internal class CallerRef(val entry: HostedEntry, val generation: Long)

/**
 * Hosts the embedded plugins of this process: one instance per plugin id, shared between the app's own
 * (local) clients and HAL Service (through the provider component).
 *
 * Lifecycle. A plugin is initialized when its first lease is taken and disposed when the last is released
 * ([acquire]); local and remote leases are counted together. Initialize and dispose run on the main thread,
 * like in HAL Service. Every initialize gets a new generation; the context, event callback, listeners and
 * leases of an older generation are inert. Dispose waits (without blocking the main thread) for executions
 * still running on the generation, at most [disposeTimeoutMs], then disposes anyway and logs.
 *
 * Local use. [execute] holds a CLIENT lease on the target while any client is attached ([attachClient]).
 * [setEventInterest] holds an EVENTS lease on exactly the plugins that declare an event matching an interest
 * pattern; collecting [events] never initializes anything. A plugin calling another through its
 * `PluginContext` holds a dependency lease owned by its own generation: it is released when the caller is
 * disposed (cycles are collected: a plugin is kept only if reachable from a real lease).
 *
 * Ownership. [releaseOwnership] (HAL chose another copy) kills every lease on the instance, even REMOTE ones,
 * and disposes it: two copies must never hold the same hardware. The catalog entry reports
 * `ownershipReleased`; remote observers hear `onAvailabilityChanged(false)`. It ends on [reclaimOwnership], on
 * the next router-driven local [execute] (only the router knows local use is right), or on a REMOTE lease
 * (HAL chose this copy). Calls a plugin makes through its context never reclaim: a released target is
 * `unavailable`. Only SHARED plugins have an owner to release.
 */
class EmbeddedPluginHost internal constructor(
    context: Context,
    registrations: List<PluginRegistration>,
    private val mainThread: MainThread = AndroidMainThread,
    sourceIds: Map<String, String> = OwnProviderComponents.resolve(context),
    private val disposeTimeoutMs: Long = DEFAULT_DISPOSE_TIMEOUT_MS,
) : LocalPluginRuntime, HostedPluginAccess {

    internal val appContext: Context = context.applicationContext ?: context
    private val lock = Any()
    /** Serializes snapshot+assign of the catalog and observer notifications. Never taken while holding [lock]. */
    private val publishLock = Any()
    private val entries = LinkedHashMap<String, HostedEntry>()
    private val capabilityOwner = LinkedHashMap<String, HostedEntry>()
    private val contracts = LinkedHashMap<String, Pair<InterfaceContract, String>>() // id -> (contract, definer)
    private val contractOfMethod = HashMap<String, String>()
    private var generationCounter = 0L

    // (lock)
    private val clientLeases = HashMap<String, PluginLease>()
    private val eventsLeases = HashMap<String, PluginLease>()
    private var interest: Set<String> = emptySet()
    private val localSessions = AtomicInteger(0)

    private val eventFlow = MutableSharedFlow<HalEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val _catalog = MutableStateFlow(LocalCatalog())

    override val catalog: StateFlow<LocalCatalog> = _catalog.asStateFlow()

    /** Events of every initialized plugin, `source` = emitting plugin id. Collecting does not initialize anything. */
    override val events: Flow<HalEvent> = eventFlow.asSharedFlow()

    internal val rawEvents: SharedFlow<HalEvent> get() = eventFlow

    init {
        for (reg in registrations) {
            try {
                register(reg, sourceIds)
            } catch (e: Throwable) {
                Log.e(TAG, "Registering a plugin failed, skipping: ${e.message}", e)
            }
        }
        publishCatalog()
    }

    // ---- Registration (install time) ------------------------------------------------------------

    private fun register(reg: PluginRegistration, sourceIds: Map<String, String>) {
        val plugin = try {
            reg.factory.create()
        } catch (e: Throwable) {
            Log.e(TAG, "Plugin factory failed, skipping: ${e.message}", e)
            return
        }
        val id = try { plugin.pluginId } catch (e: Throwable) { Log.e(TAG, "pluginId failed: ${e.message}"); return }
        if (entries.containsKey(id)) {
            Log.w(TAG, "Duplicate plugin id '$id' (${plugin.javaClass.name}) ignored: one instance per plugin id")
            return
        }
        val descriptor = try { plugin.getDescriptor() } catch (e: Throwable) {
            Log.w(TAG, "getDescriptor() failed for $id, skipping: ${e.message}")
            return
        }
        if (isEmptyApi(descriptor)) {
            Log.i(TAG, "Plugin has no methods or events in this build, skipping: $id")
            return
        }
        val descriptorJson = try { Json.encodeToString(descriptor) } catch (e: Throwable) {
            Log.w(TAG, "Descriptor of $id cannot be serialized, skipping: ${e.message}")
            return
        }
        val version = try { plugin.version } catch (e: Throwable) {
            Log.w(TAG, "version failed for $id, using ${descriptor.version}: ${e.message}")
            descriptor.version
        }
        val supported = try { plugin.isSupported() } catch (e: Throwable) {
            Log.w(TAG, "isSupported() failed for $id: ${e.message}")
            false
        }
        val build = try { plugin.buildInfo } catch (_: Throwable) { null }
        val sourceId = if (reg.exposure == PluginExposure.SHARED) sourceIds[id] else null
        if (reg.exposure == PluginExposure.SHARED && sourceId == null) {
            Log.w(TAG, "SHARED plugin $id has no provider service (HARDWARE_PLUGIN + plugin.id=$id) in this app's manifest; HAL cannot discover it")
        }
        val entry = HostedEntry(plugin, id, version, descriptor, descriptorJson, reg.exposure, supported, build, sourceId)
        entries[id] = entry
        if (!supported) {
            Log.i(TAG, "Plugin not supported on this device (listed as unavailable): $id")
            return
        }
        for (cap in safeCapabilities(plugin)) {
            val prior = capabilityOwner.putIfAbsent(cap, entry)
            if (prior != null && prior !== entry) Log.w(TAG, "Capability '$cap' of $id is already owned by ${prior.pluginId}")
        }
        for (contract in descriptor.definesInterfaces) {
            // First definer wins; all local plugins are trusted equally.
            if (contracts.containsKey(contract.interfaceId)) {
                Log.w(TAG, "Interface '${contract.interfaceId}' is already defined by ${contracts[contract.interfaceId]!!.second}; contract from $id ignored")
                continue
            }
            contracts[contract.interfaceId] = contract to id
            contract.methods.forEach { contractOfMethod.putIfAbsent(it.name, contract.interfaceId) }
        }
    }

    private fun isEmptyApi(d: PluginDescriptor): Boolean =
        d.definesInterfaces.isEmpty() && d.interfaces.isEmpty() && d.allMethods.isEmpty() && d.allEvents.isEmpty()

    private fun safeCapabilities(plugin: HalPlugin): List<String> = try {
        plugin.getCapabilities()
    } catch (e: Throwable) {
        Log.w(TAG, "getCapabilities() failed for ${plugin.pluginId}: ${e.message}")
        emptyList()
    }

    // ---- Public lease API -----------------------------------------------------------------------

    override val sharedPluginIds: Set<String>
        get() = entries.values.filter { it.exposure == PluginExposure.SHARED && it.supported }.map { it.pluginId }.toSet()

    override fun plugin(pluginId: String): HalPlugin? =
        entries[pluginId]?.takeIf { it.exposure == PluginExposure.SHARED }?.plugin

    override fun isAvailable(pluginId: String): Boolean = entries[pluginId]?.available ?: false

    /**
     * Takes a lease; the first one initializes the plugin on the main thread. A LOCAL lease on a plugin whose
     * ownership was released fails with code `ownership_released`; a REMOTE lease clears the release.
     */
    override suspend fun acquire(pluginId: String, owner: LeaseOwner): PluginLease {
        val entry = requireEntry(pluginId)
        val kind = if (owner == LeaseOwner.REMOTE) LeaseKind.REMOTE else LeaseKind.LOCAL
        // Not cancellable once started: a lost lease would pin the plugin forever.
        return withContext(NonCancellable) { onMain { acquireNow(entry, kind, clearRelease = kind == LeaseKind.REMOTE) } }
    }

    override fun acquireOnMainThread(pluginId: String, owner: LeaseOwner): PluginLease {
        check(mainThread.isCurrent()) { "acquireOnMainThread must be called on the main thread" }
        val kind = if (owner == LeaseOwner.REMOTE) LeaseKind.REMOTE else LeaseKind.LOCAL
        return acquireNow(requireEntry(pluginId), kind, clearRelease = kind == LeaseKind.REMOTE)
    }

    private fun requireEntry(pluginId: String): HostedEntry =
        entries[pluginId] ?: throw CommandFailedException("not_found", "No embedded plugin '$pluginId'", "NOT_FOUND")

    /**
     * Main thread only. Adds a lease, reconciles (initializing if needed) and binds the lease to the live
     * generation; with [beginExec] the first execution on that generation is registered before anything else
     * can dispose it. [depOwner]: a DEPENDENCY lease owned by that caller generation.
     */
    private fun acquireNow(
        entry: HostedEntry,
        kind: LeaseKind,
        clearRelease: Boolean,
        beginExec: Boolean = false,
        depOwner: CallerRef? = null,
    ): PluginLease {
        if (!entry.supported) {
            throw CommandFailedException("unavailable", "Plugin '${entry.pluginId}' is not supported on this device", "UNAVAILABLE")
        }
        val lease = PluginLease(this, entry, kind)
        var cleared = false
        var endedRelease = emptyList<CompletableDeferred<Unit>>()
        synchronized(lock) {
            if (entry.disposing || entry.disposalFailure != null) {
                throw CommandFailedException("unavailable", "Device release for '${entry.pluginId}' is unconfirmed", "UNAVAILABLE")
            }
            if (entry.released) {
                if (!clearRelease) {
                    throw CommandFailedException(HalErrors.OWNERSHIP_RELEASED, "Ownership of '${entry.pluginId}' was released to another implementation", "UNAVAILABLE")
                }
                entry.released = false
                cleared = true
                endedRelease = takeDisposeWaitersLocked(entry)
            }
            if (depOwner != null) {
                if (depOwner.entry.activeGeneration != depOwner.generation) {
                    throw CommandFailedException("unavailable", "Plugin context of '${depOwner.entry.pluginId}' is no longer active", "UNAVAILABLE")
                }
                depOwner.entry.dependencies.put(entry.pluginId, lease)?.killed = true
            } else {
                entry.leases += lease
            }
            entry.initFailed = false
        }
        endedRelease.forEach { it.completeExceptionally(HandoverException(reclaimed = true)) }
        if (cleared || kind == LeaseKind.REMOTE) publishCatalog()
        reconcileAll()
        var failure: String? = null
        var releasedMeanwhile = false
        var republishRemote = false
        synchronized(lock) {
            if (entry.activeGeneration == 0L) {
                // A release that landed after the lease was added killed it and left nothing to initialize:
                // that is the ownership moving away, not a failing plugin.
                releasedMeanwhile = lease.killed && entry.released
                failure = entry.lastError ?: "initialize failed"
                dropLeaseLocked(lease)
                if (kind == LeaseKind.REMOTE) republishRemote = true
            } else {
                lease.generation = entry.activeGeneration
                if (beginExec) entry.inFlight.merge(lease.generation, 1, Int::plus)
            }
        }
        if (failure != null) {
            if (republishRemote) publishCatalog()
            reconcileAll()
            if (releasedMeanwhile) {
                throw CommandFailedException(HalErrors.OWNERSHIP_RELEASED, "Ownership of '${entry.pluginId}' was released to another implementation", "UNAVAILABLE")
            }
            throw CommandFailedException("init_failed", "Plugin '${entry.pluginId}' failed to initialize: $failure", "INTERNAL")
        }
        return lease
    }

    /** (lock) Forgets [lease] everywhere and marks it dead. */
    private fun dropLeaseLocked(lease: PluginLease) {
        lease.killed = true
        lease.entry.leases.remove(lease)
        if (clientLeases[lease.pluginId] === lease) clientLeases.remove(lease.pluginId)
        if (eventsLeases[lease.pluginId] === lease) eventsLeases.remove(lease.pluginId)
        if (lease.kind == LeaseKind.DEPENDENCY) {
            for (o in entries.values) o.dependencies.entries.removeIf { it.value === lease }
        }
    }

    internal fun onLeaseReleased(lease: PluginLease) {
        synchronized(lock) { dropLeaseLocked(lease) }
        if (lease.kind == LeaseKind.REMOTE) publishCatalog()
        reconcileAsync()
    }

    private fun reconcileAsync() {
        if (mainThread.isCurrent()) reconcileAll() else mainThread.post { reconcileAll() }
    }

    private suspend fun <T> onMain(block: () -> T): T {
        if (mainThread.isCurrent()) return block()
        return suspendCancellableCoroutine { cont ->
            mainThread.post {
                try {
                    cont.resume(block())
                } catch (e: Throwable) {
                    cont.resumeWithException(e)
                }
            }
        }
    }

    // ---- Reconciliation -------------------------------------------------------------------------

    private sealed interface Action {
        class Init(val entry: HostedEntry, val generation: Long) : Action
        class Dispose(val entry: HostedEntry) : Action
    }

    /**
     * Brings every instance in line with the leases (main thread only). One transition is decided under the
     * lock, executed outside it, and the loop repeats: disposing a plugin releases its dependency leases, which
     * may make others unwanted.
     */
    private fun reconcileAll() {
        while (true) {
            val action = synchronized(lock) { nextActionLocked() } ?: return
            when (action) {
                is Action.Init -> initialize(action.entry, action.generation)
                is Action.Dispose -> teardown(action.entry)
            }
        }
    }

    /**
     * Wanted = reachable from a root lease through dependency leases. Plugins with executions in flight also
     * keep their dependencies wanted while they drain, without being wanted themselves.
     */
    private fun wantedLocked(): Set<HostedEntry> {
        val wanted = LinkedHashSet<HostedEntry>()
        val queue = ArrayDeque<HostedEntry>()
        for (e in entries.values) {
            if (e.supported && !e.released && e.leases.isNotEmpty()) {
                wanted += e
                queue += e
            } else if (e.activeGeneration != 0L && (e.inFlight[e.activeGeneration] ?: 0) > 0) {
                queue += e
            }
        }
        while (queue.isNotEmpty()) {
            val o = queue.removeFirst()
            for (dep in o.dependencies.values) {
                val t = dep.entry
                if (!dep.killed && t.supported && !t.released && wanted.add(t)) queue += t
            }
        }
        return wanted
    }

    private fun nextActionLocked(): Action? {
        val wanted = wantedLocked()
        for (e in entries.values) {
            val active = e.activeGeneration != 0L
            val isWanted = e in wanted
            if (e.disposing) continue
            if (!active && e.disposalFailure != null) {
                if (e.released && e.disposeWaiters.isNotEmpty()) {
                    e.disposing = true
                    return Action.Dispose(e)
                }
                continue
            }
            if (isWanted && !active) {
                if (e.initFailed) continue // retried by the next acquire, not in a loop
                val gen = ++generationCounter
                e.activeGeneration = gen
                e.lastError = null
                e.draining = false
                e.drainExpired = false
                return Action.Init(e, gen)
            } else if (isWanted && active) {
                e.draining = false
            } else if (!isWanted && active) {
                val gen = e.activeGeneration
                if ((e.inFlight[gen] ?: 0) > 0 && (e.released || !e.drainExpired)) {
                    if (!e.draining) {
                        e.draining = true
                        mainThread.postDelayed({ onDrainTimeout(e, gen) }, disposeTimeoutMs)
                    }
                } else {
                    if (e.drainExpired) Log.w(TAG, "Disposing ${e.pluginId} with executions still running (timeout ${disposeTimeoutMs}ms)")
                    e.activeGeneration = 0L
                    e.draining = false
                    e.drainExpired = false
                    // Listeners die with their generation; EventBus has no removal, we do.
                    e.listeners.clear()
                    for (d in e.dependencies.values) d.killed = true
                    e.dependencies.clear()
                    e.disposing = true
                    return Action.Dispose(e)
                }
            }
        }
        return null
    }

    private fun onDrainTimeout(e: HostedEntry, gen: Long) {
        synchronized(lock) {
            if (e.activeGeneration != gen || !e.draining) return
            e.drainExpired = true
        }
        reconcileAll()
    }

    private fun initialize(entry: HostedEntry, generation: Long) {
        // A fresh instance is available until it says otherwise (HAL's default for registered plugins).
        synchronized(entry.usbStates) {
            entry.usbStates.clear()
            entry.reason = UnavailableReason.None
        }
        applyAvailability(entry, true)
        val plugin = entry.plugin
        try {
            plugin.setEventCallback(object : HalPluginEventCallback {
                override fun onEvent(eventName: String, jsonData: String) = emitEvent(entry, generation, eventName, jsonData)
                override fun onError(deviceType: String, code: Int, message: String) {
                    if (entry.activeGeneration != generation) return
                    Log.w(TAG, "Plugin ${entry.pluginId} error [$deviceType]: $code $message")
                    entry.observers.forEach { runCatching { it.onError(deviceType, code, message) } }
                }
            })
            plugin.initialize(EmbeddedPluginContext(this, entry, generation))
            Log.i(TAG, "Initialized ${entry.pluginId} (generation $generation)")
        } catch (e: Throwable) {
            Log.e(TAG, "initialize() failed for ${entry.pluginId}: ${e.message}", e)
            synchronized(lock) {
                if (entry.activeGeneration == generation) {
                    entry.activeGeneration = 0L
                    entry.listeners.clear()
                    entry.inFlight.remove(generation)
                    for (d in entry.dependencies.values) d.killed = true
                    entry.dependencies.clear()
                }
                entry.disposing = true
                entry.initFailed = true
                entry.lastError = e.message ?: e.javaClass.simpleName
            }
            teardown(entry)
        }
    }

    /** (lock) Detaches callers waiting for [entry]'s dispose. */
    private fun takeDisposeWaitersLocked(entry: HostedEntry): List<CompletableDeferred<Unit>> =
        entry.disposeWaiters.toList().also { entry.disposeWaiters.clear() }

    private fun teardown(entry: HostedEntry) {
        try { entry.plugin.setEventCallback(null) } catch (e: Throwable) { Log.w(TAG, "setEventCallback(null) failed: ${e.message}") }
        val failure = runCatching { entry.plugin.dispose() }.exceptionOrNull()
        val waiters = synchronized(lock) {
            entry.disposing = false
            entry.disposalFailure = failure
            if (failure != null || entry.inFlight.isEmpty()) takeDisposeWaitersLocked(entry) else emptyList()
        }
        if (failure == null) {
            Log.i(TAG, "Disposed ${entry.pluginId}")
            waiters.forEach { it.complete(Unit) }
        } else {
            Log.w(TAG, "dispose() failed for ${entry.pluginId}", failure)
            waiters.forEach { it.completeExceptionally(HandoverException(cause = failure)) }
        }
    }

    // ---- Ownership, client sessions, event interest ---------------------------------------------

    override fun releaseOwnership(pluginId: String) {
        val entry = entries[pluginId] ?: return
        if (!markReleased(entry)) return
        reconcileAsync()
    }

    /**
     * Waits for commands to drain and disposal to succeed. Cancellation ends the wait while release
     * continues. Reclaim and teardown failure are reported as [HandoverException].
     */
    override suspend fun releaseOwnershipAndAwait(pluginId: String) {
        val entry = entries[pluginId] ?: return
        releaseAndAwait(entry, unlessRemoteLeased = false)
    }

    /** Leaves the plugin alone while HAL holds a live REMOTE lease. */
    override suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean {
        val entry = entries[pluginId] ?: return false
        return releaseAndAwait(entry, unlessRemoteLeased = true)
    }

    private suspend fun releaseAndAwait(entry: HostedEntry, unlessRemoteLeased: Boolean): Boolean {
        if (!markReleased(entry, unlessRemoteLeased)) return false
        val disposed = synchronized(lock) {
            if (!entry.released) throw HandoverException(reclaimed = true)
            if (entry.activeGeneration == 0L && !entry.disposing && entry.disposalFailure == null && entry.inFlight.isEmpty()) return true
            CompletableDeferred<Unit>().also { entry.disposeWaiters += it }
        }
        try {
            reconcileAsync()
            disposed.await()
            return true
        } finally {
            synchronized(lock) { entry.disposeWaiters.remove(disposed) }
        }
    }

    /** Test seam: how many releases are waiting for [pluginId] to be disposed. */
    internal fun pendingDisposeWaiters(pluginId: String): Int = synchronized(lock) { entries[pluginId]?.disposeWaiters?.size ?: 0 }

    /**
     * Kills every lease on [entry] and flags it released; false (nothing done) for PRIVATE plugins, and, with
     * [unlessRemoteLeased], for a plugin HAL holds a live REMOTE lease on (checked under the same lock).
     */
    private fun markReleased(entry: HostedEntry, unlessRemoteLeased: Boolean = false): Boolean {
        if (entry.exposure != PluginExposure.SHARED) {
            Log.i(TAG, "releaseOwnership(${entry.pluginId}) ignored: PRIVATE plugins have no other copy to yield to")
            return false
        }
        val wasActive: Boolean
        val wasReleased: Boolean
        synchronized(lock) {
            if (unlessRemoteLeased && entry.leases.any { it.kind == LeaseKind.REMOTE && !it.killed }) {
                Log.i(TAG, "releaseOwnership(${entry.pluginId}) skipped: HAL holds a REMOTE lease on this copy")
                return false
            }
            wasReleased = entry.released
            entry.released = true
            wasActive = entry.activeGeneration != 0L
            for (l in entry.leases.toList()) dropLeaseLocked(l)
            clientLeases.remove(entry.pluginId)?.killed = true
            eventsLeases.remove(entry.pluginId)?.killed = true
            for (o in entries.values) {
                o.dependencies.entries.removeIf { (_, l) -> (l.entry === entry).also { if (it) l.killed = true } }
            }
        }
        // A repeated release (the gate asks again while one is draining) changes nothing to publish or announce.
        if (!wasReleased) {
            publishCatalog()
            if (wasActive) notifyObservers(entry, false)
        }
        return true
    }

    /** Ownership returned (HAL no longer uses another copy): the plugin may be initialized again by new leases. */
    fun reclaimOwnership(pluginId: String) {
        val entry = entries[pluginId] ?: return
        val endedRelease = synchronized(lock) {
            if (entry.disposing || entry.disposalFailure != null) return
            entry.released = false
            takeDisposeWaitersLocked(entry)
        }
        endedRelease.forEach { it.completeExceptionally(HandoverException(reclaimed = true)) }
        publishCatalog()
        applyInterestAsync()
    }

    fun isOwnershipReleased(pluginId: String): Boolean = synchronized(lock) { entries[pluginId]?.released ?: false }

    /** Same as [openLocalSession]: while any client is attached the CLIENT leases of local use stay. */
    override fun attachClient(): AutoCloseable = openLocalSession()

    /** A local client attached. While at least one is open, implicit leases stay; closing the last drops them. */
    fun openLocalSession(): AutoCloseable {
        localSessions.incrementAndGet()
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true) && localSessions.decrementAndGet() == 0) releaseLocalLeases()
        }
    }

    /** Drops the leases taken implicitly by local use (CLIENT, EVENTS) and the event interest. */
    fun releaseLocalLeases() {
        val toRelease = synchronized(lock) {
            interest = emptySet()
            (clientLeases.values + eventsLeases.values).toList()
        }
        toRelease.forEach { it.release() }
    }

    /**
     * Tells the host which event patterns (`name[@source]`, `*`, `prefix.*`) local clients listen to. Exactly
     * the plugins whose declared events (own, and those of interfaces they provide) match get an EVENTS lease
     * (so hardware events can flow); leases of plugins that no longer match are released. Replaces the previous
     * interest.
     */
    override fun setEventInterest(patterns: Set<String>) {
        synchronized(lock) { interest = patterns.toSet() }
        applyInterestAsync()
    }

    private fun applyInterestAsync() {
        if (mainThread.isCurrent()) applyInterest() else mainThread.post { applyInterest() }
    }

    private fun declaredEventNames(e: HostedEntry): List<String> =
        e.descriptor.allEvents.map { it.name } +
            e.descriptor.interfaces.flatMap { b -> contracts[b.interfaceId]?.first?.events?.map { it.name }.orEmpty() }

    /** Main thread only. */
    private fun applyInterest() {
        val patterns = synchronized(lock) { interest }
        val desired = entries.values.filter { e ->
            e.supported && patterns.any { p -> declaredEventNames(e).any { EventPatterns.matchesSubscription(p, it, e.pluginId) } }
        }.map { it.pluginId }.toSet()
        val stale = synchronized(lock) { eventsLeases.filterKeys { it !in desired }.values.toList() }
        stale.forEach { it.release() }
        for (id in desired) {
            val e = entries.getValue(id)
            val has = synchronized(lock) { eventsLeases[id]?.takeIf { !it.killed } != null || e.released }
            if (has) continue
            try {
                val lease = acquireNow(e, LeaseKind.EVENTS, clearRelease = false)
                synchronized(lock) { eventsLeases.put(id, lease)?.let { if (it !== lease) it.release() } }
            } catch (ex: CommandFailedException) {
                Log.w(TAG, "Could not activate ${e.pluginId} for events: ${ex.message}")
            }
        }
    }

    // ---- Execution ------------------------------------------------------------------------------

    /**
     * Executes [method] in this process on behalf of the router. `method@provider` pins an interface
     * provider; an explicit [providerId] wins over the selector. Interface methods resolve through the local
     * contracts and [ProviderResolver] ordering; other methods go to the plugin owning the longest matching
     * capability prefix, after the descriptor guard. May reclaim a plugin whose ownership was released.
     * Failures are thrown as core exceptions.
     */
    override suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult {
        val routed = dispatch(method, paramsJson ?: "{}", providerId, caller = null)
        return when (val r = routed.result) {
            is CommandResult.Success -> HalResult(r.body, r.provider, routed.entry?.sourceId, executedLocally = true)
            is CommandResult.Failure -> throw HalErrors.fromWire(r.code, r.message, r.type.name)
        }
    }

    internal class Routed(val result: CommandResult, val entry: HostedEntry?)

    /** [caller] != null: a call from a plugin's context (never reclaims, takes dependency leases). */
    internal suspend fun dispatch(rawMethod: String, params: String, explicitProvider: String?, caller: CallerRef?): Routed {
        val selector = MethodSelector.parse(rawMethod)
        val pin = explicitProvider ?: selector.providerId
        val name = selector.name
        val interfaceId = contractOfMethod[name]
        if (interfaceId == null && selector.providerId != null) {
            return Routed(CommandResult.badRequest("Provider selector is only supported for interface methods: $name"), null)
        }
        return if (interfaceId != null) dispatchInterface(interfaceId, pin, name, params, caller) else dispatchNative(name, pin, params, caller)
    }

    internal fun interfaceOfMethod(method: String): String? = contractOfMethod[method]

    private suspend fun dispatchNative(method: String, pin: String?, params: String, caller: CallerRef?): Routed {
        val entry = findForMethod(method)
            ?: return Routed(CommandResult.notFound("No plugin handles method: $method"), null)
        // Native methods have exactly one owner: a pin for another plugin is a caller error, a pin naming the owner is harmless.
        if (pin != null && pin != entry.pluginId) {
            return Routed(CommandResult.badRequest("Provider selector is only supported for interface methods: $method"), null)
        }
        // The descriptor is the single source of truth for what is invocable (stability-stripped methods are not callable).
        if (entry.descriptor.allMethods.none { it.name == method }) return Routed(CommandResult.unsupportedMethod(method), null)
        if (!usableFor(entry, caller)) return Routed(CommandResult.unavailable("Plugin '${entry.pluginId}' is not available"), null)
        return Routed(runLocally(entry, method, params, caller), entry)
    }

    internal suspend fun dispatchInterface(interfaceId: String, pin: String?, method: String, params: String, caller: CallerRef?): Routed {
        val contract = contracts[interfaceId]?.first
            ?: return Routed(CommandResult.notFound("Interface not registered: $interfaceId"), null)
        if (contract.methods.none { it.name == method }) return Routed(CommandResult.unsupportedMethod(method), null)
        val gatedFeature = contract.features.firstOrNull { method in it.methods }?.key
        val chosen = when (val resolution = ProviderResolver.resolve(providerCandidates(interfaceId, caller != null), emptyList(), pin, gatedFeature)) {
            is ProviderResolution.Resolved -> resolution.provider
            is ProviderResolution.Unavailable -> return Routed(
                CommandResult.unavailable(
                    if (pin != null) "Provider '$pin' does not provide interface '$interfaceId'"
                    else "No provider available for interface: $interfaceId"
                ),
                null,
            )
        }
        val entry = entries[chosen.pluginId]
            ?: return Routed(CommandResult.unavailable("No provider available for interface: $interfaceId"), null)
        if (gatedFeature != null && gatedFeature !in chosen.features) {
            return Routed(
                CommandResult.unavailable("Provider '${chosen.pluginId}' does not support feature '$gatedFeature' required by '$method'"),
                null,
            )
        }
        val result = runLocally(entry, method, params, caller)
        return Routed(if (result is CommandResult.Success) result.copy(provider = chosen.pluginId) else result, entry)
    }

    /** Context calls may not use a plugin whose ownership was handed to HAL. */
    private fun usableFor(e: HostedEntry, caller: CallerRef?): Boolean =
        e.supported && e.available && !(caller != null && synchronized(lock) { e.released })

    /** All locally registered providers of [interfaceId]; all local plugins are trusted, enabled and "standard" alike. */
    internal fun providerCandidates(interfaceId: String, fromContext: Boolean = false): List<ProviderCandidate> =
        entries.values.mapNotNull { e ->
            val binding = e.descriptor.interfaces.firstOrNull { it.interfaceId == interfaceId } ?: return@mapNotNull null
            if (!e.supported) return@mapNotNull null
            ProviderCandidate(
                pluginId = e.pluginId, priority = binding.priority, features = binding.features, version = e.version,
                standard = false, externalPreferred = false, available = usableFor(e, if (fromContext) CallerRef(e, 0) else null), enabled = true,
            )
        }

    internal fun findForMethod(method: String): HostedEntry? {
        val parts = method.split(".")
        for (i in parts.size - 1 downTo 1) {
            capabilityOwner[parts.subList(0, i).joinToString(".")]?.let { return it }
        }
        return null
    }

    /** Loop-checks, takes a lease + an in-flight slot atomically, and runs [method] on [entry]. */
    private suspend fun runLocally(entry: HostedEntry, method: String, params: String, caller: CallerRef?): CommandResult {
        val chain = coroutineContext[CallChain]
        val frame = CallChain.Frame(entry.pluginId, method)
        (chain ?: CallChain(emptyList())).violation(frame)?.let { return CommandResult.Failure("loop_detected", it) }
        val generation = try {
            beginLocal(entry, caller)
        } catch (e: CommandFailedException) {
            return CommandResult.Failure(e.code, e.message ?: e.code, errorTypeOf(e.errorType))
        }
        return invoke(entry, generation, method, params, chain, frame)
    }

    /** Registers an execution on a live generation of [target], taking the needed lease; returns the generation. */
    private suspend fun beginLocal(target: HostedEntry, caller: CallerRef?): Long {
        // Fast path: one lock section checks lease + instance and registers the execution.
        synchronized(lock) {
            val lease = if (caller == null) clientLeases[target.pluginId]
            else if (caller.entry === target) null else caller.entry.dependencies[target.pluginId]
            val leaseOk = lease != null && !lease.killed && !lease.isReleased && lease.generation == target.activeGeneration
            val selfOk = caller != null && caller.entry === target && caller.entry.activeGeneration == caller.generation
            if ((leaseOk || selfOk) && target.activeGeneration != 0L && !target.draining) {
                val g = target.activeGeneration
                target.inFlight.merge(g, 1, Int::plus)
                return g
            }
        }
        if (caller != null && synchronized(lock) { caller.entry.activeGeneration != caller.generation }) {
            throw CommandFailedException("unavailable", "Plugin context of '${caller.entry.pluginId}' is no longer active", "UNAVAILABLE")
        }
        if (caller != null && synchronized(lock) { target.released }) {
            throw CommandFailedException("unavailable", "Plugin '${target.pluginId}' was handed to another implementation", "UNAVAILABLE")
        }
        // Slow path on the main thread, where initialize/dispose run: nothing can dispose between lease and begin.
        return withContext(NonCancellable) { onMain { beginOnMain(target, caller) } }
    }

    private fun beginOnMain(target: HostedEntry, caller: CallerRef?): Long {
        if (caller != null && caller.entry === target) {
            synchronized(lock) {
                if (target.activeGeneration != caller.generation) {
                    throw CommandFailedException("unavailable", "Plugin context of '${target.pluginId}' is no longer active", "UNAVAILABLE")
                }
                target.inFlight.merge(caller.generation, 1, Int::plus)
                return caller.generation
            }
        }
        val existing = synchronized(lock) {
            if (caller == null) clientLeases[target.pluginId] else caller.entry.dependencies[target.pluginId]
        }?.takeIf { !it.killed && !it.isReleased }
        if (existing != null) {
            reconcileAll() // e.g. cancels a drain
            synchronized(lock) {
                if (target.activeGeneration != 0L && !target.draining) {
                    existing.generation = target.activeGeneration
                    target.inFlight.merge(target.activeGeneration, 1, Int::plus)
                    return target.activeGeneration
                }
            }
        }
        val lease = if (caller == null) {
            acquireNow(target, LeaseKind.CLIENT, clearRelease = true, beginExec = true)
                .also { l -> synchronized(lock) { clientLeases.put(target.pluginId, l)?.let { if (it !== l) { it.release() } } } }
        } else {
            acquireNow(target, LeaseKind.DEPENDENCY, clearRelease = false, beginExec = true, depOwner = caller)
        }
        return lease.generation
    }

    private fun endExecution(entry: HostedEntry, generation: Long) {
        var waiters = emptyList<CompletableDeferred<Unit>>()
        val reconcile = synchronized(lock) {
            val n = (entry.inFlight[generation] ?: return@synchronized false) - 1
            if (n <= 0) entry.inFlight.remove(generation) else entry.inFlight[generation] = n
            if (entry.inFlight.isEmpty() && entry.activeGeneration == 0L && !entry.disposing && entry.disposalFailure == null) {
                waiters = takeDisposeWaitersLocked(entry)
            }
            n <= 0 && entry.draining && entry.activeGeneration == generation
        }
        waiters.forEach { it.complete(Unit) }
        if (reconcile) reconcileAsync()
    }

    /** Remote path of [PluginLease.execute]: the instance as it is, no routing. */
    internal suspend fun executeOnLease(lease: PluginLease, method: String, params: String): CommandResult {
        val entry = lease.entry
        val generation = synchronized(lock) {
            if (lease.killed || lease.isReleased || entry.activeGeneration != lease.generation || entry.draining) return@synchronized 0L
            entry.inFlight.merge(lease.generation, 1, Int::plus)
            lease.generation
        }
        if (generation == 0L) return CommandResult.unavailable("Plugin '${entry.pluginId}' is not initialized for this lease")
        val chain = coroutineContext[CallChain]
        val frame = CallChain.Frame(entry.pluginId, method)
        (chain ?: CallChain(emptyList())).violation(frame)?.let {
            endExecution(entry, generation)
            return CommandResult.Failure("loop_detected", it)
        }
        return invoke(entry, generation, method, params, chain, frame)
    }

    private suspend fun invoke(entry: HostedEntry, generation: Long, method: String, params: String, chain: CallChain?, frame: CallChain.Frame): CommandResult {
        val next = CallChain((chain?.frames ?: emptyList()) + frame)
        return try {
            // asPluginResult: a plugin's `unauthorized` is HAL's reserved pre-dispatch code and would make the
            // engine renew the token and run the command again, so it surfaces as `plugin_error`.
            withContext(next) { entry.plugin.execute(method, params).asPluginResult() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "${entry.pluginId}.$method threw: ${e.message}", e)
            CommandResult.internalError(e.message ?: e.javaClass.simpleName)
        } finally {
            endExecution(entry, generation)
        }
    }

    private fun errorTypeOf(name: String?): CommandResult.ErrorType =
        CommandResult.ErrorType.entries.firstOrNull { it.name == name } ?: CommandResult.ErrorType.INTERNAL

    // ---- Events and availability ----------------------------------------------------------------

    private val emitDepth = ThreadLocal.withInitial { 0 }

    /** Delivers an event of [source]: local plugin listeners, the host stream, REMOTE observers. */
    internal fun emitEvent(source: HostedEntry, generation: Long, name: String, data: String) {
        if (source.activeGeneration != generation) return // stale: inert
        val depth = emitDepth.get()!!
        if (depth >= CallChain.MAX_DEPTH) {
            Log.w(TAG, "Event loop suppressed: '$name' from ${source.pluginId} nested $depth deep")
            return
        }
        emitDepth.set(depth + 1)
        try {
            for (target in entries.values) {
                // A plugin never hears its own events (EventBus loop protection).
                if (target === source) continue
                for (l in target.listeners) {
                    if (l.generation == target.activeGeneration && EventPatterns.matchesSubscription(l.pattern, name, source.pluginId)) {
                        try { l.callback(name, data) } catch (e: Throwable) { Log.w(TAG, "Listener of ${target.pluginId} threw: ${e.message}") }
                    }
                }
            }
            eventFlow.tryEmit(HalEvent(name, data, source.pluginId))
            for (o in source.observers) runCatching { o.onEvent(name, data) }
        } finally {
            emitDepth.set(depth)
        }
    }

    internal fun addListener(entry: HostedEntry, generation: Long, pattern: String, callback: (String, String) -> Unit) {
        if (entry.activeGeneration != generation) return
        entry.listeners += EventListener(generation, pattern, callback)
    }

    /** `setPluginAvailable` from a context; stale generations are ignored. */
    internal fun setAvailabilityFrom(entry: HostedEntry, generation: Long, available: Boolean) {
        if (entry.activeGeneration != generation) return
        applyAvailability(entry, available)
    }

    /** Update + publish + notify as one serialized step, so snapshots and observer calls cannot be reordered. */
    private fun applyAvailability(entry: HostedEntry, available: Boolean) {
        synchronized(publishLock) {
            entry.available = available
            publishCatalogLocked()
            notifyObserversLocked(entry, available)
        }
    }

    private fun notifyObservers(entry: HostedEntry, value: Boolean) = synchronized(publishLock) { notifyObserversLocked(entry, value) }

    private fun notifyObserversLocked(entry: HostedEntry, value: Boolean) {
        if (entry.observerState == value) return
        entry.observerState = value
        for (o in entry.observers) runCatching { o.onAvailabilityChanged(value) }
    }

    override fun observePermissions(pluginId: String, observer: PermissionObserver): AutoCloseable {
        val entry = requireEntry(pluginId)
        val generation = synchronized(entry.usbStates) {
            entry.permissions = observer
            if (entry.activeGeneration != 0L) {
                entry.usbStates.forEach { (key, state) -> observer.usb(key, state, "") }
                if (!entry.available) observer.availability(false, entry.reason, null)
            }
            entry.activeGeneration
        }
        notifyUsbHostChanged(entry, generation, observer)
        return AutoCloseable {
            val detachedGeneration = synchronized(entry.usbStates) {
                if (entry.permissions !== observer) return@AutoCloseable
                entry.permissions = null
                entry.activeGeneration
            }
            notifyUsbHostChanged(entry, detachedGeneration, null)
        }
    }

    /** A live LOCAL instance survives the HAL lease. Transfer its USB queue outside the host locks. */
    private fun notifyUsbHostChanged(entry: HostedEntry, generation: Long, expected: PermissionObserver?) {
        if (generation == 0L) return
        val notify = Runnable {
            if (entry.activeGeneration != generation || entry.permissions !== expected) return@Runnable
            if (synchronized(lock) { entry !in wantedLocked() }) return@Runnable
            runCatching { entry.plugin.onUsbPermissionHostChanged(expected != null) }
                .onFailure { Log.w(TAG, "USB host switch failed for ${entry.pluginId}", it) }
        }
        if (mainThread.isCurrent()) notify.run() else mainThread.post(notify)
    }

    override fun addRemoteObserver(pluginId: String, observer: RemoteObserver): AutoCloseable {
        val entry = requireEntry(pluginId)
        synchronized(publishLock) {
            entry.observers += observer
            if (!entry.observerState) runCatching { observer.onAvailabilityChanged(false) }
        }
        return AutoCloseable { entry.observers -= observer }
    }

    // ---- Context support ------------------------------------------------------------------------

    internal fun availableCapabilities(): List<String> =
        capabilityOwner.filterValues { it.available }.keys.toList()

    internal fun interfaceProviderIds(interfaceId: String): List<String> =
        ProviderResolver.order(providerCandidates(interfaceId), emptyList()).map { it.pluginId }

    internal fun booleanSetting(pluginId: String, key: String, default: Boolean): Boolean =
        appContext.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).getBoolean("$pluginId/$key", default)

    /** Persists a user setting of [pluginId] and notifies the plugin if it is running. */
    override fun setBooleanSetting(pluginId: String, key: String, value: Boolean) {
        val entry = requireEntry(pluginId)
        appContext.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).edit().putBoolean("$pluginId/$key", value).apply()
        if (entry.activeGeneration != 0L) {
            val notify = { runCatching { entry.plugin.onSettingChanged(key, value) }.onFailure { Log.w(TAG, "onSettingChanged failed: ${it.message}") }; Unit }
            if (mainThread.isCurrent()) notify() else mainThread.post { notify() }
        }
    }

    /** Last initialize failure of [pluginId], for diagnostics. */
    fun lastError(pluginId: String): String? = entries[pluginId]?.lastError

    // ---- Catalog --------------------------------------------------------------------------------

    private fun publishCatalog() = synchronized(publishLock) { publishCatalogLocked() }

    /** Snapshot and assign under [publishLock]; StateFlow keeps value equality so unchanged snapshots do not emit. */
    private fun publishCatalogLocked() {
        val defined = contracts.entries.groupBy({ it.value.second }, { it.key })
        val plugins = entries.values.map { e ->
            // One synchronized read so both flags describe the same instant.
            val released: Boolean
            val remoteLeased: Boolean
            synchronized(lock) {
                released = e.released
                remoteLeased = e.leases.any { it.kind == LeaseKind.REMOTE && !it.killed }
            }
            LocalPluginEntry(
                pluginId = e.pluginId,
                version = e.version,
                available = e.supported && e.available,
                shared = e.exposure == PluginExposure.SHARED,
                sourceId = e.sourceId,
                buildVersionCode = e.buildInfo?.versionCode,
                buildVersionName = e.buildInfo?.versionName,
                descriptorJson = e.descriptorJson,
                methods = e.descriptor.allMethods.map { it.name },
                events = e.descriptor.allEvents.map { it.name },
                interfaces = e.descriptor.interfaces.map { LocalInterfaceBinding(it.interfaceId, it.priority, it.features) },
                definedInterfaces = defined[e.pluginId].orEmpty(),
                ownershipReleased = released,
                remoteLeased = remoteLeased,
            )
        }
        val contractJson = contracts.mapValues { Json.encodeToString(it.value.first) }
        _catalog.value = LocalCatalog(plugins, contractJson)
    }

    internal companion object {
        const val TAG = "HalEmbedded"
        const val SETTINGS_PREFS = "hal_embedded_plugin_settings"
        const val DEFAULT_DISPOSE_TIMEOUT_MS = 5_000L
    }
}
