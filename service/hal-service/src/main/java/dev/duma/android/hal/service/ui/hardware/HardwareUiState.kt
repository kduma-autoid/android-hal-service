package dev.duma.android.hal.service.ui.hardware

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.routing.SelectionReason
import dev.duma.android.hal.service.permissions.PermissionRow
import dev.duma.android.hal.service.plugin.BundleErrorKind
import dev.duma.android.hal.service.ui.components.EventDocUi
import dev.duma.android.hal.service.ui.components.MethodDocUi
import dev.duma.android.hal.service.ui.state.InterfaceHint
import dev.duma.android.hal.service.ui.state.Severity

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

/** Where a plugin implementation lives: in HAL Service, in a bundle APK, or in an app that embeds the SDK. */
enum class SourceKind { BuiltIn, External, AppEmbedded, Unknown }

/**
 * One state per plugin, by precedence: NotSupported > access or driver issue > NotConnected > ContractIgnored > Experimental
 * (opted in or not) > Active. The list groups by its [group] and [severity].
 */
enum class PluginStatus {
    Active, Experimental, ExperimentalOff, NotConnected, NotSupported, ContractIgnored,
    PermissionMissing, PermissionPending, PermissionDenied, PermissionBlocked, PermissionTimedOut, DriverError,
}

/** Resolve the reason before the legacy availability bit turns every failure into "not connected". */
internal fun accessStatus(id: String, rows: List<PermissionRow>, reason: UnavailableReason): PluginStatus? {
    val own = rows.filter { id in it.pluginIds }
    return when {
        reason == UnavailableReason.DriverError -> PluginStatus.DriverError
        own.any { it.problem && it.state == PermissionState.TimedOut } -> PluginStatus.PermissionTimedOut
        own.any { it.problem && it.state == PermissionState.Denied } -> PluginStatus.PermissionDenied
        own.any { it.problem } -> PluginStatus.PermissionBlocked
        own.any { it.state == PermissionState.Queued || it.state == PermissionState.Pending } -> PluginStatus.PermissionPending
        // Skipping a request leaves the device attached but no system dialog outstanding.
        own.any { it.permission == "usb" && it.state == PermissionState.Missing } -> PluginStatus.PermissionMissing
        own.any { it.permission == "usb" } -> null
        reason == UnavailableReason.UsbPermissionPending -> PluginStatus.PermissionPending
        reason == UnavailableReason.UsbPermissionDenied -> PluginStatus.PermissionDenied
        else -> null
    }
}

/** [Experimental] shows every experimental plugin, opted in or not; they are left out of the other sections. */
enum class PluginFilter { All, Experimental }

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
    /** The descriptor's short summary (what it does, which hardware), shown under the name. */
    val description: String? = null,
)

/**
 * Sections of the plugin list, in display order. [Problem] covers contract, permission or driver failures.
 * [Working] is active plus opted-in experimental. [Connectable] includes devices awaiting permission.
 * [NotApplicable] is not supported (muted, collapsed); [Experimental] exists only under the Experimental filter.
 */
enum class PluginGroup { Problem, Working, Connectable, NotApplicable, Experimental }

val PluginStatus.severity: Severity
    get() = when (this) {
        PluginStatus.ContractIgnored, PluginStatus.PermissionDenied, PluginStatus.PermissionBlocked,
        PluginStatus.PermissionTimedOut, PluginStatus.DriverError -> Severity.Problem
        PluginStatus.NotConnected, PluginStatus.PermissionPending, PluginStatus.PermissionMissing -> Severity.State
        PluginStatus.NotSupported -> Severity.NotApplicable
        PluginStatus.Active, PluginStatus.Experimental, PluginStatus.ExperimentalOff -> Severity.Ok
    }

/** The section a plugin sits in without a filter; an opted-out experimental plugin has none (it is behind the chip). */
val PluginStatus.group: PluginGroup?
    get() = when (this) {
        PluginStatus.Active, PluginStatus.Experimental -> PluginGroup.Working
        PluginStatus.ExperimentalOff -> null
        PluginStatus.ContractIgnored, PluginStatus.PermissionDenied, PluginStatus.PermissionBlocked,
        PluginStatus.PermissionTimedOut, PluginStatus.DriverError -> PluginGroup.Problem
        PluginStatus.NotConnected, PluginStatus.PermissionPending, PluginStatus.PermissionMissing -> PluginGroup.Connectable
        PluginStatus.NotSupported -> PluginGroup.NotApplicable
    }

val PluginStatus.isExperimental: Boolean
    get() = this == PluginStatus.Experimental || this == PluginStatus.ExperimentalOff

data class PluginSection(val group: PluginGroup, val items: List<PluginListItem>)

/**
 * State of an installed plugin bundle app, by precedence when an app has several services:
 * Failed > Disconnected > Connecting > NoPlugin > Detected > Connected > Standby (inspected, another
 * implementation of its plugin is in use; not a problem). Problem services only decide
 * it when every service has a problem; see [BundleAppUi.problemServices].
 */
enum class BundleAppState { Failed, Disconnected, Connecting, NoPlugin, Detected, Connected, Standby }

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
    val working get() = items.count { it.status.group == PluginGroup.Working }

    /**
     * Problems = plugins in the Problem section + apps with at least one problem service. An app counts once however
     * many of its services failed. Absent hardware (not connected, not supported) is not a problem.
     */
    val problems get() = items.count { it.status.severity == Severity.Problem } + apps.count { it.isIssue }

    val experimental get() = items.count { it.status.isExperimental }

    fun count(filter: PluginFilter) = when (filter) {
        PluginFilter.All -> items.size
        PluginFilter.Experimental -> experimental
    }

    /** Apps with a problem (shown with the problems) and the others (shown last); neither under the Experimental filter. */
    fun problemApps(filter: PluginFilter): List<BundleAppUi> = if (filter == PluginFilter.All) apps.filter { it.isIssue } else emptyList()

    fun otherApps(filter: PluginFilter): List<BundleAppUi> = if (filter == PluginFilter.All) apps.filter { !it.isIssue } else emptyList()

    /** Sections in display order; empty ones are left out. */
    fun sections(filter: PluginFilter): List<PluginSection> = when (filter) {
        PluginFilter.Experimental ->
            items.filter { it.status.isExperimental }.takeIf { it.isNotEmpty() }?.let { listOf(PluginSection(PluginGroup.Experimental, it)) }.orEmpty()
        PluginFilter.All -> PluginGroup.entries.filter { it != PluginGroup.Experimental }.mapNotNull { g ->
            items.filter { it.status.group == g }.takeIf { it.isNotEmpty() }?.let { PluginSection(g, it) }
        }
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
    /** Present and supported providers the user switched off. */
    val switchedOff: Int = 0,
    /** What to tell the user while nothing is ready: neutral unless a switch is involved. */
    val hint: InterfaceHint = InterfaceHint.None,
    /** Short summary of what the interface is for, shown under the name. */
    val description: String? = null,
) {
    val severity: Severity get() = if (ready > 0) Severity.Ok else if (switchedOff > 0) Severity.Problem else Severity.State
    val available: Boolean get() = ready > 0
}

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
    /** The descriptor's short summary, shown under the header. */
    val description: String? = null,
    /** Which implementation serves the plugin; null when there is nothing to choose or explain (one active candidate). */
    val implementation: ImplementationUi? = null,
    val permissions: List<PermissionRow> = emptyList(),
) {
    val interfaceCount get() = provides.size + defines.size
    val methodGroups get() = methods.map { it.doc.group }.filter { it.isNotEmpty() }.distinct()
    val eventGroups get() = events.map { it.doc.group }.filter { it.isNotEmpty() }.distinct()
}

// ------------------------------------------------------------------ implementation source

/** What the user asked for: the newest implementation, or one pinned by its sourceId. */
sealed interface ImplementationChoice {
    data object Automatic : ImplementationChoice
    data class Specific(val sourceId: String) : ImplementationChoice
}

/** Why a candidate is not serving, for the ones that cannot. [Ready] is a usable candidate (active or waiting). */
enum class ImplementationState { Ready, Standby, Connecting, Inspecting, Failed, Unsupported, ContractIncompatible, NotConnected, Missing }

/** One implementation of a plugin. [name] is null for the one built into HAL Service (the UI names it). */
data class ImplementationCandidateUi(
    val sourceId: String,
    val name: String?,
    val source: SourceKind,
    /** Null for the built-in implementation. */
    val packageName: String?,
    /** `buildVersionName`, else the plugin's own version number; empty for a [ImplementationState.Missing] pin. */
    val version: String,
    val active: Boolean,
    val state: ImplementationState,
    /** The registry's last error text, kept for a failed candidate. */
    val error: String? = null,
)

/**
 * The "Implementation source" section: the user's [choice], the candidates (usable ones in selector order, then
 * the ones that cannot serve) and why the active one was picked. [automaticName] is what Automatic resolves to
 * now (null: nothing is usable; [automaticBuiltIn] is then irrelevant). [preferredUnavailable] means the pinned
 * source cannot serve, so [candidates] hold the fallback and HAL returns to the pin when it can.
 */
data class ImplementationUi(
    val choice: ImplementationChoice,
    val candidates: List<ImplementationCandidateUi>,
    val reason: SelectionReason,
    val automaticName: String? = null,
    val automaticBuiltIn: Boolean = false,
    val preferredUnavailable: Boolean = false,
    /** Name of the implementation serving instead of the unavailable preference; null when none serves. */
    val activeName: String? = null,
    val activeBuiltIn: Boolean = false,
) {
    /** Some candidate cannot serve right now: the user may still pin it, and the section says so. */
    val hasIneligible: Boolean get() = candidates.any { it.state !in SERVING_STATES }

    private companion object {
        val SERVING_STATES = setOf(ImplementationState.Ready, ImplementationState.Standby, ImplementationState.Connecting)
    }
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
    /** Short summary of what the interface is for, shown under the header. */
    val description: String? = null,
) {
    val providerCount get() = order.size + unsupported.size
}

sealed interface DetailState<out T> {
    data object Loading : DetailState<Nothing>
    data object ServiceStopped : DetailState<Nothing>
    data object NotFound : DetailState<Nothing>
    data class Ready<T>(val value: T) : DetailState<T>
}
