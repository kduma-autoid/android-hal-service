package dev.duma.android.hal.design.mockups.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

/** Brand seed colour. */
val HalSeed = Color(0xFF4C5CF5)

/**
 * Colour generation lives ONLY in this file. Decision: material-kolor TonalSpot from [HalSeed] with the
 * primary roles overridden so the brand indigo is recognisable ([ActiveColorMode] is the one-line switch;
 * [HalColorMode.Kolor] with `overridePrimary = false` gives the raw generated scheme, any other style also works).
 */
data class HalColorMode(val style: PaletteStyle, val overridePrimary: Boolean)

/** ONE-LINE SWITCH, e.g. `HalColorMode(PaletteStyle.Vibrant, false)`. */
val ActiveColorMode = HalColorMode(PaletteStyle.TonalSpot, overridePrimary = true)

/** Semantic roles Material 3 lacks (spec 5.1). */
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

private fun c(v: Long) = Color(0xFF000000 or v)

fun halColors(dark: Boolean) = if (dark) HalColors(
    success = c(0x93D5A2), onSuccess = c(0x003919), successContainer = c(0x0C5129), onSuccessContainer = c(0xAEF2BC),
    warning = c(0xF5BE48), onWarning = c(0x402D00), warningContainer = c(0x5C4300), onWarningContainer = c(0xFFDEA3),
) else HalColors(
    success = c(0x2A6B3F), onSuccess = c(0xFFFFFF), successContainer = c(0xAEF2BC), onSuccessContainer = c(0x00210E),
    warning = c(0x7A5900), onWarning = c(0xFFFFFF), warningContainer = c(0xFFDEA3), onWarningContainer = c(0x261900),
)

fun halColorScheme(dark: Boolean, mode: HalColorMode = ActiveColorMode): ColorScheme {
    val base = dynamicColorScheme(seedColor = HalSeed, isDark = dark, style = mode.style)
    if (!mode.overridePrimary) return base
    val p = if (dark) c(0xBAC3FF) else c(0x4C5CF5)
    return base.copy(
        primary = p,
        onPrimary = if (dark) c(0x08218A) else c(0xFFFFFF),
        primaryContainer = if (dark) c(0x293CA0) else c(0xDEE0FF),
        onPrimaryContainer = if (dark) c(0xDEE0FF) else c(0x00105C),
        inversePrimary = if (dark) c(0x4C5CF5) else c(0xBAC3FF),
        surfaceTint = p,
    )
}
