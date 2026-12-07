package dev.duma.android.hal.plugins.sunmi.scanner.camera

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.stripExperimental
import dev.duma.android.hal.plugins.common.camerascanner.AndroidScanUi
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.Camera2FrameSource
import dev.duma.android.hal.plugins.common.camerascanner.CameraScannerPlugin
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.FrameSource
import dev.duma.android.hal.plugins.common.camerascanner.ScanUi
import dev.duma.android.hal.plugins.common.feedback.Beeper
import dev.duma.android.hal.plugins.sunmi.scanner.camera.decoder.SunmiImageDecoder

/**
 * The built-in camera scanner of Sunmi devices (D3 Mini, T2 Mini and others with a camera), decoded in software by
 * Sunmi's Camera-Based Barcode Scanner SDK. No Sunmi UI: HAL streams camera frames to the decoder with the camera's
 * light on as the scan light. See docs/spec/sunmi-camera-scanner.md.
 */
class SunmiCameraScannerPlugin internal constructor(
    appContext: Context?,
    newBeeper: (Context) -> Beeper,
    newDecoder: () -> BarcodeDecoder,
    newFrameSource: (Context) -> FrameSource,
    ui: ScanUi,
) : CameraScannerPlugin(appContext, newBeeper, newDecoder, newFrameSource, ui) {
    constructor(appContext: Context? = null) : this(appContext, ::Beeper, ::SunmiImageDecoder, ::Camera2FrameSource, AndroidScanUi())

    override val pluginId = ID
    override val version = 2
    override val decoderSettings: DecoderSettings = CameraScanSettings
    override val displayName = "Sunmi: Scanner (Camera)"
    override val pluginDescription =
        "Reads barcodes with the device camera, decoded by Sunmi's camera scanner SDK with no Sunmi UI. On the D3 Mini and T2 Mini this is the built-in scanner."
    // Highest of the camera scanners (its decoder is made for these devices), below the scanner heads.
    override val priority = 40
    override val unsupportedMessage = "This is not a Sunmi device with a camera"
    override val exampleDecoderVersion = "V1.5.8 (jar V1.3.0)"
    override val optionsDescription = "ISBN conversion of EAN-13 and reading of inverse (light on dark) 2D codes."

    override fun isSupportedOn(context: Context): Boolean =
        Build.BRAND.equals("SUNMI", ignoreCase = true) && context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    override fun getDescriptor(): PluginDescriptor = super.getDescriptor().let { if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental() }

    companion object {
        const val ID = "sunmi.scanner.camera"

        internal fun lightByDefault(model: String?): Boolean = CameraScannerPlugin.lightByDefault(model)
    }
}
