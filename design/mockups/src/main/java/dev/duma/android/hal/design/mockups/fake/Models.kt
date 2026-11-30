package dev.duma.android.hal.design.mockups.fake

enum class PluginState { Active, Experimental, ExperimentalOff, NotConnected, NotSupported }

sealed interface Source {
    data object BuiltIn : Source
    data class External(val pkg: String) : Source
}

data class PluginSetting(val title: String, val description: String?, val on: Boolean)

data class MethodDoc(
    val id: String,
    val description: String,
    val permission: String,
    val params: String,
    val result: String,
    val group: String,
    val isSuper: Boolean = false,
    val experimental: Boolean = false,
    val needs: String? = null,
)

data class EventDoc(val id: String, val description: String, val payload: String, val experimental: Boolean = false)

data class Plugin(
    val name: String,
    val id: String,
    val version: Int,
    val source: Source,
    val methods: Int,
    val events: Int,
    val state: PluginState,
    val capabilities: List<String> = emptyList(),
    val keyboardRules: List<String> = emptyList(),
    val settings: List<PluginSetting> = emptyList(),
    val methodDocs: List<MethodDoc> = emptyList(),
    val eventDocs: List<EventDoc> = emptyList(),
    val experimentalMethods: Int = 0,
    val experimentalEvents: Int = 0,
    val experimentalOptIn: Boolean = false,
    val providesInterface: String? = null,
    val interfaceSummary: String? = null,
    val keyboardFilterOn: Boolean = false,
    /** Contracts this plugin defines but another plugin holds: (interface id, holder plugin name). */
    val contractIgnored: List<Pair<String, String>> = emptyList(),
) {
    val isExternal get() = source is Source.External
    val sourceLabel get() = if (isExternal) "External" else "Built-in"
}

data class InterfaceInfo(
    val name: String,
    val id: String,
    val version: Int,
    val methods: Int,
    val events: Int,
    val ready: Int,
    val total: Int,
    val features: List<String>,
    val defaultProvider: String?,
)

enum class ProviderState { Ready, NotConnected, NotSupported }

data class Provider(
    val name: String,
    val id: String,
    val source: Source,
    val on: Boolean,
    val state: ProviderState,
    val isDefault: Boolean = false,
)

enum class ClientType { Web, Android, Service }

data class Token(
    val name: String,
    val type: ClientType,
    val permissions: List<String>,
    val identity: String,
    val certificate: String?,
    val grantedBy: String,
    val granted: String,
    val expires: String,
    val expiresIn: String?,
    val token: String,
    val serviceOnly: Boolean = false,
) {
    val fullAccess get() = permissions == listOf("*")
}

data class BroadcastEvent(val id: String, val description: String, val plugin: String, val on: Boolean)

data class GrantRequest(
    val clientName: String,
    val clientId: String,
    val identity: String,
    val identityIsOrigin: Boolean,
    val installed: Boolean,
    val permissions: List<String>,
    val secondsLeft: Int,
)

data class AttentionItem(val title: String, val body: String, val action: String?)
