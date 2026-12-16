package dev.duma.android.hal.client.routing

import dev.duma.android.hal.routing.PluginSource
import kotlinx.serialization.json.JsonObject

/**
 * Which implementation of a plugin HAL runs (`implementation` of a `system.describe` plugin entry,
 * plan section 12). Absent on legacy HAL versions, which never run app-embedded copies: such a plugin
 * is "not ours".
 */
data class RemoteImplementation(
    /** Wire name as reported (`built_in`, `external`, `app_embedded`, or something newer). */
    val sourceName: String?,
    val sourceId: String?,
    val packageName: String?,
    val buildVersionCode: Long?,
    val buildVersionName: String?,
) {
    val source: PluginSource? get() = PluginSource.fromWire(sourceName)
}

data class RemotePlugin(
    val pluginId: String,
    val name: String?,
    val version: Int,
    val capabilities: List<String>,
    /** Declared methods (flat `methods` or `groups[].methods`); permission filtering may hide some. */
    val methods: List<String>,
    val events: List<String>,
    val providesInterfaces: List<String>,
    val definesInterfaces: List<String>,
    val implementation: RemoteImplementation?,
    /** The entry exactly as HAL sent it; the merger forwards it, adding only its own annotations. */
    val raw: JsonObject,
) {
    /**
     * [methods] as a set, built from the same flat + `groups[]` merge. HAL's list is what this session may see
     * (token permissions, super and experimental gating), so membership here is "HAL lists it for me".
     */
    val methodSet: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { methods.toSet() }

    /** [events] as a set; same filtered view as [methodSet]. */
    val eventSet: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { events.toSet() }
}

data class RemoteProvider(
    val pluginId: String,
    val source: String?,
    val priority: Int,
    val isDefault: Boolean,
    val enabled: Boolean,
    /** HAL hides unavailable providers from `interfaces[].providers`, so a missing flag means available. */
    val available: Boolean,
    val features: List<String>,
    val raw: JsonObject,
)

data class RemoteInterface(
    val interfaceId: String,
    val version: Int,
    val methods: List<String>,
    val events: List<String>,
    /** feature key -> methods gated by it. */
    val features: Map<String, List<String>>,
    /** In the order HAL reports them (best first, `isDefault` marks the first usable one). */
    val providers: List<RemoteProvider>,
    val raw: JsonObject,
) {
    /** The methods HAL lists for this session (a filtered view of the contract), as a set. */
    val methodSet: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { methods.toSet() }

    /** Whether a pin may require a grant specific to the full request name. */
    internal fun needsPinAuthorization(method: String): Boolean {
        val descriptor = raw.objects("methods").firstOrNull { it.str("name") == method }
        return raw.bool("experimental") == true ||
            descriptor?.bool("experimental") == true ||
            descriptor?.bool("superRequired") == true
    }

    /** The events HAL lists for this session, as a set. */
    val eventSet: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { events.toSet() }
}

/**
 * Immutable, parsed `system.describe` body of HAL Service. The parser ignores unknown fields and
 * tolerates missing ones (an older HAL without `implementation`, no `interfaces`, ...).
 */
class RemoteCatalog private constructor(
    val plugins: List<RemotePlugin>,
    val interfaces: List<RemoteInterface>,
) {
    private val pluginsById: Map<String, RemotePlugin> = plugins.associateBy { it.pluginId }
    private val interfacesById: Map<String, RemoteInterface> = interfaces.associateBy { it.interfaceId }
    private val methodToInterface: Map<String, String> = buildMap {
        interfaces.forEach { i -> i.methods.forEach { putIfAbsent(it, i.interfaceId) } }
    }
    private val capabilityToPlugin: Map<String, RemotePlugin> = buildMap {
        plugins.forEach { p -> p.capabilities.forEach { putIfAbsent(it, p) } }
    }
    private val declaredMethodToPlugin: Map<String, RemotePlugin> = buildMap {
        plugins.forEach { p -> p.methods.forEach { putIfAbsent(it, p) } }
    }

    fun plugin(pluginId: String): RemotePlugin? = pluginsById[pluginId]
    fun interfaceById(interfaceId: String): RemoteInterface? = interfacesById[interfaceId]

    /** The interface whose contract declares [method], or null (native method or unknown). */
    fun interfaceOf(method: String): String? = methodToInterface[method]

    /**
     * Owner of a native method, mirroring `PluginRegistry.findForMethod`: the capability that is a prefix on
     * whole dot segments (longest first). Falls back to the plugin that declares the method, which also covers
     * descriptors without capabilities. The catalog is permission-filtered, so a method may be absent from
     * [RemotePlugin.methods] while its plugin is still the owner.
     */
    fun nativeOwner(method: String): RemotePlugin? {
        val parts = method.split('.')
        for (i in parts.size - 1 downTo 1) {
            capabilityToPlugin[parts.subList(0, i).joinToString(".")]?.let { return it }
        }
        return declaredMethodToPlugin[method]
    }

    companion object {
        /** Null when [json] is not a JSON object (nothing usable). */
        fun parse(json: String?): RemoteCatalog? {
            val root = parseObject(json) ?: return null
            return RemoteCatalog(
                plugins = root.objects("plugins").mapNotNull(::plugin),
                interfaces = root.objects("interfaces").mapNotNull(::iface),
            )
        }

        private fun plugin(o: JsonObject): RemotePlugin? {
            val id = o.str("pluginId") ?: return null
            val groups = o.objects("groups")
            val impl = o.obj("implementation")?.let {
                RemoteImplementation(it.str("source"), it.str("sourceId"), it.str("packageName"), it.long("buildVersionCode"), it.str("buildVersionName"))
            }
            return RemotePlugin(
                pluginId = id,
                name = o.str("name"),
                version = o.int("version") ?: 0,
                capabilities = o.strings("capabilities"),
                methods = (o.names("methods") + groups.flatMap { it.names("methods") }).distinct(),
                events = (o.names("events") + groups.flatMap { it.names("events") }).distinct(),
                providesInterfaces = o.strings("providesInterfaces"),
                definesInterfaces = o.strings("definesInterfaces"),
                implementation = impl,
                raw = o,
            )
        }

        private fun iface(o: JsonObject): RemoteInterface? {
            val id = o.str("interfaceId") ?: return null
            val features = LinkedHashMap<String, List<String>>()
            o.objects("features").forEach { f -> f.str("key")?.let { features[it] = f.strings("methods") } }
            return RemoteInterface(
                interfaceId = id,
                version = o.int("version") ?: 1,
                methods = o.names("methods"),
                events = o.names("events"),
                features = features,
                providers = o.objects("providers").mapNotNull { p ->
                    val pid = p.str("pluginId") ?: return@mapNotNull null
                    RemoteProvider(
                        pluginId = pid,
                        source = p.str("source"),
                        priority = p.int("priority") ?: 0,
                        isDefault = p.bool("isDefault") ?: false,
                        enabled = p.bool("enabled") ?: true,
                        available = p.bool("available") ?: true,
                        features = p.strings("features"),
                        raw = p,
                    )
                },
                raw = o,
            )
        }
    }
}
