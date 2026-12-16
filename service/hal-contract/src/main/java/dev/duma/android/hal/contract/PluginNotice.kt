package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable

/**
 * Something about a plugin's hardware the user should know or fix, such as a scanner left in a mode HAL can only partly
 * use. A plugin publishes its current notices with [PluginContext.setNotices]; hal-service shows them on the plugin's
 * detail screen and counts them in the hardware list. Notices are not part of the plugin's API: clients never see them.
 */
@Serializable
data class PluginNotice(
    /** Stable id, unique within the plugin. */
    val id: String,
    val level: Level,
    val title: String,
    val description: String = "",
    /** Ids of the plugin's [SetupCode]s that fix it, offered next to the notice; empty when none apply. */
    val setupCodes: List<String> = emptyList(),
) {
    @Serializable
    enum class Level { INFO, WARNING, ERROR }
}
