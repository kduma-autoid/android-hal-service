package dev.duma.android.hal.plugins.sunmi.nfc

/** Builds the modules snapshot from the SDK module list, Sunmi settings and the main display. */
internal class NfcAntennaSnapshotEngine {
    private var state = NfcState.INITIALIZING
    private var modules: List<CachedNfcModule> = emptyList()
    private var settings = SettingsSnapshot.UNREADABLE
    private var display: DisplaySnapshot = DisplaySnapshot.Unavailable

    @Synchronized
    fun beginInitialization() {
        state = NfcState.INITIALIZING
        modules = emptyList()
    }

    @Synchronized
    fun markReady(newModules: List<CachedNfcModule>) {
        modules = newModules.toList()
        state = NfcState.READY
    }

    @Synchronized
    fun markUnavailable() {
        modules = emptyList()
        state = NfcState.UNAVAILABLE
    }

    @Synchronized
    fun updateEnvironment(newSettings: SettingsSnapshot, newDisplay: DisplaySnapshot) {
        settings = newSettings
        display = newDisplay
    }

    @Synchronized
    fun isReady(): Boolean = state == NfcState.READY

    /** The built-in module, the target of `switchModule` without an SN. */
    @Synchronized
    fun hostSn(): String? = modules.firstOrNull { NfcModuleType.fromSdk(it.sdkType) == NfcModuleType.HOST }?.sn

    @Synchronized
    fun hasModule(sn: String): Boolean = modules.any { it.sn == sn }

    @Synchronized
    fun snapshot(): NfcModulesSnapshot {
        val hostLocation by lazy {
            if (!settings.readable) {
                LocationResolution.Unavailable(LocationUnavailableReason.SETTINGS_UNREADABLE)
            } else {
                NfcAntennaGeometry.resolve(settings.locationJson, display)
            }
        }
        return NfcModulesSnapshot(
            state = state,
            controller = settings.controller,
            // peripheralmanager repeats the shared value on every module with a watermark
            // and reports -1 for a module without one (seen on an accessory).
            watermarkAlpha = modules.firstOrNull { it.watermarkAlpha >= 0 }?.watermarkAlpha,
            modules = modules.map { module ->
                val type = NfcModuleType.fromSdk(module.sdkType)
                val resolution = if (type == NfcModuleType.HOST) {
                    hostLocation
                } else {
                    LocationResolution.Unavailable(LocationUnavailableReason.NOT_BUILT_IN)
                }
                NfcModuleSnapshot(
                    sn = module.sn,
                    type = type,
                    selected = module.selected,
                    hasWatermark = module.watermarkAlpha >= 0,
                    location = (resolution as? LocationResolution.Resolved)?.location,
                    locationUnavailableReason = (resolution as? LocationResolution.Unavailable)?.reason
                )
            }
        )
    }
}
