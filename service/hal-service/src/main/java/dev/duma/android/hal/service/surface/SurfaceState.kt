package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason

/**
 * What the system surfaces (Quick Settings tile, home-screen widget) say about the service. Four states, each
 * with its own shape and symbol in the 1x1 widget (plus a short-lived optimistic Starting), so colour is never the only signal (improvement #13).
 */
enum class SurfaceStatus { Running, NeedsAttention, Stopped, Crashed, Starting }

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
    data object NeedsAttention : TileSubtitle
    data object TapToStart : TileSubtitle
    data object CrashedTapToStart : TileSubtitle
    data object Starting : TileSubtitle
}

/** Tile state: ACTIVE while running, INACTIVE when stopped or crashed, UNAVAILABLE while starting. */
enum class TileKind { Active, Inactive, Unavailable }

data class TileModel(val kind: TileKind, val subtitle: TileSubtitle)

/** Which of the six widget layouts a given size gets (see [SurfaceMapper.layout]). */
enum class WidgetLayout { Tiny, Small, TallNarrow, WideShort, Medium, Large }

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

    /** How long a tap on Start is shown as "Starting…" before the real state is shown again. */
    const val STARTING_TIMEOUT_MS = 10_000L

    /**
     * Optimistic feedback after a tap on Start: while the service is not up yet, [startingSinceMillis]
     * (when the tap happened, 0 = none) turns Stopped into Starting for [STARTING_TIMEOUT_MS]. A running
     * service wins, and so does a stop recorded after the tap (the start failed).
     */
    fun withStarting(state: SurfaceState, startingSinceMillis: Long, nowMillis: Long): SurfaceState {
        if (state.running || startingSinceMillis <= 0) return state
        if (nowMillis - startingSinceMillis !in 0 until STARTING_TIMEOUT_MS) return state
        val stoppedAt = state.stoppedAtMillis
        if (state.status == SurfaceStatus.Crashed && stoppedAt != null && stoppedAt >= startingSinceMillis) return state
        return state.copy(status = SurfaceStatus.Starting, stoppedAtMillis = null)
    }

    fun tile(state: SurfaceState, starting: Boolean = false): TileModel = when {
        (starting || state.status == SurfaceStatus.Starting) && !state.running -> TileModel(TileKind.Unavailable, TileSubtitle.Starting)
        state.status == SurfaceStatus.NeedsAttention -> TileModel(TileKind.Active, TileSubtitle.NeedsAttention)
        state.running -> TileModel(TileKind.Active, TileSubtitle.Running(state.port))
        state.status == SurfaceStatus.Crashed -> TileModel(TileKind.Inactive, TileSubtitle.CrashedTapToStart)
        else -> TileModel(TileKind.Inactive, TileSubtitle.TapToStart)
    }

    /**
     * Breakpoints of the six widget layouts (improvement #13b), in dp of the size the launcher really gave the
     * widget. Measured on the Sunmi FLEX 3: 1x1 177x133, 2x1 397x133, 1x2 177x365, 2x2 397x365, 3x2 616x598.
     */
    const val TINY_MAX_WIDTH_DP = 130
    const val NARROW_MAX_WIDTH_DP = 280
    const val LARGE_MIN_WIDTH_DP = 520

    /** Below this a widget is "short" (1x1, 2x1, phone 4x1/4x2); from it, "tall". */
    const val TALL_MIN_HEIGHT_DP = 200

    /** [WidgetLayout.Large] needs this much height as well as width. */
    const val LARGE_MIN_HEIGHT_DP = 300

    /** The 1x1 widget draws its own label under the icon from this height (spec: 64 dp). */
    const val LABEL_MIN_HEIGHT_DP = 64

    /** [WidgetLayout.Small] shows an extra detail line from this width (a wide-celled 2x1 that is still narrow). */
    const val SMALL_WIDE_MIN_WIDTH_DP = 250

    /** [WidgetLayout.WideShort] shows the device strip from this height (a phone 4x1 is under it). */
    const val STRIP_MIN_HEIGHT_DP = 100

    fun layout(widthDp: Float, heightDp: Float): WidgetLayout = when {
        widthDp < TINY_MAX_WIDTH_DP -> WidgetLayout.Tiny
        widthDp < NARROW_MAX_WIDTH_DP ->
            if (heightDp >= TALL_MIN_HEIGHT_DP) WidgetLayout.TallNarrow else WidgetLayout.Small
        heightDp < TALL_MIN_HEIGHT_DP -> WidgetLayout.WideShort
        widthDp >= LARGE_MIN_WIDTH_DP && heightDp >= LARGE_MIN_HEIGHT_DP -> WidgetLayout.Large
        else -> WidgetLayout.Medium
    }
}
