package dev.duma.android.hal.routing

/**
 * Picks the active implementation of one plugin id (plan section 5.2). Pure and deterministic: the result
 * depends only on the candidate set and the preference, never on discovery or connection order.
 */
object ImplementationSelector {
    private val ELIGIBLE_STATES = setOf(CandidateState.STANDBY, CandidateState.ACTIVATING, CandidateState.ACTIVE)

    /** Supported, contract-compatible, connectable and in a live state. */
    fun isEligible(c: PluginCandidate): Boolean =
        c.supported && c.contractCompatible && c.connectable && c.state in ELIGIBLE_STATES

    /**
     * Ranking order: preferred source, then build metadata before legacy, higher build code (legacy: higher
     * plugin version), source kind BUILT_IN < EXTERNAL < APP_EMBEDDED, then sourceId ascending.
     */
    fun comparator(preferredSourceId: String?): Comparator<PluginCandidate> =
        Comparator<PluginCandidate> { a, b ->
            val pa = preferredSourceId != null && a.sourceId == preferredSourceId
            val pb = preferredSourceId != null && b.sourceId == preferredSourceId
            if (pa != pb) return@Comparator if (pa) -1 else 1
            compareByVersion(a, b)
        }

    /** Version-only part of the ranking (everything after the preference), 0 = tie on version. */
    private fun compareByVersion(a: PluginCandidate, b: PluginCandidate): Int {
        val ma = a.buildVersionCode != null
        val mb = b.buildVersionCode != null
        if (ma != mb) return if (ma) -1 else 1
        val v = versionDiff(a, b)
        if (v != 0) return v
        val s = a.source.ordinal.compareTo(b.source.ordinal)
        if (s != 0) return s
        return a.sourceId.compareTo(b.sourceId)
    }

    /** Negative when [a] has the newer version. Assumes both have the same metadata-ness. */
    private fun versionDiff(a: PluginCandidate, b: PluginCandidate): Int =
        if (a.buildVersionCode != null && b.buildVersionCode != null) b.buildVersionCode.compareTo(a.buildVersionCode)
        else b.pluginVersion.compareTo(a.pluginVersion)

    /** Ranks the eligible candidates and explains the winner. */
    fun select(candidates: Collection<PluginCandidate>, preferredSourceId: String?): ImplementationSelection {
        val ranking = candidates.filter(::isEligible).sortedWith(comparator(preferredSourceId))
        val preferredUnavailable = preferredSourceId != null && ranking.none { it.sourceId == preferredSourceId }
        val winner = ranking.firstOrNull()
        val reason = when {
            winner == null -> SelectionReason.NONE
            preferredSourceId != null && winner.sourceId == preferredSourceId -> SelectionReason.PREFERRED
            ranking.size == 1 -> SelectionReason.ONLY_CANDIDATE
            else -> explain(winner, ranking[1])
        }
        return ImplementationSelection(winner, ranking, reason, preferredUnavailable)
    }

    private fun explain(winner: PluginCandidate, runnerUp: PluginCandidate): SelectionReason {
        val wm = winner.buildVersionCode != null
        val rm = runnerUp.buildVersionCode != null
        return when {
            wm && !rm -> SelectionReason.HAS_BUILD_METADATA
            versionDiff(winner, runnerUp) != 0 ->
                if (wm) SelectionReason.NEWEST_BUILD else SelectionReason.NEWEST_LEGACY_VERSION
            winner.source != runnerUp.source -> SelectionReason.SOURCE_PRIORITY
            else -> SelectionReason.SOURCE_ID_ORDER
        }
    }
}
