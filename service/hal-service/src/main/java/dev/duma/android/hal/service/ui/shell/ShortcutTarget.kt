package dev.duma.android.hal.service.ui.shell

import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.state.SetupRow

/**
 * Screens the launcher's app shortcuts, the Quick Settings tile and the home-screen widget open directly
 * (improvements #8b and #13b). The key travels in [MainActivity.EXTRA_TARGET]. Two families:
 *
 * - legacy keys of the app shortcuts: [TOKENS], [DEVICE_SETUP], [DIAGNOSTICS];
 * - path keys (the widget): `overview`, `hardware/interface/<id>`, `hardware/interfaces`,
 *   `hardware/plugin/<id>`, `hardware/plugins`, `access/requests[?filter=not_shown]`, `access/tokens`,
 *   `settings/<group>` (`device-setup[#<SetupRow>]`, `security`, `widget`, `developer`, `about`),
 *   `settings/developer/server`, `connections`.
 *
 * Round 9 moved the targets: [DEVICE_SETUP] and `settings/device-setup` open the group "Device and permissions" of
 * the Settings hub (the stable target of onboarding, "Needs attention" and the tile's long press), and Server settings
 * moved from Connections to Settings -> For developers (`connections/server` of older widgets still works).
 */
object ShortcutTarget {
    const val TOKENS = "tokens"
    const val DEVICE_SETUP = "device_setup"
    const val DIAGNOSTICS = "diagnostics"

    const val OVERVIEW = "overview"
    const val HARDWARE_INTERFACES = "hardware/interfaces"
    const val HARDWARE_PLUGINS = "hardware/plugins"
    /** Written by older widgets (round 8): the Issues filter is gone, the Problems section is at the top of the list anyway. */
    private const val LEGACY_HARDWARE_PLUGINS_ISSUES = "hardware/plugins?filter=issues"
    const val ACCESS_REQUESTS = "access/requests"
    const val ACCESS_TOKENS = "access/tokens"
    const val SETTINGS_DEVICE_SETUP = "settings/device-setup"
    const val SETTINGS_SERVER = "settings/developer/server"

    /** Written by widgets of rounds 1 to 8. */
    private const val LEGACY_CONNECTIONS_SERVER = "connections/server"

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
            null -> if (target.tab == HardwareTab.Interfaces) HARDWARE_INTERFACES else HARDWARE_PLUGINS
        }
        NavTarget.ServerSettings -> SETTINGS_SERVER
        is NavTarget.Access -> when (target.tab) {
            AccessTab.Requests ->
                if (target.filter == RequestFilter.NotShown) "$ACCESS_REQUESTS?filter=not_shown" else ACCESS_REQUESTS
            else -> ACCESS_TOKENS
        }
        is NavTarget.DeviceSetup -> "$SETTINGS_DEVICE_SETUP#${target.row.name}"
        is NavTarget.Settings -> "settings/${target.group.key}"
    }

    /**
     * Moves a fresh [nav] to the screen named by [key]; unknown or null keys leave it where it is. Settings -> For
     * developers and Server settings exist in development builds only, so a link to them (a widget or shortcut
     * written by another build) does nothing when [development] is false.
     */
    fun apply(nav: AppNavState, key: String?, development: Boolean = BuildConfig.DEVELOPMENT) {
        when (key) {
            null -> return
            TOKENS, ACCESS_TOKENS -> nav.open(NavTarget.Access(AccessTab.Tokens))
            DEVICE_SETUP, SETTINGS_DEVICE_SETUP -> nav.open(NavTarget.Settings(SettingsGroup.DeviceSetup))
            DIAGNOSTICS -> nav.push(Screen.Diagnostics)
            OVERVIEW -> nav.select(MainDestination.Overview)
            HARDWARE_INTERFACES -> nav.open(NavTarget.Hardware(HardwareTab.Interfaces))
            HARDWARE_PLUGINS, LEGACY_HARDWARE_PLUGINS_ISSUES -> nav.open(NavTarget.Hardware(HardwareTab.Plugins))
            ACCESS_REQUESTS -> nav.open(NavTarget.Access(AccessTab.Requests))
            "$ACCESS_REQUESTS?filter=not_shown" -> nav.open(NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown))
            "connections" -> nav.select(MainDestination.Connections)
            SETTINGS_SERVER, LEGACY_CONNECTIONS_SERVER -> if (development) nav.open(NavTarget.ServerSettings)
            else -> when {
                key.startsWith("$SETTINGS_DEVICE_SETUP#") -> {
                    val row = SetupRow.entries.firstOrNull { it.name == key.substringAfter('#') }
                    nav.openSettings(SettingsGroup.DeviceSetup, row)
                }
                key.startsWith("settings/") ->
                    SettingsGroup.fromKey(key.removePrefix("settings/"))
                        ?.takeIf { it in SettingsGroup.visible(development) }
                        ?.let { nav.open(NavTarget.Settings(it)) }
                key.startsWith("hardware/interface/") ->
                    nav.open(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(key.removePrefix("hardware/interface/"))))
                key.startsWith("hardware/plugin/") ->
                    nav.open(NavTarget.Hardware(HardwareTab.Plugins, HardwareRef.Plugin(key.removePrefix("hardware/plugin/"))))
            }
        }
    }
}
