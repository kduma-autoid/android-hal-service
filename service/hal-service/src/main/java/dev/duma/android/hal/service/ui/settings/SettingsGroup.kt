package dev.duma.android.hal.service.ui.settings

/**
 * The five groups of Settings (round 9, 7A), in display order. [key] is what deep links name
 * (`settings/<key>`). [DeviceSetup] is the stable target of onboarding, "Needs attention" links and the Quick
 * Settings tile's long press; [Developer] exists in development builds only.
 */
enum class SettingsGroup(val key: String) {
    DeviceSetup("device-setup"),
    Security("security"),
    Widget("widget"),
    Developer("developer"),
    About("about");

    companion object {
        fun fromKey(key: String): SettingsGroup? = entries.firstOrNull { it.key == key }

        /** Groups the build shows. */
        fun visible(development: Boolean): List<SettingsGroup> = entries.filter { it != Developer || development }
    }
}
