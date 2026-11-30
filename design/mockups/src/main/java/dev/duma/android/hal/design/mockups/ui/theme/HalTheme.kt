package dev.duma.android.hal.design.mockups.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

val LocalHalColors = staticCompositionLocalOf<HalColors> { error("HalTheme not provided") }

object HalTheme {
    val colors: HalColors @Composable @ReadOnlyComposable get() = LocalHalColors.current
}

/** Monospace styles for ids, URLs, JSON (spec 5.2). */
object HalType {
    val monoBody: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val monoSmall: TextStyle
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
}

@Composable
fun HalTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHalColors provides halColors(darkTheme)) {
        MaterialTheme(colorScheme = halColorScheme(darkTheme), typography = Typography(), content = content)
    }
}
