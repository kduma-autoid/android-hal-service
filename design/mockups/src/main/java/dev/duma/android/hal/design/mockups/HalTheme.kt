package dev.duma.android.hal.design.mockups

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.dynamicColorScheme
import com.materialkolor.ktx.harmonize

/** Brand seed colour; the whole tonal palette is generated from it (Material Color Utilities, TonalSpot). */
val HalSeed = Color(0xFF4C5CF5)

/** Semantic status colours that Material 3 has no roles for, harmonized towards the seed. */
@Immutable
data class HalExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
)

val LocalHalExtendedColors = staticCompositionLocalOf<HalExtendedColors> {
    error("HalTheme not provided")
}

object HalTheme {
    val extended: HalExtendedColors
        @Composable @ReadOnlyComposable get() = LocalHalExtendedColors.current
}

private fun extendedColors(dark: Boolean, scheme: ColorScheme): HalExtendedColors {
    val seed = scheme.primary
    fun h(c: Long) = Color(c).harmonize(seed)
    return if (dark) HalExtendedColors(
        success = h(0xFF7BDB8F), onSuccess = h(0xFF00391A),
        successContainer = h(0xFF0B5129), onSuccessContainer = h(0xFF97F8A9),
        warning = h(0xFFFFB95C), onWarning = h(0xFF472A00),
        warningContainer = h(0xFF654000), onWarningContainer = h(0xFFFFDDB4),
        neutralContainer = scheme.surfaceContainerHighest, onNeutralContainer = scheme.onSurfaceVariant,
    ) else HalExtendedColors(
        success = h(0xFF1B7F3B), onSuccess = Color.White,
        successContainer = h(0xFFB6F2C0), onSuccessContainer = h(0xFF00210C),
        warning = h(0xFF8A5100), onWarning = Color.White,
        warningContainer = h(0xFFFFDDB4), onWarningContainer = h(0xFF2B1700),
        neutralContainer = scheme.surfaceContainerHighest, onNeutralContainer = scheme.onSurfaceVariant,
    )
}

@Composable
fun HalTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> dynamicColorScheme(seedColor = HalSeed, isDark = darkTheme)
    }
    CompositionLocalProvider(LocalHalExtendedColors provides extendedColors(darkTheme, scheme)) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
