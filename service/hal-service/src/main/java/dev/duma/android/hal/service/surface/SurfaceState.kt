package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason

/**
 * What the system surfaces (Quick Settings tile, home-screen widget) say about the service. Four states, each
 * with its own shape and symbol in the 1x1 widget, so colour is never the only signal (improvement #13).
 */
enum class SurfaceStatus { Running, NeedsAttention, Stopped, Crashed }

/** Everything a surface needs, already reduced from [dev.duma.android.hal.service.ui.state.HalSnapshot]. */
data class SurfaceState(
    val status: SurfaceStatus,
    val host: String = "127.0.0.1",
    val port: Int = 8400,
    /** Number of "Needs attention" rows; only non-zero while running. */
    val attention: Int = 0,
    /** When the service stopped unexpectedly (epoch millis), for [SurfaceStatus.Crashed]. */
    val stoppedAtMillis: Long? = null,
) {
    val running: Boolean get() = status == SurfaceStatus.Running || status == SurfaceStatus.NeedsAttention
    val address: String get() = "$host:$port"
}

/** What the tile's subtitle says. */
sealed interface TileSubtitle {
    data class Running(val port: Int) : TileSubtitle
    data object TapToStart : TileSubtitle
    data object CrashedTapToStart : TileSubtitle
    data object Starting : TileSubtitle
}

/** Tile state: ACTIVE while running, INACTIVE when stopped or crashed, UNAVAILABLE while starting. */
enum class TileKind { Active, Inactive, Unavailable }

data class TileModel(val kind: TileKind, val subtitle: TileSubtitle)

/** Which of the three widget layouts a given size gets. */
enum class WidgetLayout { Tiny, Small, Medium }

/** Pure mapping, unit-tested without Android. */
object SurfaceMapper {

    /**
     * [running] is "the service is up in this process and has not recorded a stop"; [lastStop] is read only
     * when it is not. A stop the user asked for is a plain "Stopped"; anything else is "Crashed".
     */
    fun map(running: Boolean, host: String, port: Int, lastStop: LastStop?, attention: Int): SurfaceState = when {
        running -> SurfaceState(
            if (attention > 0) SurfaceStatus.NeedsAttention else SurfaceStatus.Running,
            host, port, attention.coerceAtLeast(0),
        )
        lastStop != null && lastStop.reason != StopReason.User ->
            SurfaceState(SurfaceStatus.Crashed, host, port, stoppedAtMillis = lastStop.atMillis.takeIf { it > 0 })
        else -> SurfaceState(SurfaceStatus.Stopped, host, port)
    }

    fun tile(state: SurfaceState, starting: Boolean = false): TileModel = when {
        starting && !state.running -> TileModel(TileKind.Unavailable, TileSubtitle.Starting)
        state.running -> TileModel(TileKind.Active, TileSubtitle.Running(state.port))
        state.status == SurfaceStatus.Crashed -> TileModel(TileKind.Inactive, TileSubtitle.CrashedTapToStart)
        else -> TileModel(TileKind.Inactive, TileSubtitle.TapToStart)
    }

    /** Dp thresholds of the three Glance size buckets (spec 13: TINY 40x40, SMALL 110x40, MEDIUM 250x110). */
    const val SMALL_MIN_WIDTH_DP = 110
    const val MEDIUM_MIN_WIDTH_DP = 250
    const val MEDIUM_MIN_HEIGHT_DP = 110

    /** Height from which the 1x1 widget draws its own label under the icon (spec: 64 dp). */
    const val LABEL_MIN_HEIGHT_DP = 64

    fun layout(widthDp: Float, heightDp: Float): WidgetLayout = when {
        widthDp >= MEDIUM_MIN_WIDTH_DP && heightDp >= MEDIUM_MIN_HEIGHT_DP -> WidgetLayout.Medium
        widthDp >= SMALL_MIN_WIDTH_DP -> WidgetLayout.Small
        else -> WidgetLayout.Tiny
    }
}
