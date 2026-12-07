package dev.duma.android.hal.service.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

val LocalHalColors = staticCompositionLocalOf<HalColors> { error("HalTheme not provided") }

/** Accessors for the parts of the theme that are not in [MaterialTheme]. */
object HalTheme {
    val colors: HalColors
        @Composable @ReadOnlyComposable get() = LocalHalColors.current
}

/** Monospace styles for ids, URLs, permissions and JSON (spec 5.2). */
object HalType {
    val monoBody: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val monoSmall: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

    /** JSON blocks: 13sp/18sp (spec 5.2). */
    val code: TextStyle
        @Composable @ReadOnlyComposable
        get() = monoSmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
}

/** HAL Service theme: brand scheme (static, no dynamic colour), M3 type scale, extended colours. */
@Composable
fun HalTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colorScheme = remember(darkTheme) { halColorScheme(darkTheme) }
    val halColors = remember(darkTheme) { halColors(darkTheme) }
    CompositionLocalProvider(LocalHalColors provides halColors) {
        MaterialTheme(colorScheme = colorScheme, typography = Typography(), content = content)
    }
}
