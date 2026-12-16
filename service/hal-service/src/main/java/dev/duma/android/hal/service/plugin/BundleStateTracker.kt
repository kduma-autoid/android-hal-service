package dev.duma.android.hal.service.plugin

import android.content.ComponentName

/** Where one plugin service of another app is in its life, as far as the registry knows. */
enum class BundleBindState {
    /** Found by discovery; no bind attempted yet. */
    Detected,
    /** `bindService` accepted, waiting for the service to answer. */
    Connecting,
    /** Bound and serving as the active implementation. */
    Connected,
    /** Was connected; its process died and Android will reconnect when it restarts. */
    Disconnected,
    /** The last bind attempt did not end in a plugin; see [BundleRecord.lastError]. */
    Failed,
    /** The app declares the plugin intent but no usable `plugin.id`; nothing was bound. */
    NoPlugin,
    /**
     * Inspected and healthy, but another implementation of the same plugin id is in use (or this one is
     * unsupported here). Its metadata is kept; the service is not bound and keeps nothing running.
     */
    Standby,
}

enum class BundleErrorKind {
    /** `bindService` returned false (service missing or not exported). */
    BindRefused,
    /** `bindService` threw SecurityException; [BundleError.detail] holds its message. */
    BindDenied,
    /** The service answered without a binder. */
    NullBinding,
    /** The binding died (app updated, disabled or force-stopped). */
    BindingDied,
    /** Bound, but it offers nothing usable: its build left it no API. */
    NotKept,
    /** Bound, but reading it or initializing it failed; see [BundleError.detail]. */
    StartFailed,
}

data class BundleError(val kind: BundleErrorKind, val detail: String? = null, val atMillis: Long)

/** What is known about one plugin service of an installed app. Immutable; [BundleStateTracker.snapshot] hands out copies. */
data class BundleRecord(
    val component: ComponentName,
    /** `plugin.id` meta-data; null when [state] is [BundleBindState.NoPlugin]. */
    val pluginId: String?,
    val appLabel: String?,
    val versionName: String?,
    val state: BundleBindState,
    val discoveredAtMillis: Long,
    val lastConnectedAtMillis: Long? = null,
    val lastError: BundleError? = null,
) {
    val packageName: String get() = component.packageName
}

/**
 * Records, per plugin service of another app, what [PluginRegistry.discoverExternal] saw and how
 * binding went, so the UI can say why an installed bundle shows no plugin. Record only: nothing here
 * decides or changes binding. Safe to call from any thread; reads return immutable copies.
 */
class BundleStateTracker(private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private val records = LinkedHashMap<ComponentName, BundleRecord>()

    /** Discovery found [component]. An existing record keeps its history (discovery time, last error, last connect). */
    fun discovered(component: ComponentName, pluginId: String?, appLabel: String?, versionName: String?) = update(component) { old ->
        val state = when {
            pluginId == null -> BundleBindState.NoPlugin
            // Rediscovery of something already past Detected does not rewind it.
            old != null && old.state != BundleBindState.NoPlugin -> old.state
            else -> BundleBindState.Detected
        }
        (old ?: BundleRecord(component, pluginId, appLabel, versionName, state, clock()))
            .copy(pluginId = pluginId, appLabel = appLabel, versionName = versionName, state = state)
    }

    /** Inspected and released: another implementation is in use, or this one is unsupported here. */
    fun standby(component: ComponentName) = transition(component) {
        // A failure stays visible until the candidate is retried.
        if (it.state == BundleBindState.Failed) it else it.copy(state = BundleBindState.Standby)
    }

    fun connecting(component: ComponentName) = transition(component) { it.copy(state = BundleBindState.Connecting) }

    fun connected(component: ComponentName) = transition(component) {
        it.copy(state = BundleBindState.Connected, lastConnectedAtMillis = clock())
    }

    /** The process died; the binding stays and Android reconnects it. */
    fun disconnected(component: ComponentName) = transition(component) {
        // A binding already given up on (Failed) keeps its error.
        if (it.state == BundleBindState.Failed) it else it.copy(state = BundleBindState.Disconnected)
    }

    fun failed(component: ComponentName, kind: BundleErrorKind, detail: String? = null) = transition(component) {
        it.copy(state = BundleBindState.Failed, lastError = BundleError(kind, detail?.take(MAX_DETAIL), clock()))
    }

    /** Forgets services of [packageName] (all apps when null) that are not in [keep] — removed, disabled or no longer declaring the intent. */
    fun retainOnly(packageName: String?, keep: Set<ComponentName>) {
        synchronized(lock) {
            records.keys.removeAll { (packageName == null || it.packageName == packageName) && it !in keep }
        }
    }

    fun clear() = synchronized(lock) { records.clear() }

    /** A copy of every record, ordered by package then service. */
    fun snapshot(): List<BundleRecord> = synchronized(lock) {
        records.values.sortedWith(compareBy({ it.packageName }, { it.component.className }))
    }

    operator fun get(component: ComponentName): BundleRecord? = synchronized(lock) { records[component] }

    private fun update(component: ComponentName, f: (BundleRecord?) -> BundleRecord) = synchronized(lock) {
        records[component] = f(records[component])
    }

    /** Transitions of a service discovery has not announced are ignored: there is nothing to attach them to. */
    private fun transition(component: ComponentName, f: (BundleRecord) -> BundleRecord) = synchronized(lock) {
        records[component]?.let { records[component] = f(it) }
        Unit
    }

    private companion object {
        const val MAX_DETAIL = 160
    }
}
