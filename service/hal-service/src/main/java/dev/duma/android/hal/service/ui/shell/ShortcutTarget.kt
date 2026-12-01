package dev.duma.android.hal.service.ui.shell

import dev.duma.android.hal.service.ui.access.AccessTab

/** Screens the launcher's app shortcuts open directly (improvement #8b). */
object ShortcutTarget {
    const val TOKENS = "tokens"
    const val DEVICE_SETUP = "device_setup"
    const val DIAGNOSTICS = "diagnostics"

    /** Moves a fresh [nav] to the screen named by [key]; unknown or null keys leave it at Overview. */
    fun apply(nav: AppNavState, key: String?) {
        when (key) {
            TOKENS -> nav.open(NavTarget.Access(AccessTab.Tokens))
            DEVICE_SETUP -> nav.push(Screen.Settings)
            DIAGNOSTICS -> nav.push(Screen.Diagnostics)
        }
    }
}
