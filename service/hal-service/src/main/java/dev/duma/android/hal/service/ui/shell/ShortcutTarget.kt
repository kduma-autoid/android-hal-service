package dev.duma.android.hal.service.ui.shell

import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.PluginFilter
import dev.duma.android.hal.service.ui.state.SetupRow

/**
 * Screens the launcher's app shortcuts, the Quick Settings tile and the home-screen widget open directly
 * (improvements #8b and #13b). The key travels in [MainActivity.EXTRA_TARGET]. Two families:
 *
 * - legacy keys of the app shortcuts: [TOKENS], [DEVICE_SETUP], [DIAGNOSTICS];
 * - path keys (the widget): `overview`, `hardware/interface/<id>`, `hardware/interfaces`,
 *   `hardware/plugin/<id>`, `hardware/plugins[?filter=issues]`, `access/requests[?filter=not_shown]`,
 *   `access/tokens`, `settings/device-setup[#<SetupRow>]`, `connections`, `connections/server`.
 */
object ShortcutTarget {
    const val TOKENS = "tokens"
    const val DEVICE_SETUP = "device_setup"
    const val DIAGNOSTICS = "diagnostics"

    const val OVERVIEW = "overview"
    const val HARDWARE_INTERFACES = "hardware/interfaces"
    const val HARDWARE_PLUGINS = "hardware/plugins"
    const val HARDWARE_PLUGINS_ISSUES = "hardware/plugins?filter=issues"
    const val ACCESS_REQUESTS = "access/requests"
    const val ACCESS_TOKENS = "access/tokens"
    const val SETTINGS_DEVICE_SETUP = "settings/device-setup"

    fun interfaceKey(id: String) = "hardware/interface/$id"

    /** The key that opens [target]; the inverse of what [apply] understands. */
    fun keyOf(target: NavTarget): String = when (target) {
        is NavTarget.Destination -> when (target.destination) {
            MainDestination.Overview -> OVERVIEW
            MainDestination.Hardware -> HARDWARE_PLUGINS
            MainDestination.Connections -> "connections"
            MainDestination.Access -> ACCESS_TOKENS
        }
        is NavTarget.Hardware -> when (val ref = target.ref) {
            is HardwareRef.Interface -> interfaceKey(ref.id)
            is HardwareRef.Plugin -> "hardware/plugin/${ref.id}"
            null ->
                if (target.tab == HardwareTab.Interfaces) HARDWARE_INTERFACES
                else if (target.filter == PluginFilter.Issues) HARDWARE_PLUGINS_ISSUES
                else HARDWARE_PLUGINS
        }
        NavTarget.ServerSettings -> "connections/server"
        is NavTarget.Access -> when (target.tab) {
            AccessTab.Requests ->
                if (target.filter == RequestFilter.NotShown) "$ACCESS_REQUESTS?filter=not_shown" else ACCESS_REQUESTS
            else -> ACCESS_TOKENS
        }
        is NavTarget.DeviceSetup -> "$SETTINGS_DEVICE_SETUP#${target.row.name}"
    }

    /** Moves a fresh [nav] to the screen named by [key]; unknown or null keys leave it where it is. */
    fun apply(nav: AppNavState, key: String?) {
        when (key) {
            null -> return
            TOKENS, ACCESS_TOKENS -> nav.open(NavTarget.Access(AccessTab.Tokens))
            DEVICE_SETUP -> nav.push(Screen.Settings)
            DIAGNOSTICS -> nav.push(Screen.Diagnostics)
            OVERVIEW -> nav.select(MainDestination.Overview)
            HARDWARE_INTERFACES -> nav.open(NavTarget.Hardware(HardwareTab.Interfaces))
            HARDWARE_PLUGINS -> nav.open(NavTarget.Hardware(HardwareTab.Plugins))
            HARDWARE_PLUGINS_ISSUES -> nav.open(NavTarget.Hardware(HardwareTab.Plugins, filter = PluginFilter.Issues))
            ACCESS_REQUESTS -> nav.open(NavTarget.Access(AccessTab.Requests))
            "$ACCESS_REQUESTS?filter=not_shown" -> nav.open(NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown))
            "connections" -> nav.select(MainDestination.Connections)
            "connections/server" -> nav.open(NavTarget.ServerSettings)
            SETTINGS_DEVICE_SETUP -> nav.push(Screen.Settings)
            else -> when {
                key.startsWith("$SETTINGS_DEVICE_SETUP#") -> {
                    val row = SetupRow.entries.firstOrNull { it.name == key.substringAfter('#') }
                    nav.push(Screen.Settings, row)
                }
                key.startsWith("hardware/interface/") ->
                    nav.open(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(key.removePrefix("hardware/interface/"))))
                key.startsWith("hardware/plugin/") ->
                    nav.open(NavTarget.Hardware(HardwareTab.Plugins, HardwareRef.Plugin(key.removePrefix("hardware/plugin/"))))
            }
        }
    }
}
