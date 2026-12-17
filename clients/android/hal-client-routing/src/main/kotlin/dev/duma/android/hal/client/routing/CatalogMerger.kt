package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.routing.PluginSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * An interface whose contract differs between HAL and this app's embedded plugins and therefore cannot be
 * merged (plan section 12). [reason] is `contract_version_mismatch` or `contract_method_set_mismatch`.
 */
data class CatalogConflict(
    val interfaceId: String,
    val remoteVersion: Int?,
    val localVersion: Int?,
    val reason: String,
) {
    val message: String
        get() = "Interface '$interfaceId': HAL contract v$remoteVersion and local contract v$localVersion are incompatible ($reason)"
}

/** [json] has the shape of `system.describe` (`plugins`, `interfaces`) plus `mode` and, when non-empty, `conflicts`. */
data class MergedCatalog(val json: String, val conflicts: List<CatalogConflict>)

/**
 * The shared device catalog of plan section 12, as a pure function of the inputs.
 *
 * Rules:
 * - **Online** (CONNECTED + AUTHENTICATED + parsable [remoteDescribeJson]): HAL's catalog is the base and keeps
 *   HAL's permission filtering. Exactly one entry per `pluginId`: HAL's entry (forwarded as sent, plus
 *   `"local": true` when HAL's active implementation is this app's own component); local PRIVATE plugins HAL
 *   does not know are added with `implementation.source = "app_embedded"` and `"local": true`. Local SHARED
 *   plugins appear only through HAL's entry: when HAL lists none, HAL does not serve them.
 * - **Interfaces**: one entry per `interfaceId`. When HAL and a local private provider/definer carry the same
 *   contract (same version, every HAL-visible method known locally) the providers are HAL's list plus the app-only ones, in the order
 *   [HybridRouter] resolves them (HAL's order first, app-only after), and `isDefault` marks the provider an
 *   unpinned call would reach. HAL's `methods` are a filtered view (permissions, super, experimental), so the
 *   merged interface lists the union of HAL's visible methods and the local contract's. Interfaces only HAL
 *   knows stay exactly as HAL lists them. Contracts that differ are *not* advertised: they are reported in `conflicts`
 *   (also in the JSON) and the interface is removed from `interfaces` and from plugins' `providesInterfaces` /
 *   `definesInterfaces`; calls still route to HAL. Interfaces only a local private plugin knows are added.
 * - **Offline** (anything else): only the local catalog, every local plugin, `implementation.source = "app_embedded"`.
 *   Unavailable local providers are not listed (HAL hides unavailable ones too); unavailable local plugins keep
 *   their entry with `"available": false`.
 */
object CatalogMerger {
    @JvmStatic
    fun merge(remoteDescribeJson: String?, local: LocalCatalog, routing: RoutingState, summary: Boolean = false): MergedCatalog {
        val online = routing.isOnlineAuthorized() && remoteDescribeJson != null
        val ctx = RoutingContext.build(remoteDescribeJson, local, online)
        val conflicted = ctx.conflicts.map { it.interfaceId }.toSet()

        val plugins = buildJsonArray {
            val remote = ctx.remote
            if (remote != null) {
                remote.plugins.forEach { add(remotePlugin(it, ctx, conflicted)) }
                ctx.local.plugins.filter { !it.shared && remote.plugin(it.pluginId) == null }.forEach { add(localPlugin(it, conflicted)) }
            } else {
                ctx.local.plugins.forEach { add(localPlugin(it, conflicted)) }
            }
        }
        val interfaces = buildJsonArray {
            ctx.ifaces.values.filter { it.interfaceId !in conflicted }.forEach { add(iface(it, ctx)) }
        }
        val root = buildJsonObject {
            put("schemaVersion", 1)
            put("detail", if (summary) "summary" else "full")
            put("mode", if (ctx.online) "online" else "offline")
            put("plugins", if (summary) summarize(plugins) else plugins)
            put("interfaces", if (summary) summarize(interfaces) else interfaces)
            if (ctx.conflicts.isNotEmpty()) {
                put("conflicts", buildJsonArray {
                    ctx.conflicts.forEach { c ->
                        add(buildJsonObject {
                            put("interfaceId", c.interfaceId)
                            put("reason", c.reason)
                            c.remoteVersion?.let { put("remoteVersion", it) }
                            c.localVersion?.let { put("localVersion", it) }
                            put("message", c.message)
                        })
                    }
                })
            }
        }
        return MergedCatalog(root.toString(), ctx.conflicts)
    }

    private val detailKeys = setOf("inputs", "outputs", "payload", "examples", "errors", "models")

    private fun summarize(value: JsonElement): JsonElement = when (value) {
        is JsonArray -> JsonArray(value.map(::summarize))
        is JsonObject -> JsonObject(value.filterKeys { it !in detailKeys }.mapValues { summarize(it.value) })
        else -> value
    }

    private fun remotePlugin(p: RemotePlugin, ctx: RoutingContext, conflicted: Set<String>): JsonObject {
        val m = LinkedHashMap<String, JsonElement>(p.raw)
        for (key in listOf("providesInterfaces", "definesInterfaces")) {
            val list = p.raw.strings(key).filter { it !in conflicted }
            if (p.raw.containsKey(key)) if (list.isEmpty()) m.remove(key) else m[key] = strings(list)
        }
        if (ctx.ours(p.pluginId) != null) m["local"] = JsonPrimitive(true)
        return JsonObject(m)
    }

    private fun localPlugin(p: LocalPlugin, conflicted: Set<String>): JsonObject = buildJsonObject {
        val d = p.descriptor
        val e = p.entry
        put("pluginId", p.pluginId)
        put("name", d?.str("name") ?: p.pluginId)
        d?.str("description")?.let { put("description", it) }
        put("version", e.version)
        d?.bool("experimental")?.takeIf { it }?.let { put("experimental", true) }
        put("capabilities", strings(p.capabilities))
        put("implementation", buildJsonObject {
            put("source", PluginSource.APP_EMBEDDED.wireName)
            e.sourceId?.let {
                put("sourceId", it)
                it.substringBefore('/', "").takeIf { pkg -> pkg.isNotEmpty() }?.let { pkg -> put("packageName", pkg) }
            }
            e.buildVersionCode?.let { put("buildVersionCode", it) }
            e.buildVersionName?.let { put("buildVersionName", it) }
        })
        val provides = p.providedInterfaces.filter { it !in conflicted }
        if (provides.isNotEmpty()) put("providesInterfaces", strings(provides))
        val defines = e.definedInterfaces.filter { it !in conflicted }
        if (defines.isNotEmpty()) put("definesInterfaces", strings(defines))
        d?.get("models")?.let { put("models", it) }
        val groups = d?.arr("groups")
        put("groups", groups ?: buildJsonArray {
            add(buildJsonObject {
                put("methods", named(e.methods))
                put("events", named(e.events))
            })
        })
        put("available", e.available)
        put("local", true)
    }

    private fun iface(view: IfaceView, ctx: RoutingContext): JsonObject {
        val base = view.remote?.raw ?: view.local!!.raw
        val m = LinkedHashMap<String, JsonElement>(base)
        m["kind"] = JsonPrimitive("interface")
        m["interfaceId"] = JsonPrimitive(view.interfaceId)
        m["version"] = JsonPrimitive(view.version)
        // Compatible interface with a local provider: HAL's (filtered) methods plus those only the local contract declares.
        view.local?.takeIf { view.remote != null }?.let { l ->
            val have = view.remote!!.methods.toSet()
            val extra = l.raw.objects("methods").filter { it.str("name") !in have }
            if (extra.isNotEmpty()) m["methods"] = JsonArray((view.remote.raw.arr("methods") ?: JsonArray(emptyList())) + extra)
            val keys = view.remote.features.keys
            val extraFeatures = l.raw.objects("features").filter { it.str("key") !in keys }
            if (extraFeatures.isNotEmpty()) m["features"] = JsonArray((view.remote.raw.arr("features") ?: JsonArray(emptyList())) + extraFeatures)
        }
        val default = view.defaultProvider()?.pluginId
        val remoteProviders = view.remote?.providers?.associateBy { it.pluginId } ?: emptyMap()
        val providers = buildJsonArray {
            for (c in view.listing()) {
                val isLocalOnly = c.pluginId in view.localOnlyIds
                if (isLocalOnly && !c.available) continue
                val own = if (isLocalOnly) JsonObject(emptyMap()) else remoteProviders[c.pluginId]?.raw ?: JsonObject(emptyMap())
                val o = LinkedHashMap<String, JsonElement>(own)
                o["pluginId"] = JsonPrimitive(c.pluginId)
                if (isLocalOnly) {
                    o["source"] = JsonPrimitive(PluginSource.APP_EMBEDDED.wireName)
                    o["priority"] = JsonPrimitive(c.priority)
                    o["enabled"] = JsonPrimitive(true)
                    o["features"] = strings(c.features)
                }
                o["isDefault"] = JsonPrimitive(c.pluginId == default)
                if (isLocalOnly || ctx.ours(c.pluginId) != null) o["local"] = JsonPrimitive(true)
                add(JsonObject(o))
            }
        }
        m["providers"] = providers
        return JsonObject(m)
    }

    private fun strings(l: List<String>): JsonArray = JsonArray(l.map { JsonPrimitive(it) })
    private fun named(l: List<String>): JsonArray = JsonArray(l.map { buildJsonObject { put("name", it) } })
}
