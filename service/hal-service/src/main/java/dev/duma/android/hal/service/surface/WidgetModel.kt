package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.ui.overview.AttentionKind
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.shell.ShortcutTarget
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.ServiceState

/** Shape-coded state of a device: circle with a check, triangle with !, octagon with a cross (never colour alone). */
enum class DeviceBadge { Ready, Partial, Missing }

/** One interface tile / icon of the widget. */
data class WidgetDevice(val id: String, val name: String, val ready: Int, val total: Int) {
    val badge: DeviceBadge
        get() = when {
            ready <= 0 -> DeviceBadge.Missing
            ready < total -> DeviceBadge.Partial
            else -> DeviceBadge.Ready
        }
}

/** A "Needs attention" row of the widget; [target] is the [ShortcutTarget] key a tap opens. Texts are built at draw time. */
data class WidgetAttention(
    val kind: AttentionKind,
    val args: List<String>,
    val extraCount: Int,
    val restricted: Boolean,
    val target: String,
)

data class WidgetRequest(val client: String, val decision: AccessDecision, val atMillis: Long)

/**
 * What the larger layouts show beyond [SurfaceState] (improvement #13b). Hardware and token numbers are empty while
 * the service is not running (the registries are gone); [requests] come from Room and stay.
 */
data class WidgetData(
    val attention: List<WidgetAttention> = emptyList(),
    /** Problems first, then by name. */
    val devices: List<WidgetDevice> = emptyList(),
    val plugins: Int = 0,
    val pluginIssues: Int = 0,
    val tokens: Int = 0,
    val fullAccessTokens: Int = 0,
    val requests: List<WidgetRequest> = emptyList(),
    /** The privacy switch: when false the layouts leave out Recent requests and give Hardware the room. */
    val showRequests: Boolean = true,
) {
    companion object {
        val Empty = WidgetData()
    }
}

/** State plus the extra data for the big layouts, read together from one snapshot. */
data class WidgetModel(val state: SurfaceState, val data: WidgetData)

/** Pure: [HalSnapshot] (+ recent requests) -> [WidgetData]. */
object WidgetMapper {
    const val RECENT_REQUESTS = 3

    fun map(snapshot: HalSnapshot, requests: List<AccessRequestEntity>, showRequests: Boolean): WidgetData {
        val running = snapshot.service == ServiceState.Running
        val plugins = snapshot.plugins.filter { it.kind != PluginKind.InterfaceDefiner }
        return WidgetData(
            attention = if (running) {
                OverviewMapper.attention(snapshot).map {
                    WidgetAttention(it.kind, it.args, it.extraCount, it.restricted, ShortcutTarget.keyOf(it.target))
                }
            } else emptyList(),
            devices = if (running) devices(snapshot) else emptyList(),
            plugins = if (running) plugins.size else 0,
            pluginIssues = if (running) plugins.count { it.kind == PluginKind.NotConnected || it.kind == PluginKind.NotSupported } else 0,
            tokens = if (running) snapshot.tokenCount else 0,
            fullAccessTokens = if (running) snapshot.fullAccessTokenCount else 0,
            requests = if (showRequests) requests.take(RECENT_REQUESTS).map(::request) else emptyList(),
            showRequests = showRequests,
        )
    }

    /** Missing first, then partial, then ready, each by name. */
    fun devices(snapshot: HalSnapshot): List<WidgetDevice> =
        snapshot.interfaces.map { WidgetDevice(it.id, it.name, it.ready, it.total) }
            .sortedWith(compareBy({ it.badge.ordinal.let { o -> 2 - o } }, { it.name.lowercase() }))

    private fun request(e: AccessRequestEntity) = WidgetRequest(
        e.clientId,
        AccessDecision.entries.firstOrNull { it.name == e.decision } ?: AccessDecision.TimedOut,
        e.requestedAt,
    )
}
