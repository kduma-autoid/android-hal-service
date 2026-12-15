package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginEntry
import kotlinx.serialization.json.JsonObject

/** An `InterfaceContract` known to the embedded runtime. */
internal class LocalContract(
    val interfaceId: String,
    val version: Int,
    val methods: List<String>,
    val events: List<String>,
    val features: Map<String, List<String>>,
    val raw: JsonObject,
) {
    /**
     * Compatible when the version is equal and every method HAL lists is known here (plan section 12: only
     * compatible definitions are merged). HAL's list is a FILTERED view (token permissions, super and
     * experimental gating), so the local contract may legitimately declare more; a remote method the local
     * contract lacks is a real mismatch.
     */
    fun compatibleWith(r: RemoteInterface): Boolean = version == r.version && methods.containsAll(r.methods)

    companion object {
        fun parse(o: JsonObject, fallbackId: String? = null): LocalContract? {
            val id = o.str("interfaceId") ?: fallbackId ?: return null
            val features = LinkedHashMap<String, List<String>>()
            o.objects("features").forEach { f -> f.str("key")?.let { features[it] = f.strings("methods") } }
            return LocalContract(id, o.int("version") ?: 1, o.names("methods"), o.names("events"), features, o)
        }
    }
}

/** A local plugin with the facts routing needs, extracted once from its entry. */
internal class LocalPlugin(
    val entry: LocalPluginEntry,
    val capabilities: List<String>,
    val methods: Set<String>,
    /** Declared events plus the events of every interface this plugin provides or defines. */
    val events: Set<String>,
    val descriptor: JsonObject?,
) {
    val pluginId: String get() = entry.pluginId
    val shared: Boolean get() = entry.shared
    val providedInterfaces: List<String> get() = entry.interfaces.map { it.interfaceId }

    /** Whether this plugin can emit an event named [name] (declared, or part of an interface it serves). */
    fun canEmit(name: String): Boolean = name in events
}

/**
 * Parsed view of a [LocalCatalog]. Built once per catalog instance by [RoutingContext]; descriptor JSON is
 * parsed tolerantly and the entry's own lists are the fallback when it is missing or broken.
 */
internal class LocalIndex(val catalog: LocalCatalog?) {
    val contracts: Map<String, LocalContract>
    val plugins: List<LocalPlugin>
    private val byId: Map<String, LocalPlugin>
    private val capabilityToPlugin = HashMap<String, LocalPlugin>()
    private val declaredMethodToPlugin = HashMap<String, LocalPlugin>()

    init {
        val cat = catalog ?: LocalCatalog()
        val contractMap = LinkedHashMap<String, LocalContract>()
        cat.interfaceContracts.forEach { (id, json) -> parseObject(json)?.let { o -> LocalContract.parse(o, id)?.let { contractMap[id] = it } } }
        val descriptors = cat.plugins.associate { it.pluginId to parseObject(it.descriptorJson) }
        // A defining plugin's descriptor carries the contract even when the catalog map omits it.
        descriptors.values.forEach { d -> d?.objects("definesInterfaces")?.forEach { c -> LocalContract.parse(c)?.let { contractMap.putIfAbsent(it.interfaceId, it) } } }
        contracts = contractMap
        plugins = cat.plugins.map { e ->
            val d = descriptors[e.pluginId]
            val groups = d?.objects("groups") ?: emptyList()
            val declaredEvents = e.events + (d?.names("events") ?: emptyList()) + groups.flatMap { it.names("events") }
            val interfaceEvents = (e.interfaces.map { it.interfaceId } + e.definedInterfaces).distinct()
                .flatMap { contractMap[it]?.events ?: emptyList() }
            LocalPlugin(
                entry = e,
                capabilities = d?.strings("capabilities") ?: emptyList(),
                methods = (e.methods + (d?.names("methods") ?: emptyList()) + groups.flatMap { it.names("methods") }).toSet(),
                events = (declaredEvents + interfaceEvents).toSet(),
                descriptor = d,
            )
        }
        byId = plugins.associateBy { it.pluginId }
        plugins.forEach { p ->
            p.capabilities.forEach { capabilityToPlugin.putIfAbsent(it, p) }
            p.methods.forEach { declaredMethodToPlugin.putIfAbsent(it, p) }
        }
    }

    fun plugin(pluginId: String): LocalPlugin? = byId[pluginId]

    /** Native owner: declared method first (exact), else capability prefix on whole segments, longest first. */
    fun nativeOwner(method: String): LocalPlugin? {
        declaredMethodToPlugin[method]?.let { return it }
        val parts = method.split('.')
        for (i in parts.size - 1 downTo 1) {
            capabilityToPlugin[parts.subList(0, i).joinToString(".")]?.let { return it }
        }
        return null
    }

    fun providersOf(interfaceId: String): List<LocalPlugin> = plugins.filter { p -> p.entry.interfaces.any { it.interfaceId == interfaceId } }

    fun definersOf(interfaceId: String): List<LocalPlugin> = plugins.filter { interfaceId in it.entry.definedInterfaces || it.descriptor?.objects("definesInterfaces")?.any { c -> c.str("interfaceId") == interfaceId } == true }
}
