package dev.duma.android.hal.plugins.zxingcpp.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import dev.duma.android.hal.plugins.common.camerascanner.CameraScannerPlugin
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings

/**
 * A camera barcode scanner on any device with a camera, decoded by zxing-cpp (open source, no Google services). See
 * docs/spec/camera-scanner.md.
 */
class ZxingCppCameraScannerPlugin(appContext: Context? = null) : CameraScannerPlugin(appContext, ::ZxingCppDecoder) {
    override val pluginId = ID
    override val version = 1
    override val decoderSettings: DecoderSettings = ZxingCppSettings
    override val displayName = "zxing-cpp: Scanner (Camera)"
    override val pluginDescription =
        "Reads barcodes with the device camera on any device, decoded by zxing-cpp (open source, no Google services). " +
            "Reads GS1 DataBar and Micro QR and reports AIM ids; slower than ML Kit on weak devices."
    // Lowest of the camera scanners: below Sunmi's (40) and ML Kit (35).
    override val priority = 30
    override val unsupportedMessage = "This device has no camera"
    override val exampleDecoderVersion = "zxing-cpp android 3.1.1"
    override val aimIdDescription = "aimId is the one zxing-cpp reports, with modifier."

    override fun isSupportedOn(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    companion object {
        const val ID = "zxingcpp.scanner.camera"
    }
}
