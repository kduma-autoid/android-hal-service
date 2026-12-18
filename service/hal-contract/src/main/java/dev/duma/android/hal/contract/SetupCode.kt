package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable

/**
 * A barcode the user shows to the plugin's own scanner to change its configuration, such as its USB interface. A
 * plugin lists them in [HalPlugin.getSetupCodes]; hal-service lets the user pick one and shows it full screen.
 * They are part of the plugin's documentation, not of its API.
 */
@Serializable
data class SetupCode(
    /** Stable id, unique within the plugin; [PluginNotice.setupCodes] refers to it. */
    val id: String,
    val title: String,
    val description: String = "",
    /** The text the barcode encodes. */
    val content: String,
    val format: Format = Format.CODE128,
    /**
     * Code 128 only: the code starts with FNC3 (Reader Initialisation / ReaderInit). Newland scanners act on a setup
     * code only with it; without it they read the text as an ordinary code.
     */
    val readerInit: Boolean = false,
    /** Heading the list groups codes under; null for none. */
    val group: String? = null,
) {
    @Serializable
    enum class Format { CODE128, QR_CODE }
}
