package dev.duma.android.hal.routing

/**
 * One plugin offering an interface, as seen by provider routing (plan section 6).
 */
data class ProviderCandidate(
    val pluginId: String,
    val priority: Int,
    val features: List<String>,
    val version: Int,
    /** Slot has any BUILT_IN or EXTERNAL candidate (plan section 6 grouping). */
    val standard: Boolean,
    /** Legacy "external over built-in": slot has EXTERNAL and no BUILT_IN candidate. */
    val externalPreferred: Boolean,
    val available: Boolean,
    val enabled: Boolean,
    val authorized: Boolean = true,
) {
    /** Can a call be routed here right now. */
    val usable: Boolean get() = available && enabled && authorized
}

/** Outcome of [ProviderResolver.resolve]. */
sealed class ProviderResolution {
    /** [provider] was chosen; [ordered] is the full usable list, best first. */
    data class Resolved(val provider: ProviderCandidate, val ordered: List<ProviderCandidate>) : ProviderResolution()

    /** Nothing can serve the call; [message] is suitable for an error response. */
    data class Unavailable(val message: String) : ProviderResolution()
}

/** Shared provider ordering and selection for HAL Service and the client SDK (plan section 6). */
object ProviderResolver {
    /** Usable providers only, best first. */
    fun order(candidates: Collection<ProviderCandidate>, userOrder: List<String>): List<ProviderCandidate> =
        candidates.filter { it.usable }.sortedWith(comparator(userOrder))

    /**
     * Total order over ALL candidates (so dashboards can list unusable ones too): user order index
     * (unlisted last), standard group first, priority desc, externalPreferred first, version desc, pluginId asc.
     */
    fun comparator(userOrder: List<String>): Comparator<ProviderCandidate> {
        val index = HashMap<String, Int>()
        userOrder.forEachIndexed { i, id -> index.putIfAbsent(id, i) }
        fun rank(id: String): Int = index[id] ?: Int.MAX_VALUE
        return compareBy<ProviderCandidate> { rank(it.pluginId) }
            .thenByDescending { it.standard }
            .thenByDescending { it.priority }
            .thenByDescending { it.externalPreferred }
            .thenByDescending { it.version }
            .thenBy { it.pluginId }
    }

    /**
     * Chooses a provider. An explicit id restricts routing to that provider alone. With [requiredFeature] the
     * first usable provider advertising it wins, otherwise the first usable one (the caller then reports the
     * missing feature, as `PluginRegistry.executeInterface` does today).
     */
    fun resolve(
        candidates: Collection<ProviderCandidate>,
        userOrder: List<String>,
        explicitProviderId: String?,
        requiredFeature: String?,
    ): ProviderResolution {
        if (explicitProviderId != null) {
            val c = candidates.firstOrNull { it.pluginId == explicitProviderId }
                ?: return ProviderResolution.Unavailable("Provider '$explicitProviderId' is not known for this interface")
            if (!c.usable) {
                val why = when {
                    !c.available -> "not available"
                    !c.enabled -> "disabled"
                    else -> "not authorized"
                }
                return ProviderResolution.Unavailable("Provider '$explicitProviderId' is $why")
            }
            return ProviderResolution.Resolved(c, listOf(c))
        }
        val ordered = order(candidates, userOrder)
        if (ordered.isEmpty()) return ProviderResolution.Unavailable("No available provider for this interface")
        val pick = requiredFeature?.let { f -> ordered.firstOrNull { f in it.features } } ?: ordered.first()
        return ProviderResolution.Resolved(pick, ordered)
    }
}
