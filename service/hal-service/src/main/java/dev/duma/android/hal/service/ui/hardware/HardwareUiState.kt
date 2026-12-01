package dev.duma.android.hal.service.ui.hardware

import dev.duma.android.hal.service.plugin.BundleErrorKind
import dev.duma.android.hal.service.ui.components.EventDocUi
import dev.duma.android.hal.service.ui.components.MethodDocUi

enum class HardwareTab { Plugins, Interfaces }

/** A detail page of Hardware. Saved in the navigation state as `p:<id>` / `i:<id>`. */
sealed interface HardwareRef {
    val id: String
    val tab: HardwareTab

    data class Plugin(override val id: String) : HardwareRef { override val tab get() = HardwareTab.Plugins }
    data class Interface(override val id: String) : HardwareRef { override val tab get() = HardwareTab.Interfaces }

    fun encode(): String = (if (this is Plugin) "p:" else "i:") + id

    companion object {
        fun decode(s: String): HardwareRef? = when {
            s.startsWith("p:") -> Plugin(s.drop(2))
            s.startsWith("i:") -> Interface(s.drop(2))
            else -> null
        }
    }
}

enum class SourceKind { BuiltIn, External, Unknown }

/**
 * One state per plugin, by precedence: NotSupported > NotConnected > ContractIgnored > Experimental
 * (opted in or not) > Active. The list groups by it.
 */
enum class PluginStatus { Active, Experimental, ExperimentalOff, NotConnected, NotSupported, ContractIgnored }

enum class PluginFilter { All, Active, Issues, Experimental }

data class PluginListItem(
    val id: String,
    val name: String,
    val status: PluginStatus,
    val source: SourceKind,
    val version: Int,
    val methods: Int,
    val events: Int,
    /** The plugin declares keyboard filter rules and the filter is off in Android settings. */
    val keyboardFilterOff: Boolean = false,
)

enum class PluginGroup { Active, Experimental, ContractIgnored, NotConnected, NotSupported }

val PluginStatus.group: PluginGroup
    get() = when (this) {
        PluginStatus.Active -> PluginGroup.Active
        PluginStatus.Experimental, PluginStatus.ExperimentalOff -> PluginGroup.Experimental
        PluginStatus.ContractIgnored -> PluginGroup.ContractIgnored
        PluginStatus.NotConnected -> PluginGroup.NotConnected
        PluginStatus.NotSupported -> PluginGroup.NotSupported
    }

val PluginStatus.isIssue: Boolean
    get() = this == PluginStatus.NotConnected || this == PluginStatus.NotSupported || this == PluginStatus.ContractIgnored

data class PluginSection(val group: PluginGroup, val items: List<PluginListItem>)

/**
 * State of an installed plugin bundle app, by precedence when an app has several services:
 * Failed > Disconnected > Connecting > NoPlugin > Detected > Connected. Problem services only decide
 * it when every service has a problem; see [BundleAppUi.problemServices].
 */
enum class BundleAppState { Failed, Disconnected, Connecting, NoPlugin, Detected, Connected }

val BundleAppState.isProblem: Boolean
    get() = this == BundleAppState.Failed || this == BundleAppState.Disconnected || this == BundleAppState.NoPlugin

/** One installed app that offers plugin services (the "Plugin apps" section of the plugin list). */
data class BundleAppUi(
    val packageName: String,
    /** Application label; the package name when the label is unknown. */
    val name: String,
    val versionName: String?,
    val state: BundleAppState,
    /** Services currently connected (plugins the app serves). */
    val connectedPlugins: Int,
    /** Services of the app the registry knows (1 for a single plugin's own record). */
    val totalServices: Int = 1,
    /** Services Failed, Disconnected or without a plugin id. */
    val problemServices: Int = 0,
    val error: BundleErrorKind? = null,
    /** Short system message that came with [error] (a security denial), if any. */
    val errorDetail: String? = null,
    val lastConnectedAtMillis: Long? = null,
) {
    val isIssue: Boolean get() = problemServices > 0 || state.isProblem

    /** Some services have a problem and others do not: shown as a summary, not as a failed app. */
    val isPartial: Boolean get() = problemServices in 1 until totalServices
}

data class PluginListUi(val items: List<PluginListItem> = emptyList(), val apps: List<BundleAppUi> = emptyList()) {
    val active get() = items.count { it.status == PluginStatus.Active }
    /**
     * Issues = plugins in a problem status + apps with at least one problem service. An app counts once however
     * many of its services failed, so the number matches the rows the Issues filter shows.
     */
    val issues get() = items.count { it.status.isIssue } + apps.count { it.isIssue }

    /** Apps shown under [filter]: all of them in All, the ones with a problem in Issues, none otherwise. */
    fun appsFor(filter: PluginFilter): List<BundleAppUi> = when (filter) {
        PluginFilter.All -> apps
        PluginFilter.Issues -> apps.filter { it.isIssue }
        else -> emptyList()
    }
    val experimental get() = items.count { it.status.group == PluginGroup.Experimental }

    fun count(filter: PluginFilter) = when (filter) {
        PluginFilter.All -> items.size
        PluginFilter.Active -> active
        PluginFilter.Issues -> issues
        PluginFilter.Experimental -> experimental
    }

    fun matches(filter: PluginFilter, item: PluginListItem) = when (filter) {
        PluginFilter.All -> true
        PluginFilter.Active -> item.status == PluginStatus.Active
        PluginFilter.Issues -> item.status.isIssue
        PluginFilter.Experimental -> item.status.group == PluginGroup.Experimental
    }

    /** Items matching [filter], grouped by state in display order; empty groups are left out. */
    fun sections(filter: PluginFilter): List<PluginSection> =
        PluginGroup.entries.mapNotNull { g ->
            items.filter { it.status.group == g && matches(filter, it) }.takeIf { it.isNotEmpty() }?.let { PluginSection(g, it) }
        }
}

data class InterfaceListItem(
    val id: String,
    val name: String,
    /** Providers that are present, supported, switched on and cleared by the experimental gate. */
    val ready: Int,
    val total: Int,
    /** Name of the provider the registry marks `isDefault`. */
    val defaultProviderName: String?,
)

data class InterfaceListUi(val items: List<InterfaceListItem> = emptyList())

data class HardwareListsUi(val plugins: PluginListUi = PluginListUi(), val interfaces: InterfaceListUi = InterfaceListUi())

// ------------------------------------------------------------------ plugin detail

data class SettingUi(val key: String, val title: String, val description: String, val on: Boolean)

data class KeyboardFilterUi(val rules: List<String>, val enabled: Boolean)

data class ExperimentalUi(val enabled: Boolean, val methods: Int, val events: Int)

/** A method or event as a list row: [doc] carries the data, [title] is its name relative to the plugin/interface id. */
data class MethodItem(val doc: MethodDocUi, val title: String)

data class EventItem(val doc: EventDocUi, val title: String)

data class ProvidedInterfaceUi(
    val id: String,
    val name: String,
    /** Contract version; null when no plugin defines the interface. */
    val version: Int?,
    val priority: Int,
    val features: List<String>,
    val registered: Boolean,
    val supportedMethods: Int,
    val totalMethods: Int,
    /** Methods this provider cannot serve: name and the feature they need. */
    val unsupported: List<Pair<String, String>>,
)

sealed interface IgnoredReason {
    /** No plugin holds the interface. */
    data object NotRegistered : IgnoredReason
    /** The built-in plugin this one displaced still defines it. */
    data object Displaced : IgnoredReason
    data class DefinedBy(val pluginId: String, val pluginName: String) : IgnoredReason
}

data class DefinedInterfaceUi(
    val id: String,
    val name: String,
    val version: Int,
    val methodCount: Int,
    val features: List<String>,
    /** Null when the contract is honoured. */
    val ignored: IgnoredReason?,
)

data class PluginDetailUi(
    val id: String,
    val name: String,
    val version: Int,
    val source: SourceKind,
    val packageName: String?,
    val status: PluginStatus,
    /** The descriptor itself is experimental (not just some methods): drives the banner and header label. */
    val wholePluginExperimental: Boolean,
    /** Capabilities worth showing: empty when there are none or the only one is the plugin id. */
    val capabilities: List<String>,
    val settings: List<SettingUi>,
    /** The plugin instance was not reachable, so settings could not be read. */
    val settingsUnavailable: Boolean,
    val keyboardFilter: KeyboardFilterUi?,
    val experimental: ExperimentalUi?,
    val methods: List<MethodItem>,
    val events: List<EventItem>,
    val provides: List<ProvidedInterfaceUi>,
    val defines: List<DefinedInterfaceUi>,
    /** The app that serves an external plugin, when the registry tracked its binding. */
    val bundle: BundleAppUi? = null,
) {
    val interfaceCount get() = provides.size + defines.size
    val methodGroups get() = methods.map { it.doc.group }.filter { it.isNotEmpty() }.distinct()
    val eventGroups get() = events.map { it.doc.group }.filter { it.isNotEmpty() }.distinct()
}

// ------------------------------------------------------------------ interface detail

data class ProviderUi(
    val pluginId: String,
    val name: String,
    val source: SourceKind,
    val isDefault: Boolean,
    val available: Boolean,
    val supported: Boolean,
    val enabled: Boolean,
    /** Experimental plugin the user has not opted in to: it is skipped like a switched-off provider. */
    val experimentalOff: Boolean = false,
)

data class DefinerUi(val pluginId: String, val pluginName: String)

data class InterfaceDetailUi(
    val id: String,
    val name: String,
    val version: Int,
    val features: List<String>,
    val definedBy: DefinerUi?,
    /** Everything except unsupported providers, in the effective order. */
    val order: List<ProviderUi>,
    val unsupported: List<ProviderUi>,
    val methods: List<MethodItem>,
    val events: List<EventItem>,
    /** Set when every method has the same permission (shown once above the list). */
    val commonPermission: String?,
) {
    val providerCount get() = order.size + unsupported.size
}

sealed interface DetailState<out T> {
    data object Loading : DetailState<Nothing>
    data object ServiceStopped : DetailState<Nothing>
    data object NotFound : DetailState<Nothing>
    data class Ready<T>(val value: T) : DetailState<T>
}
