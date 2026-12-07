package dev.duma.android.hal.service.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

/** Brand seed colour (spec 5.1). */
val HalSeed = Color(0xFF4C5CF5)

/** Semantic roles Material 3 lacks (spec 5.1): success and warning, each with container pairs. */
@Immutable
data class HalColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

private fun c(rgb: Long) = Color(0xFF000000 or rgb)

fun halColors(dark: Boolean): HalColors = if (dark) {
    HalColors(
        success = c(0x93D5A2), onSuccess = c(0x003919), successContainer = c(0x0C5129), onSuccessContainer = c(0xAEF2BC),
        warning = c(0xF5BE48), onWarning = c(0x402D00), warningContainer = c(0x5C4300), onWarningContainer = c(0xFFDEA3),
    )
} else {
    HalColors(
        success = c(0x2A6B3F), onSuccess = c(0xFFFFFF), successContainer = c(0xAEF2BC), onSuccessContainer = c(0x00210E),
        warning = c(0x7A5900), onWarning = c(0xFFFFFF), warningContainer = c(0xFFDEA3), onWarningContainer = c(0x261900),
    )
}

/**
 * The brand colour scheme. Decision (spec 5.1): material-kolor TonalSpot generated from [HalSeed], with the
 * primary roles overridden so the brand indigo stays recognisable (TonalSpot would grey it out). Dynamic
 * colour is deliberately NOT used: the brand, the grant dialog's identity and stable screenshots all need a
 * fixed scheme. All colour generation lives in this file.
 */
fun halColorScheme(dark: Boolean): ColorScheme {
    val base = dynamicColorScheme(seedColor = HalSeed, isDark = dark, style = PaletteStyle.TonalSpot)
    val primary = if (dark) c(0xBAC3FF) else c(0x4C5CF5)
    return base.copy(
        primary = primary,
        onPrimary = if (dark) c(0x08218A) else c(0xFFFFFF),
        primaryContainer = if (dark) c(0x293CA0) else c(0xDEE0FF),
        onPrimaryContainer = if (dark) c(0xDEE0FF) else c(0x00105C),
        inversePrimary = if (dark) c(0x4C5CF5) else c(0xBAC3FF),
        surfaceTint = primary,
    )
}
