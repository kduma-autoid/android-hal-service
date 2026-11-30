package dev.duma.android.hal.service.ui.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.duma.android.hal.service.ui.state.SetupRow

/** The four top-level destinations (spec 4.1). Settings is not one of them. */
enum class MainDestination { Overview, Hardware, Connections, Access }

/** Where a "Needs attention" row or summary row leads. */
sealed interface NavTarget {
    /** Switch the bar/rail to a main destination (not a push). */
    data class Destination(val destination: MainDestination) : NavTarget

    /** Settings -> Device setup, with [row] scrolled into view and highlighted. */
    data class DeviceSetup(val row: SetupRow) : NavTarget
}

/** Screens pushed over the main destinations. */
enum class Screen { Settings, Diagnostics }

/**
 * Simple state-based navigation: the selected main destination plus a back stack of pushed screens.
 * Saved across configuration changes and process death with [Saver].
 */
class AppNavState(
    destination: MainDestination = MainDestination.Overview,
    stack: List<Screen> = emptyList(),
    highlight: SetupRow? = null,
) {
    var destination by mutableStateOf(destination)
        private set
    var stack by mutableStateOf(stack)
        private set
    var highlight by mutableStateOf(highlight)
        private set

    val top: Screen? get() = stack.lastOrNull()

    fun select(d: MainDestination) {
        destination = d
        stack = emptyList()
    }

    fun push(s: Screen, highlight: SetupRow? = null) {
        if (top != s) stack = stack + s
        this.highlight = highlight
    }

    fun open(target: NavTarget) = when (target) {
        is NavTarget.Destination -> select(target.destination)
        is NavTarget.DeviceSetup -> push(Screen.Settings, target.row)
    }

    /** Pops one pushed screen; false when already at a main destination (let the system handle back). */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        highlight = null
        return true
    }

    companion object {
        val Saver = listSaver<AppNavState, String>(
            save = { listOf(it.destination.name, it.highlight?.name.orEmpty()) + it.stack.map(Screen::name) },
            restore = { l ->
                AppNavState(
                    MainDestination.valueOf(l[0]),
                    l.drop(2).map(Screen::valueOf),
                    l[1].takeIf { it.isNotEmpty() }?.let(SetupRow::valueOf),
                )
            },
        )
    }
}
