package dev.duma.android.hal.plugins.sunmi.nfc

import org.json.JSONArray
import org.json.JSONObject

internal enum class NfcState(val wireValue: String) {
    INITIALIZING("initializing"),
    READY("ready"),
    UNAVAILABLE("unavailable")
}

internal enum class NfcController(val wireValue: String) {
    BUILTIN("builtin"),
    EXTERNAL("external"),
    UNKNOWN("unknown")
}

/** `Nfc.type` is `com.sunmi.nfc.NfcType.ordinal()` (verified on OrderPAD 3: host=0, accessory=2, subScreen=3). */
internal enum class NfcModuleType(val wireValue: String) {
    HOST("host"),
    EXT("ext"),
    ACCESSORY("accessory"),
    SUB_SCREEN("subScreen"),
    UNKNOWN("unknown");

    companion object {
        fun fromSdk(sdkType: Int): NfcModuleType = when (sdkType) {
            0 -> HOST
            1 -> EXT
            2 -> ACCESSORY
            3 -> SUB_SCREEN
            else -> UNKNOWN
        }
    }
}

internal enum class LocationUnavailableReason(val wireValue: String) {
    /** Sunmi reports the antenna location of the built-in reader only. */
    NOT_BUILT_IN("notBuiltIn"),
    MISSING_LOCATION("missingLocation"),
    INVALID_LOCATION("invalidLocation"),
    SETTINGS_UNREADABLE("settingsUnreadable"),
    DISPLAY_UNAVAILABLE("displayUnavailable"),
    UNSUPPORTED_DISPLAY_METRICS("unsupportedDisplayMetrics")
}

internal data class CachedNfcModule(
    val sn: String,
    val sdkType: Int,
    val selected: Boolean,
    val watermarkAlpha: Int
)

internal data class PixelRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

internal data class AntennaLocation(
    val displayId: Int,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val rotationDegrees: Int,
    val rect: PixelRect,
    val estimated: Boolean
)

internal data class NfcModuleSnapshot(
    val sn: String,
    val type: NfcModuleType,
    val selected: Boolean,
    val hasWatermark: Boolean,
    val location: AntennaLocation?,
    val locationUnavailableReason: LocationUnavailableReason?
)

/** Body of `sunmi.nfc.getModules` and `sunmi.nfc.modulesChanged`. */
internal data class NfcModulesSnapshot(
    val state: NfcState,
    val controller: NfcController,
    /** One value shared by every module with a watermark; null when none has one. */
    val watermarkAlpha: Int?,
    val modules: List<NfcModuleSnapshot>
) {
    fun toJson(): String = JSONObject().apply {
        put("state", state.wireValue)
        put("controller", controller.wireValue)
        put("watermarkAlpha", watermarkAlpha ?: JSONObject.NULL)
        put("modules", JSONArray().apply {
            modules.forEach { module ->
                put(JSONObject().apply {
                    put("sn", module.sn)
                    put("type", module.type.wireValue)
                    put("selected", module.selected)
                    put("hasWatermark", module.hasWatermark)
                    put("location", module.location?.toJsonObject() ?: JSONObject.NULL)
                    put(
                        "locationUnavailableReason",
                        module.locationUnavailableReason?.wireValue ?: JSONObject.NULL
                    )
                })
            }
        })
    }.toString()
}

private fun AntennaLocation.toJsonObject(): JSONObject = JSONObject().apply {
    put("displayId", displayId)
    put("displayWidthPx", displayWidthPx)
    put("displayHeightPx", displayHeightPx)
    put("rotationDegrees", rotationDegrees)
    put("rect", JSONObject().apply {
        put("x", rect.x)
        put("y", rect.y)
        put("width", rect.width)
        put("height", rect.height)
    })
    put("estimated", estimated)
}

internal data class SettingsSnapshot(
    val readable: Boolean,
    val locationJson: String?,
    val controller: NfcController
) {
    companion object {
        val UNREADABLE = SettingsSnapshot(
            readable = false,
            locationJson = null,
            controller = NfcController.UNKNOWN
        )
    }
}

internal data class DisplayMetricsSnapshot(
    val displayId: Int,
    val naturalWidthPx: Int,
    val naturalHeightPx: Int,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val rotationDegrees: Int
)

internal sealed interface DisplaySnapshot {
    data class Available(val metrics: DisplayMetricsSnapshot) : DisplaySnapshot
    data object Unavailable : DisplaySnapshot
    data object UnsupportedMetrics : DisplaySnapshot
}
