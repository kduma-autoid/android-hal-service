package dev.duma.android.hal.routing

/** A method name with an optional provider pin: `name@provider`. */
data class MethodSelector(val name: String, val providerId: String?) {
    companion object {
        /** Splits on the first `@`; an empty provider part means no pin. */
        fun parse(raw: String): MethodSelector {
            val at = raw.indexOf('@')
            if (at < 0) return MethodSelector(raw, null)
            return MethodSelector(raw.substring(0, at), raw.substring(at + 1).ifEmpty { null })
        }
    }
}

/** Event name matching, byte-for-byte the semantics of `EventBus.matchesPattern/matchesSubscription`. */
object EventPatterns {
    /** Exact, `prefix.*` or global `*`. */
    fun matchesPattern(pattern: String, name: String): Boolean = when {
        pattern == "*" -> true
        pattern.endsWith(".*") -> name.startsWith(pattern.dropLast(1))
        else -> pattern == name
    }

    /** `namePattern[@sourcePattern]`; a missing source matches any emitter. */
    fun matchesSubscription(subscription: String, name: String, source: String): Boolean {
        val at = subscription.indexOf('@')
        if (at < 0) return matchesPattern(subscription, name)
        return matchesPattern(subscription.substring(0, at), name) &&
            matchesPattern(subscription.substring(at + 1), source)
    }
}

/**
 * Local routing for the client SDK: exact method, else longest prefix on whole dot-separated segments,
 * else null (default remote route). Prefixes may be written `printer` or `printer.`.
 */
class LocalRouteTable(exact: Map<String, String>, prefixes: Map<String, String>) {
    private val exact: Map<String, String> = exact.toMap()
    private val prefixes: List<Pair<String, String>> =
        prefixes.map { (k, v) -> k.trimEnd('.') to v }
            .filter { it.first.isNotEmpty() }
            .sortedByDescending { it.first.length }

    /** Route target for [method], or null when nothing matches. */
    fun lookup(method: String): String? {
        exact[method]?.let { return it }
        for ((p, target) in prefixes) {
            if (method == p || (method.startsWith(p) && method.length > p.length && method[p.length] == '.')) return target
        }
        return null
    }
}
