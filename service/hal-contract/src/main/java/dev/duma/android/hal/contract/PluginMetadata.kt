package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a plugin tells the host about itself over AIDL ([IHardwarePlugin.getMetadataJson]):
 * `{"pluginId":"…","version":1,"build":{"versionCode":20,"versionName":"0.0.17"}}`.
 * [build] is absent for plugins built without build info.
 */
@Serializable
data class PluginMetadata(
    val pluginId: String,
    val version: Int,
    val build: PluginBuildInfo? = null,
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        // Lenient on read: a newer bundle may add fields. Absent optional fields are not written.
        private val json = Json { ignoreUnknownKeys = true }

        /** Parses [text]; `null` for null/blank/malformed input. */
        fun fromJson(text: String?): PluginMetadata? {
            if (text.isNullOrBlank()) return null
            return try {
                json.decodeFromString(serializer(), text)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Version of the [IHardwarePlugin] AIDL contract implemented by this hal-contract build. */
object PluginContract {
    /**
     * 1 = original transactions (up to getKeyboardFilterRulesJson), no version query (reported as 0
     * by [AidlPluginAdapter] for bundles that lack `getContractVersion`).
     * 2 = adds `getMetadataJson` and `getContractVersion`.
     * 3 = adds `executePayload` (HalPayload/HalResponse: params and results of any size, streamed
     *     above 64 KiB) and `IPluginContext.onInitialized` (the provider reports how an initialize
     *     ended, so HAL can fail over; a provider that never reports counts as initialized).
     * 4 = adds permission controllers and host callbacks, including extended availability reasons.
     */
    const val CONTRACT_VERSION = 4
}
