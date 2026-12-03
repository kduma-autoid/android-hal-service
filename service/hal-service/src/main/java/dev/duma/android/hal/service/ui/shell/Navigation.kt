package dev.duma.android.hal.service.ui.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.duma.android.hal.service.ui.access.AccessRef
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.PluginFilter
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.state.SetupRow

/** The four top-level destinations (spec 4.1). Settings is not one of them. */
enum class MainDestination { Overview, Hardware, Connections, Access }

/** Where a "Needs attention" row or summary row leads. */
sealed interface NavTarget {
    /** Switch the bar/rail to a main destination (not a push). */
    data class Destination(val destination: MainDestination) : NavTarget

    /** Hardware on [tab], opening [ref] when given (an interface or plugin detail page). */
    data class Hardware(val tab: HardwareTab, val ref: HardwareRef? = null, val filter: PluginFilter? = null) : NavTarget

    /** Settings -> For developers -> Server settings (development builds). */
    data object ServerSettings : NavTarget

    /** Access on [tab]; for Requests, with [filter] applied. */
    data class Access(val tab: AccessTab, val filter: RequestFilter = RequestFilter.All) : NavTarget

    /** Settings -> Device and permissions, with [row] scrolled into view and highlighted. */
    data class DeviceSetup(val row: SetupRow) : NavTarget

    /** One group of Settings (a page on a phone, the detail pane on a wide window). */
    data class Settings(val group: SettingsGroup) : NavTarget
}

/**
 * Screens pushed over the main destinations. [Settings] is the hub of five groups; [SettingsPage] is one group
 * ([AppNavState.settingsGroup]) pushed over the hub on a phone, or on its own when a link points straight at it.
 */
enum class Screen { Settings, SettingsPage, Diagnostics, BroadcastEvents, ServerSettings }

/**
 * Simple state-based navigation: the selected main destination plus a back stack of pushed screens.
 * Saved across configuration changes and process death with [Saver].
 */
class AppNavState(
    destination: MainDestination = MainDestination.Overview,
    stack: List<Screen> = emptyList(),
    highlight: SetupRow? = null,
    hardwareTab: HardwareTab = HardwareTab.Plugins,
    hardwareStack: List<HardwareRef> = emptyList(),
    accessTab: AccessTab = AccessTab.Tokens,
    accessOpened: AccessRef? = null,
    requestFilter: RequestFilter = RequestFilter.All,
    settingsGroup: SettingsGroup = SettingsGroup.DeviceSetup,
) {
    var destination by mutableStateOf(destination)
        private set
    var stack by mutableStateOf(stack)
        private set
    var highlight by mutableStateOf(highlight)
        private set

    /** Plugins or Interfaces list of the Hardware destination. */
    var hardwareTab by mutableStateOf(hardwareTab)
        private set

    /**
     * Detail pages opened in Hardware, oldest first (links between an interface and its plugins push).
     * Narrow windows show the last one full screen; wide windows show it in the detail pane.
     */
    var hardwareStack by mutableStateOf(hardwareStack)
        private set

    /** Tokens or Requests of the Access destination. */
    var accessTab by mutableStateOf(accessTab)
        private set

    /** The token or request whose detail was opened; narrow windows show it full screen, wide ones in the pane. */
    var accessOpened by mutableStateOf(accessOpened)
        private set

    /** Decision filter of the Requests tab. */
    var requestFilter by mutableStateOf(requestFilter)
        private set

    /** The Settings group a page shows; on a wide window also the selected row of the hub. */
    var settingsGroup by mutableStateOf(settingsGroup)
        private set

    /**
     * Plugin filter asked for by a link (the widget's "N with issues"); not saved. [pluginFilterNonce] changes with
     * every request so the list applies the same filter again after the user changed the chips.
     */
    var pluginFilter by mutableStateOf(PluginFilter.All)
        private set
    var pluginFilterNonce by mutableStateOf(0)
        private set

    val hardwareTop: HardwareRef? get() = hardwareStack.lastOrNull()

    val top: Screen? get() = stack.lastOrNull()

    fun select(d: MainDestination) {
        destination = d
        stack = emptyList()
    }

    fun push(s: Screen, highlight: SetupRow? = null) {
        if (top != s) stack = stack + s
        this.highlight = highlight
    }

    /** A group was picked in the hub of a wide window: the detail pane changes, nothing is pushed. */
    fun selectSettingsGroup(group: SettingsGroup) {
        settingsGroup = group
        highlight = null
    }

    /** A group's page: pushed over the hub (or over whatever a link came from, which Back then returns to). */
    fun openSettings(group: SettingsGroup, highlight: SetupRow? = null) {
        settingsGroup = group
        push(Screen.SettingsPage, highlight)
    }

    fun selectHardwareTab(tab: HardwareTab) {
        hardwareTab = tab
        hardwareStack = emptyList()
    }

    /** A list row was picked: it replaces whatever detail was open. */
    fun showHardware(ref: HardwareRef) {
        hardwareTab = ref.tab
        hardwareStack = listOf(ref)
    }

    /** A link inside a detail page: keeps the page it came from for Back. */
    fun pushHardware(ref: HardwareRef) {
        if (hardwareTop == ref) return
        hardwareTab = ref.tab
        hardwareStack = hardwareStack + ref
    }

    fun selectAccessTab(tab: AccessTab) {
        accessTab = tab
        accessOpened = null
    }

    fun showAccess(ref: AccessRef) {
        accessTab = ref.tab
        accessOpened = ref
    }

    fun closeAccess() {
        accessOpened = null
    }

    fun filterRequests(filter: RequestFilter) {
        requestFilter = filter
    }

    fun open(target: NavTarget) = when (target) {
        is NavTarget.Destination -> select(target.destination)
        is NavTarget.Hardware -> {
            select(MainDestination.Hardware)
            selectHardwareTab(target.tab)
            target.ref?.let(::showHardware)
            target.filter?.let { pluginFilter = it; pluginFilterNonce++ }
        }
        is NavTarget.DeviceSetup -> openSettings(SettingsGroup.DeviceSetup, target.row)
        is NavTarget.Settings -> openSettings(target.group)
        NavTarget.ServerSettings -> {
            openSettings(SettingsGroup.Developer)
            push(Screen.ServerSettings)
        }
        is NavTarget.Access -> {
            select(MainDestination.Access)
            selectAccessTab(target.tab)
            if (target.tab == AccessTab.Requests) filterRequests(target.filter) else Unit
        }
    }

    /** Pops one pushed screen; false when already at a main destination (let the system handle back). */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        highlight = null
        return true
    }

    /**
     * Whether Back is ours: a pushed screen, or a Hardware detail page. On a narrow window the first page
     * goes back to the list; on a wide one the page is a pane, so only a page reached by a link pops.
     */
    fun canGoBack(wide: Boolean): Boolean =
        stack.isNotEmpty() ||
            (destination == MainDestination.Hardware && hardwareStack.size > (if (wide) 1 else 0)) ||
            (destination == MainDestination.Access && !wide && accessOpened != null)

    /** Back for [canGoBack]; false when the system should handle it. */
    fun goBack(wide: Boolean): Boolean {
        if (back()) return true
        if (!canGoBack(wide)) return false
        if (destination == MainDestination.Access) {
            accessOpened = null
            return true
        }
        hardwareStack = hardwareStack.dropLast(1)
        hardwareStack.lastOrNull()?.let { hardwareTab = it.tab }
        return true
    }

    companion object {
        val Saver = listSaver<AppNavState, String>(
            // destination, highlight, hardware tab, hardware stack size, access tab, opened access page, request filter,
            // settings group, hardware stack..., then the screen stack
            save = {
                listOf(
                    it.destination.name, it.highlight?.name.orEmpty(), it.hardwareTab.name, it.hardwareStack.size.toString(),
                    it.accessTab.name, it.accessOpened?.encode().orEmpty(), it.requestFilter.name, it.settingsGroup.name,
                ) + it.hardwareStack.map(HardwareRef::encode) + it.stack.map(Screen::name)
            },
            restore = { l ->
                val n = l[3].toInt()
                AppNavState(
                    MainDestination.valueOf(l[0]),
                    l.drop(8 + n).mapNotNull { name -> Screen.entries.firstOrNull { it.name == name } },
                    l[1].takeIf { it.isNotEmpty() }?.let(SetupRow::valueOf),
                    HardwareTab.valueOf(l[2]),
                    l.subList(8, 8 + n).mapNotNull(HardwareRef::decode),
                    // A state saved by an older build may name a tab that is gone (Sign-in).
                    AccessTab.entries.firstOrNull { it.name == l[4] } ?: AccessTab.Tokens,
                    l[5].takeIf { it.isNotEmpty() }?.let(AccessRef::decode),
                    RequestFilter.valueOf(l[6]),
                    SettingsGroup.entries.firstOrNull { it.name == l[7] } ?: SettingsGroup.DeviceSetup,
                )
            },
        )
    }
}
