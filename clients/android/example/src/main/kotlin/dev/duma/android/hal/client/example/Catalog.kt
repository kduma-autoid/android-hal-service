package dev.duma.android.hal.client.example

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** The active implementation of a plugin (`implementation` object of `system.describe`, plan section 3). */
data class ImplementationInfo(
    val source: String?,
    val sourceId: String?,
    val packageName: String?,
    val buildVersionCode: Long?,
    val buildVersionName: String?,
)

data class PluginRow(
    val pluginId: String,
    val name: String,
    val version: Int?,
    val implementation: ImplementationInfo?,
    /** True when this app has its own copy of the plugin (the merged catalog marks it `local`). */
    val local: Boolean,
    val available: Boolean?,
    val interfaces: List<String>,
)

data class ProviderRow(
    val pluginId: String,
    val source: String?,
    val isDefault: Boolean,
    val enabled: Boolean,
    val available: Boolean,
    val features: List<String>,
)

data class InterfaceRow(val interfaceId: String, val providers: List<ProviderRow>) {
    val defaultProvider: String? get() = providers.firstOrNull { it.isDefault }?.pluginId
}

data class ConflictRow(val interfaceId: String, val reason: String, val message: String)

/** What the UI shows of a `system.describe` result (the merged catalog of the Kotlin client). */
data class CatalogView(
    /** `online`/`offline` of the merged catalog; null when the client has no embedded runtime (plain HAL body). */
    val online: Boolean?,
    val plugins: List<PluginRow>,
    val interfaces: List<InterfaceRow>,
    val conflicts: List<ConflictRow>,
) {
    fun plugin(pluginId: String): PluginRow? = plugins.firstOrNull { it.pluginId == pluginId }
    fun providersOf(interfaceId: String): List<ProviderRow> = interfaces.firstOrNull { it.interfaceId == interfaceId }?.providers.orEmpty()
}

object CatalogParser {
    private val json = Json { isLenient = true }

    /** Null when [body] is not a JSON object. Unknown or missing fields are tolerated (the format grows). */
    fun parse(body: String?): CatalogView? {
        val root = try {
            json.parseToJsonElement(body ?: return null) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        return CatalogView(
            online = root.str("mode")?.let { it == "online" },
            plugins = root.objects("plugins").mapNotNull(::plugin),
            interfaces = root.objects("interfaces").mapNotNull(::iface),
            conflicts = root.objects("conflicts").map {
                ConflictRow(it.str("interfaceId").orEmpty(), it.str("reason").orEmpty(), it.str("message").orEmpty())
            },
        )
    }

    private fun plugin(o: JsonObject): PluginRow? {
        val id = o.str("pluginId") ?: return null
        val impl = (o["implementation"] as? JsonObject)?.let {
            ImplementationInfo(it.str("source"), it.str("sourceId"), it.str("packageName"), it.long("buildVersionCode"), it.str("buildVersionName"))
        }
        return PluginRow(
            pluginId = id,
            name = o.str("name") ?: id,
            version = o.int("version"),
            implementation = impl,
            local = o.bool("local") ?: false,
            available = o.bool("available"),
            interfaces = o.strings("providesInterfaces"),
        )
    }

    private fun iface(o: JsonObject): InterfaceRow? {
        val id = o.str("interfaceId") ?: return null
        return InterfaceRow(
            id,
            o.objects("providers").mapNotNull { p ->
                ProviderRow(
                    pluginId = p.str("pluginId") ?: return@mapNotNull null,
                    source = p.str("source"),
                    isDefault = p.bool("isDefault") ?: false,
                    enabled = p.bool("enabled") ?: true,
                    available = p.bool("available") ?: true,
                    features = p.strings("features"),
                )
            },
        )
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}

/**
 * Turns two consecutive catalogs into the lines of the change log: which implementation of a plugin became active,
 * who the default provider of an interface is now, which plugins/providers appeared or went away. This is what
 * makes plan section 18.4 (steps 6 to 14) visible while apps and bundles are installed and removed.
 */
object CatalogDiff {
    fun describe(old: CatalogView, new: CatalogView): List<String> = buildList {
        val oldIds = old.plugins.map { it.pluginId }.toSet()
        val newIds = new.plugins.map { it.pluginId }.toSet()
        (newIds - oldIds).sorted().forEach { add("Plugin appeared: $it (${new.plugin(it)?.implementation.label()})") }
        (oldIds - newIds).sorted().forEach { add("Plugin disappeared: $it") }
        for (id in newIds.intersect(oldIds).sorted()) {
            val before = old.plugin(id)?.implementation
            val after = new.plugin(id)?.implementation
            if (before?.sourceId != after?.sourceId || before?.buildVersionCode != after?.buildVersionCode) {
                add("Active implementation of $id: ${before.label()} -> ${after.label()}")
            }
        }
        val interfaceIds = (old.interfaces.map { it.interfaceId } + new.interfaces.map { it.interfaceId }).distinct().sorted()
        for (id in interfaceIds) {
            val before = old.interfaces.firstOrNull { it.interfaceId == id }
            val after = new.interfaces.firstOrNull { it.interfaceId == id }
            if (before == null) add("Interface appeared: $id")
            else if (after == null) add("Interface disappeared: $id")
            else {
                val b = before.providers.map { it.pluginId }
                val a = after.providers.map { it.pluginId }
                if (b.toSet() != a.toSet()) add("Providers of $id: ${b.sorted()} -> ${a.sorted()}")
                if (before.defaultProvider != after.defaultProvider) {
                    add("Default provider of $id: ${before.defaultProvider ?: "none"} -> ${after.defaultProvider ?: "none"}")
                }
            }
        }
        if (old.online != new.online && old.online != null && new.online != null) {
            add(if (new.online) "HAL Service reachable (online catalog)" else "HAL Service unreachable (offline, local catalog only)")
        }
        val oldConflicts = old.conflicts.map { it.interfaceId to it.reason }.toSet()
        new.conflicts.filter { (it.interfaceId to it.reason) !in oldConflicts }.forEach { add("Conflict: ${it.message}") }
    }

    private fun ImplementationInfo?.label(): String =
        if (this == null) "none"
        else "${source ?: "?"} ${sourceId ?: "?"}" + (buildVersionCode?.let { " build $it" } ?: "")
}
