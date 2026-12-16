package dev.duma.android.hal.client.routing

/** Which implementation serves a plugin, as far as the merged catalog says. */
data class ImplementationRef(val source: String?, val sourceId: String?, val buildVersionCode: Long?)

/** A difference between two successive merged catalogs that matters to pinned handles (plan section 11, "Zmiana providera"). */
sealed interface CatalogChange {
    /** The provider an unpinned call of [interfaceId] reaches changed (or appeared / disappeared: null side). */
    data class DefaultProviderChanged(
        val interfaceId: String,
        val from: String?,
        val to: String?,
        /** Whether the provider executes in this app's process. */
        val fromLocal: Boolean,
        val toLocal: Boolean,
    ) : CatalogChange

    /** The active implementation (source or sourceId or build generation) of [pluginId] changed. */
    data class ImplementationChanged(val pluginId: String, val from: ImplementationRef, val to: ImplementationRef) : CatalogChange

    /** [pluginId] became available (listed and not flagged unavailable) or stopped being so. */
    data class PluginAvailabilityChanged(val pluginId: String, val available: Boolean) : CatalogChange

    /** A provider of [interfaceId] became usable (listed and enabled) or unusable. */
    data class ProviderAvailabilityChanged(val interfaceId: String, val pluginId: String, val usable: Boolean) : CatalogChange

    /** The catalog switched between HAL-backed (online) and local-only (offline). */
    data class ModeChanged(val online: Boolean) : CatalogChange
}

/**
 * Compares successive [MergedCatalog]s and reports what changed. The first catalog only sets the baseline.
 * Thread-safe; feed it from the same place that produces the merged catalog (on every catalog, connection,
 * auth or local-catalog change), then forward the result to the app so it can re-create pinned handles.
 */
class ProviderChangeDetector {
    private class Snapshot(
        val online: Boolean,
        val plugins: Map<String, ImplementationRef?>,
        val availablePlugins: Set<String>,
        val defaults: Map<String, Pair<String?, Boolean>>,
        val usableProviders: Set<Pair<String, String>>,
    )

    private var last: Snapshot? = null

    @Synchronized
    fun update(merged: MergedCatalog): List<CatalogChange> {
        val now = snapshot(merged)
        val before = last
        last = now
        if (before == null) return emptyList()
        val out = ArrayList<CatalogChange>()
        if (before.online != now.online) out += CatalogChange.ModeChanged(now.online)
        for (id in (before.defaults.keys + now.defaults.keys).toSortedSet()) {
            val a = before.defaults[id]
            val b = now.defaults[id]
            if (a?.first != b?.first || a?.second != b?.second) {
                out += CatalogChange.DefaultProviderChanged(id, a?.first, b?.first, a?.second ?: false, b?.second ?: false)
            }
        }
        for (id in now.plugins.keys.intersect(before.plugins.keys).toSortedSet()) {
            val a = before.plugins[id]
            val b = now.plugins[id]
            if (a != null && b != null && a != b) out += CatalogChange.ImplementationChanged(id, a, b)
        }
        for (id in (before.availablePlugins + now.availablePlugins).toSortedSet()) {
            val was = id in before.availablePlugins
            val isNow = id in now.availablePlugins
            if (was != isNow) out += CatalogChange.PluginAvailabilityChanged(id, isNow)
        }
        val keys = (before.usableProviders + now.usableProviders).sortedWith(compareBy({ it.first }, { it.second }))
        for (k in keys) {
            val was = k in before.usableProviders
            val isNow = k in now.usableProviders
            if (was != isNow) out += CatalogChange.ProviderAvailabilityChanged(k.first, k.second, isNow)
        }
        return out
    }

    /** Forget the baseline: the next [update] reports nothing. */
    @Synchronized
    fun reset() {
        last = null
    }

    private fun snapshot(m: MergedCatalog): Snapshot {
        val root = parseObject(m.json)
        val cat = RemoteCatalog.parse(m.json)
        val plugins = LinkedHashMap<String, ImplementationRef?>()
        val available = HashSet<String>()
        cat?.plugins?.forEach { p ->
            plugins[p.pluginId] = p.implementation?.let { ImplementationRef(it.sourceName, it.sourceId, it.buildVersionCode) }
            if (p.raw.bool("available") != false) available += p.pluginId
        }
        val defaults = LinkedHashMap<String, Pair<String?, Boolean>>()
        val usable = HashSet<Pair<String, String>>()
        cat?.interfaces?.forEach { i ->
            val d = i.providers.firstOrNull { it.isDefault }
            defaults[i.interfaceId] = d?.pluginId to (d?.raw?.bool("local") == true)
            i.providers.filter { it.enabled && it.available }.forEach { usable += i.interfaceId to it.pluginId }
        }
        return Snapshot(root?.str("mode") == "online", plugins, available, defaults, usable)
    }
}
