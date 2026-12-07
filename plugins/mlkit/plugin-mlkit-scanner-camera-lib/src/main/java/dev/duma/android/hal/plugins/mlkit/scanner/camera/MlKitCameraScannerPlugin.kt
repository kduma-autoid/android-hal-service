package dev.duma.android.hal.plugins.mlkit.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import dev.duma.android.hal.plugins.common.camerascanner.CameraScannerPlugin
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings

/**
 * A camera barcode scanner on any device with a camera, decoded by Google ML Kit (bundled model, no Google Play
 * services). See docs/spec/camera-scanner.md.
 */
class MlKitCameraScannerPlugin(appContext: Context? = null) : CameraScannerPlugin(appContext, ::MlKitDecoder) {
    override val pluginId = ID
    override val version = 1
    override val decoderSettings: DecoderSettings = MlKitSettings
    override val displayName = "ML Kit: Scanner (Camera)"
    override val pluginDescription =
        "Reads barcodes with the device camera on any device, decoded by Google ML Kit (bundled, no Google Play services). " +
            "Reads well at an angle and from afar; no GS1 DataBar, Micro QR or AIM modifiers."
    // Below the Sunmi camera scanner (40), above zxing-cpp (30): it read the most codes in HAL's tests.
    override val priority = 35
    override val unsupportedMessage = "This device has no camera"
    override val exampleDecoderVersion = "ML Kit barcode-scanning 17.3.0 (bundled)"
    override val aimIdDescription =
        "aimId is derived from the symbology (ML Kit reports no AIM id). data is ML Kit's decoded text, so binary payloads are not exact."

    override fun isSupportedOn(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    companion object {
        const val ID = "mlkit.scanner.camera"
    }
}
