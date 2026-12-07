package dev.duma.android.hal.service.ui.theme

import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * Edge-to-edge with both system bars fully transparent. Without this, 3-button navigation gets a translucent
 * contrast scrim from the system (API 29+), so the strip under the app's bottom `NavigationBar` had another
 * colour than the bar. The app's own container colour now fills behind the inset (M3 `NavigationBar` pads for
 * the navigation bars inside its container; screens without a bottom bar sit on the `surface` background).
 * [SystemBarStyle.auto] picks dark icons on the light theme and light icons on the dark theme.
 */
fun ComponentActivity.enableTransparentEdgeToEdge() {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
    )
    // enableEdgeToEdge turns this off itself on recent versions; be explicit, the scrim is the whole bug.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
}
