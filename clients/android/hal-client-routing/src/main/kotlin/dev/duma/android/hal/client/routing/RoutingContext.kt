package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.routing.ProviderCandidate
import dev.duma.android.hal.routing.ProviderResolution
import dev.duma.android.hal.routing.ProviderResolver

/** True when HAL answers for this client: connected, authenticated and a parsable catalog is at hand. */
internal fun RoutingState.isOnlineAuthorized(): Boolean =
    connection == ConnectionState.CONNECTED && auth == AuthState.AUTHENTICATED

/**
 * One interface as the router sees it: contract facts plus the candidate list the provider order is computed
 * from. The router ([HybridRouter]) and the merger ([CatalogMerger]) both read this, so the advertised
 * `isDefault` can never disagree with the routing decision.
 */
internal class IfaceView(
    val interfaceId: String,
    val version: Int,
    val methods: Set<String>,
    /** feature key -> gated methods. */
    val features: Map<String, List<String>>,
    val candidates: List<ProviderCandidate>,
    /** HAL's order (default first); app-only candidates are deliberately unlisted so they sort after it. */
    val userOrder: List<String>,
    /** Candidates that exist only in this app (private local plugins, or every local plugin while offline). */
    val localOnlyIds: Set<String>,
    val remote: RemoteInterface?,
    val local: LocalContract?,
    val conflict: CatalogConflict?,
) {
    fun requiredFeature(method: String): String? = features.entries.firstOrNull { method in it.value }?.key

    fun resolve(explicitProviderId: String?, method: String): ProviderResolution =
        ProviderResolver.resolve(candidates, userOrder, explicitProviderId, requiredFeature(method))

    /** All candidates in routing order, unusable ones included (they are listed with their flags). */
    fun listing(): List<ProviderCandidate> = candidates.sortedWith(ProviderResolver.comparator(userOrder))

    /** The provider an unpinned call reaches, or null when none is usable. */
    fun defaultProvider(): ProviderCandidate? = ProviderResolver.order(candidates, userOrder).firstOrNull()
}

/**
 * Everything derived from one (remote catalog, local catalog) pair. Immutable; [HybridRouter] keeps the last
 * one keyed by the identity of its inputs so decisions never re-parse JSON.
 *
 * [remote] non-null means "online and authorized"; null means the local catalog alone decides.
 */
internal class RoutingContext(val remote: RemoteCatalog?, val local: LocalIndex) {
    val online: Boolean get() = remote != null
    val ifaces: Map<String, IfaceView>
    val conflicts: List<CatalogConflict>
    private val methodToIface: Map<String, String>

    init {
        val views = LinkedHashMap<String, IfaceView>()
        val found = ArrayList<CatalogConflict>()
        if (remote == null) {
            local.contracts.forEach { (id, c) ->
                val providers = local.providersOf(id)
                val cands = providers.map { it.candidate(id, standard = false) }
                views[id] = IfaceView(id, c.version, c.methods.toSet(), c.features, cands, emptyList(), providers.map { it.pluginId }.toSet(), null, c, null)
            }
        } else {
            val ids = LinkedHashSet<String>()
            remote.interfaces.forEach { ids += it.interfaceId }
            local.contracts.keys.forEach { id -> if (privateProviders(id).isNotEmpty() || privateDefiners(id).isNotEmpty()) ids += id }
            for (id in ids) {
                val r = remote.interfaceById(id)
                val l = local.contracts[id]
                val privateProv = privateProviders(id)
                val involved = privateProv.isNotEmpty() || privateDefiners(id).isNotEmpty()
                val conflict = if (r != null && l != null && involved && !l.compatibleWith(r)) {
                    CatalogConflict(
                        id, r.version, l.version,
                        if (r.version != l.version) "contract_version_mismatch" else "contract_method_set_mismatch",
                    )
                } else null
                if (conflict != null) found += conflict
                val merge = conflict == null
                val remoteCands = r?.providers?.map { p ->
                    ProviderCandidate(
                        pluginId = p.pluginId, priority = p.priority, features = p.features,
                        version = remote.plugin(p.pluginId)?.version ?: 0,
                        standard = true, externalPreferred = false, available = p.available, enabled = p.enabled,
                    )
                } ?: emptyList()
                val remoteIds = remoteCands.map { it.pluginId }.toSet()
                val localCands = if (merge) privateProv.filter { it.pluginId !in remoteIds }.map { it.candidate(id, standard = false) } else emptyList()
                // HAL's `isDefault` provider leads; the rest keep HAL's reported order.
                val firstUsable = r?.providers?.firstOrNull { it.isDefault && it.enabled && it.available }?.pluginId
                val userOrder = (listOfNotNull(firstUsable) + (r?.providers?.map { it.pluginId } ?: emptyList())).distinct()
                // HAL's methods/features are a filtered view: for a merged interface the local contract adds what HAL hid.
                val useLocal = merge && l != null && (involved || r == null)
                val methods = (r?.methods ?: emptyList()).toSet() + (if (useLocal || r == null) l!!.methods else emptyList())
                val feats = LinkedHashMap<String, List<String>>()
                (r?.features ?: emptyMap()).forEach { (k, v) -> feats[k] = v }
                if (useLocal || r == null) l!!.features.forEach { (k, v) -> feats[k] = ((feats[k] ?: emptyList()) + v).distinct() }
                val contractSide = Triple(r?.version ?: l!!.version, methods, feats as Map<String, List<String>>)
                views[id] = IfaceView(
                    id, contractSide.first, contractSide.second, contractSide.third,
                    remoteCands + localCands, userOrder, localCands.map { it.pluginId }.toSet(), r, if (useLocal) l else null, conflict,
                )
            }
        }
        ifaces = views
        conflicts = found
        methodToIface = buildMap { views.values.forEach { v -> v.methods.forEach { putIfAbsent(it, v.interfaceId) } } }
    }

    /** Private local plugins that are candidates for [interfaceId]: HAL is authoritative for ids it knows. */
    private fun privateProviders(interfaceId: String): List<LocalPlugin> =
        local.providersOf(interfaceId).filter { !it.shared && remote?.plugin(it.pluginId) == null }

    private fun privateDefiners(interfaceId: String): List<LocalPlugin> =
        local.definersOf(interfaceId).filter { !it.shared && remote?.plugin(it.pluginId) == null }

    fun interfaceOf(method: String): String? = methodToIface[method]

    /**
     * The local SHARED plugin [pluginId] when HAL's active implementation of it is this app's own component
     * (same `sourceId`; when both sides know the build, the same `buildVersionCode` = same implementation
     * generation). Null otherwise, including legacy HAL without `implementation`.
     */
    fun ours(pluginId: String): LocalPlugin? {
        val impl = remote?.plugin(pluginId)?.implementation ?: return null
        val sid = impl.sourceId ?: return null
        val lp = local.plugin(pluginId) ?: return null
        if (!lp.shared || lp.entry.sourceId != sid) return null
        val a = impl.buildVersionCode
        val b = lp.entry.buildVersionCode
        if (a != null && b != null && a != b) return null
        return lp
    }

    /**
     * Whether the implementation named by an event ([sourceId], and [buildVersionCode] when both sides know it) is
     * this app's own SHARED instance of [pluginId]. Reads the local catalog only, never the remote one.
     */
    fun isOwnCopy(pluginId: String, sourceId: String, buildVersionCode: Long?): Boolean {
        val lp = local.plugin(pluginId) ?: return false
        if (!lp.shared || lp.entry.sourceId != sourceId) return false
        val b = lp.entry.buildVersionCode
        return buildVersionCode == null || b == null || buildVersionCode == b
    }

    /** The events the host delivers for one local plugin; see [localEmitters]. */
    class Emitter(val pluginId: String, val events: Set<String>)

    /**
     * Local plugins whose events the host delivers, with the events it delivers for each. Offline: all of them.
     * Online: PRIVATE plugins with everything they declare, and SHARED plugins HAL runs from here ([ours]) with
     * only the events HAL lists for this session, like methods. An own SHARED event HAL hides (token permission,
     * experimental gating) must not reach the app through the local leg either, and [acceptRemoteEvent][HybridRouter.acceptRemoteEvent]
     * uses this same set, so an event the local leg does not deliver is never dropped as a duplicate.
     */
    val localEmitters: List<Emitter> by lazy {
        if (remote == null) local.plugins.map { Emitter(it.pluginId, it.events) }
        else local.plugins.mapNotNull { p ->
            when {
                !p.shared -> Emitter(p.pluginId, p.events)
                ours(p.pluginId) != null -> Emitter(p.pluginId, p.events.intersect(listedEvents(p.pluginId)))
                else -> null
            }
        }
    }

    private val emittersById: Map<String, Emitter> by lazy { localEmitters.associateBy { it.pluginId } }

    /** Whether the host itself delivers an event [name] of [pluginId] (the local leg), as opposed to HAL alone. */
    fun deliversLocally(pluginId: String, name: String): Boolean = emittersById[pluginId]?.events?.contains(name) == true

    /**
     * Events HAL lists for the plugin: its own `events` plus the events of the interfaces it provides or defines
     * (`providesInterfaces` / `definesInterfaces` already name only the interfaces this session sees).
     */
    private fun listedEvents(pluginId: String): Set<String> {
        val rp = remote?.plugin(pluginId) ?: return emptySet()
        val out = HashSet(rp.eventSet)
        (rp.providesInterfaces + rp.definesInterfaces).forEach { id -> remote.interfaceById(id)?.let { out += it.eventSet } }
        return out
    }

    private fun LocalPlugin.candidate(interfaceId: String, standard: Boolean): ProviderCandidate {
        val binding = entry.interfaces.first { it.interfaceId == interfaceId }
        return ProviderCandidate(
            pluginId = pluginId, priority = binding.priority, features = binding.features, version = entry.version,
            standard = standard, externalPreferred = false, available = entry.available, enabled = true,
        )
    }

    companion object {
        fun build(remoteJson: String?, local: LocalCatalog?, online: Boolean): RoutingContext {
            val remote = if (online) RemoteCatalog.parse(remoteJson) else null
            return RoutingContext(remote, LocalIndex(local))
        }
    }
}
