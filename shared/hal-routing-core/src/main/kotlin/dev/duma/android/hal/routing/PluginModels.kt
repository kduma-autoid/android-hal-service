package dev.duma.android.hal.routing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a plugin implementation comes from (plan section 4). Wire names are stable. */
@Serializable
enum class PluginSource(val wireName: String) {
    /** Compiled into HAL Service itself. */
    @SerialName("built_in") BUILT_IN("built_in"),

    /** Shipped in a separate bundle APK discovered by HAL Service. */
    @SerialName("external") EXTERNAL("external"),

    /** Embedded in an application using the client SDK. */
    @SerialName("app_embedded") APP_EMBEDDED("app_embedded");

    companion object {
        /** Parses a wire name case-insensitively; returns null for null or unknown values. */
        fun fromWire(s: String?): PluginSource? =
            if (s == null) null else entries.firstOrNull { it.wireName.equals(s, ignoreCase = true) }
    }
}

/** Lifecycle state of one implementation candidate. Only STANDBY, ACTIVATING and ACTIVE are eligible. */
@Serializable
enum class CandidateState { DISCOVERED, INSPECTING, UNSUPPORTED, STANDBY, ACTIVATING, ACTIVE, FAILED, REMOVED }

/**
 * One concrete implementation of a plugin id offered by some source.
 *
 * [buildVersionCode] is null for legacy implementations that carry no build metadata (plan section 5);
 * they rank below any candidate that has it.
 */
@Serializable
data class PluginCandidate(
    val pluginId: String,
    /** BUILT_IN: "builtin:<pluginId>"; others: ComponentName.flattenToShortString(). */
    val sourceId: String,
    val source: PluginSource,
    val packageName: String?,
    val componentName: String?,
    /** HalPlugin.version. */
    val pluginVersion: Int,
    /** Null = legacy (no metadata). */
    val buildVersionCode: Long?,
    val buildVersionName: String?,
    val supported: Boolean,
    val state: CandidateState,
    val contractCompatible: Boolean = true,
    val connectable: Boolean = true,
    val lastError: String? = null,
    /** App label for UI. */
    val label: String? = null,
)

/** All candidates for one plugin id plus the currently active and user-preferred source ids. */
@Serializable
data class PluginSlot(
    val pluginId: String,
    val candidates: List<PluginCandidate>,
    val activeSourceId: String?,
    val preferredSourceId: String?,
)

/** Why [ImplementationSelection.winner] won; drives UI explanations. */
@Serializable
enum class SelectionReason {
    NONE, ONLY_CANDIDATE, PREFERRED, NEWEST_BUILD, HAS_BUILD_METADATA,
    NEWEST_LEGACY_VERSION, SOURCE_PRIORITY, SOURCE_ID_ORDER
}

/** Result of [ImplementationSelector.select]. */
@Serializable
data class ImplementationSelection(
    val winner: PluginCandidate?,
    /** Eligible candidates, best first. */
    val ranking: List<PluginCandidate>,
    val reason: SelectionReason,
    /** A preference exists but that candidate is missing or ineligible, so selection fell back. */
    val preferredUnavailable: Boolean,
)
