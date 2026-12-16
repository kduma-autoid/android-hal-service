package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalInterfaceBinding
import dev.duma.android.hal.client.core.LocalPluginEntry
import dev.duma.android.hal.client.core.RoutingState

// --- HAL `system.describe` builders -------------------------------------------------------------

fun hplugin(
    id: String,
    capability: String = id,
    sourceId: String? = "builtin:$id",
    source: String = "built_in",
    build: Long? = null,
    version: Int = 1,
    methods: List<String> = listOf("$capability.run"),
    events: List<String> = emptyList(),
    provides: List<String> = emptyList(),
): String {
    val impl = if (sourceId == null) "" else
        ""","implementation":{"source":"$source","sourceId":"$sourceId"${build?.let { ""","buildVersionCode":$it""" } ?: ""}}"""
    val prov = if (provides.isEmpty()) "" else ""","providesInterfaces":[${provides.joinToString(",") { "\"$it\"" }}]"""
    return """{"pluginId":"$id","name":"$id","version":$version,"capabilities":["$capability"]$impl$prov,""" +
        """"groups":[{"methods":[${methods.joinToString(",") { """{"name":"$it","description":"d"}""" }}],""" +
        """"events":[${events.joinToString(",") { """{"name":"$it","description":"d"}""" }}]}]}"""
}

data class HP(
    val id: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val features: List<String> = emptyList(),
    val isDefault: Boolean = false,
    val source: String = "built_in",
)

fun hiface(
    id: String,
    methods: List<String>,
    providers: List<HP>,
    version: Int = 1,
    events: List<String> = emptyList(),
    features: Map<String, List<String>> = emptyMap(),
): String =
    """{"kind":"interface","interfaceId":"$id","version":$version,""" +
        """"features":[${features.entries.joinToString(",") { (k, v) -> """{"key":"$k","description":"d","methods":[${v.joinToString(",") { "\"$it\"" }}]}""" }}],""" +
        """"methods":[${methods.joinToString(",") { """{"name":"$it","description":"d"}""" }}],""" +
        """"events":[${events.joinToString(",") { """{"name":"$it","description":"d"}""" }}],""" +
        """"providers":[${providers.joinToString(",") { p ->
            """{"pluginId":"${p.id}","source":"${p.source}","priority":${p.priority},"isDefault":${p.isDefault},"enabled":${p.enabled},"features":[${p.features.joinToString(",") { "\"$it\"" }}]}"""
        }}]}"""

fun describe(plugins: List<String> = emptyList(), interfaces: List<String> = emptyList()) =
    """{"plugins":[${plugins.joinToString(",")}],"interfaces":[${interfaces.joinToString(",")}]}"""

// --- local catalog builders ---------------------------------------------------------------------

fun lcontract(
    id: String,
    methods: List<String>,
    version: Int = 1,
    events: List<String> = emptyList(),
    features: Map<String, List<String>> = emptyMap(),
): String =
    """{"interfaceId":"$id","version":$version,""" +
        """"methods":[${methods.joinToString(",") { """{"name":"$it","description":"d"}""" }}],""" +
        """"events":[${events.joinToString(",") { """{"name":"$it","description":"d"}""" }}],""" +
        """"features":[${features.entries.joinToString(",") { (k, v) -> """{"key":"$k","description":"d","methods":[${v.joinToString(",") { "\"$it\"" }}]}""" }}]}"""

fun lplugin(
    id: String,
    shared: Boolean = false,
    sourceId: String? = if (shared) "com.app/.Slot-$id" else null,
    available: Boolean = true,
    capability: String = id,
    methods: List<String> = listOf("$capability.run"),
    events: List<String> = emptyList(),
    interfaces: List<LocalInterfaceBinding> = emptyList(),
    defined: List<String> = emptyList(),
    build: Long? = null,
    released: Boolean = false,
    version: Int = 1,
    remoteLeased: Boolean = false,
) = LocalPluginEntry(
    pluginId = id, version = version, available = available, shared = shared, sourceId = sourceId,
    buildVersionCode = build, buildVersionName = build?.let { "v$it" },
    descriptorJson = """{"pluginId":"$id","name":"$id","version":$version,"capabilities":["$capability"]}""",
    methods = methods, events = events, interfaces = interfaces, definedInterfaces = defined, ownershipReleased = released, remoteLeased = remoteLeased,
)

fun bind(interfaceId: String, priority: Int = 0, vararg features: String) =
    LocalInterfaceBinding(interfaceId, priority, features.toList())

fun lcat(vararg plugins: LocalPluginEntry, contracts: Map<String, String> = emptyMap()) =
    LocalCatalog(plugins.toList(), contracts)

// --- routing state ------------------------------------------------------------------------------

fun online(remote: String, local: LocalCatalog?) =
    RoutingState(ConnectionState.CONNECTED, AuthState.AUTHENTICATED, remote, local)

fun offline(
    local: LocalCatalog?,
    connection: ConnectionState = ConnectionState.DISCONNECTED,
    auth: AuthState = AuthState.UNAUTHENTICATED,
) = RoutingState(connection, auth, null, local)

val PRINTER_METHODS = listOf("printer.print", "printer.cut")
