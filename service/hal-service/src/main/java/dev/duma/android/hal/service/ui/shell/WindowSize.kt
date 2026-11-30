package dev.duma.android.hal.service.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import dev.duma.android.hal.service.BuildConfig

/** Window width breakpoints in dp (spec 5.4, v2/A). */
object Breakpoints {
    /** NavigationRail instead of NavigationBar. */
    const val Rail = 600
    /** Status + Stop move into the app bar; Overview gets two columns. */
    const val AppBarStatus = 840
    /** Overview gets three columns. */
    const val ThreeColumns = 1200
}

@Composable
fun windowWidthDp(): Int = LocalConfiguration.current.screenWidthDp

/**
 * Larger touch targets (improvement #5): on the sunmi flavour and on windows of 840dp and wider (POS
 * terminals, often used fast or with gloves). Buttons 56dp, list rows at least 72dp.
 */
@Composable
fun isComfortable(): Boolean = BuildConfig.FLAVOR.contains("sunmi", ignoreCase = true) || windowWidthDp() >= Breakpoints.AppBarStatus

val LocalComfortable = staticCompositionLocalOf { false }
