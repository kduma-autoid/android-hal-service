package dev.duma.android.hal.service.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import dev.duma.android.hal.service.ui.theme.HalTheme
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Devices the UI is designed for (spec 5.4). */
enum class ScreenshotDevice(val id: String, private val size: String, private val orientation: String, private val density: String) {
    /** Typical phone, 411x891dp at xxhdpi. */
    Phone("phone", "w411dp-h891dp", "port", "xxhdpi"),
    /** Phone turned sideways: a short (< 480dp) window. */
    PhoneLandscape("phone-land", "w891dp-h411dp", "land", "xxhdpi"),
    /** Tall phone window, renders a whole scrolling list. */
    PhoneTall("phone-tall", "w411dp-h2400dp", "port", "xxhdpi"),
    /** POS terminal, 1280x800dp at mdpi. */
    Pos("pos", "w1280dp-h800dp", "land", "mdpi"),
    /** Sunmi FLEX 3: 1920x1080px at 204dpi = 1506x847dp. */
    Flex3("flex3", "w1506dp-h847dp", "land", "204dpi"),
    /** App store listing, portrait: rendered at 2x of 480x854 px. */
    StorePortrait("store-portrait", "w480dp-h854dp", "port", "xhdpi"),
    /** App store listing, landscape (16:9): rendered at 2x of 854x480 px, tall enough in dp for the grant dialog. */
    StoreLandscape("store-landscape", "w1138dp-h640dp", "land", "hdpi");

    /** Qualifiers in the order Android requires: size, orientation, night mode, density. */
    fun qualifiers(dark: Boolean, locale: String? = null) =
        (if (locale != null) "$locale-" else "") + "$size-$orientation-${if (dark) "night" else "notnight"}-$density"
}

/**
 * Base class for Compose screenshot tests. Subclasses call [captureScreen]; PNGs land in
 * `<ScreenshotConfig dir>/<subdir>/<name>-<device>-<light|dark>.png`. Skipped unless `-Phal.screenshots=true`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
abstract class ComposeScreenshotTest(private val subdir: String = "compose") {
    @get:Rule
    val rule = createEmptyComposeRule()

    @Before
    fun requireScreenshotsEnabled() = ScreenshotConfig.assumeEnabled()

    /**
     * Renders [content] in [HalTheme] on a Surface, at the size and density of [device], and writes the PNG.
     * The activity is launched after the qualifiers are applied so window size classes match the device.
     */
    fun captureScreen(
        name: String,
        device: ScreenshotDevice = ScreenshotDevice.Phone,
        dark: Boolean = false,
        fontScale: Float = 1f,
        /** Resource locale qualifier (`pl`, `de`, `b+pt+BR`); the PNG name gets it as a suffix. */
        locale: String? = null,
        /**
         * Simulates a bottom system bar (the Sunmi taskbar: 74 px, a window of its own that swallows touches):
         * the root view gets a navigation-bars inset of this many pixels and a translucent red strip marks it.
         * The PNG name gets an `-inset` suffix.
         */
        navBarPx: Int = 0,
        beforeCapture: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        RuntimeEnvironment.setQualifiers(device.qualifiers(dark, locale))
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        scenario.onActivity { activity ->
            if (navBarPx > 0) WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            activity.setContent {
                HalTheme(darkTheme = dark) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        Surface(
                            Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                content()
                                if (navBarPx > 0) {
                                    val h = with(LocalDensity.current) { (navBarPx / density).dp }
                                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(h).background(Color.Red.copy(alpha = 0.35f)))
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        if (navBarPx > 0) {
            scenario.onActivity { activity ->
                val insets = WindowInsets.Builder().setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx)).build()
                activity.window.decorView.dispatchApplyWindowInsets(insets)
            }
            rule.waitForIdle()
        }
        beforeCapture()
        rule.waitForIdle()
        val file = File(ScreenshotConfig.dir(subdir), "$name${if (navBarPx > 0) "-inset" else ""}${if (locale != null) "-" + locale.replace("+", "") else ""}-${device.id}-${if (dark) "dark" else "light"}.png")
        rule.onRoot().captureRoboImage(file.path)
        scenario.close()
    }
}
