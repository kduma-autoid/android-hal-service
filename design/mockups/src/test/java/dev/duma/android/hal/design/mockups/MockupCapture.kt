package dev.duma.android.hal.design.mockups

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import org.robolectric.RuntimeEnvironment
import java.io.File

enum class MockDevice(
    val id: String,
    val size: String,
    val orientation: String,
    val density: String,
    val gestureNav: Boolean,
) {
    Phone("phone", "w411dp-h891dp", "port", "xxhdpi", true),
    /** Same phone, tall window: renders a whole scrolling list ("-full" mockups). */
    PhoneTall("phone", "w411dp-h2400dp", "port", "xxhdpi", true),
    /** Phone, 1200dp tall: for screens whose interesting part is below the 891dp fold (10b). */
    PhoneMid("phone", "w411dp-h1250dp", "port", "xxhdpi", true),
    Pos("pos", "w1280dp-h800dp", "land", "mdpi", false),
    /** Round 9 phone: the owner's L3, 360x800dp at xhdpi (720x1600 px). */
    Phone360("phone", "w360dp-h800dp", "port", "xhdpi", true),
    /** Round 9 tablet: CPad, 1280x800dp landscape at mdpi. */
    Tablet("tablet", "w1280dp-h800dp", "land", "mdpi", false),
    /** Sunmi FLEX 3: 1920x1080 px at 204 dpi = 1506x847 dp landscape. */
    Flex3("flex3", "w1506dp-h847dp", "land", "204dpi", false);

    /** Qualifiers in Android's required order: size, orientation, night mode, density. */
    fun qualifiers(dark: Boolean) = "$size-$orientation-${if (dark) "night" else "notnight"}-$density"
}

const val MOCKUP_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/proposed"

fun createMockupRule(): ComposeTestRule = createEmptyComposeRule()

/**
 * Renders [content] (no fake status/nav bars) and writes
 * `<name>-<device>-<light|dark>.png` to [MOCKUP_OUT_DIR]. Call from a Robolectric NATIVE-graphics test
 * that owns [rule] (see [createMockupRule]); the activity is launched here, after the qualifiers are
 * applied, so window size class and density match the device.
 */
fun captureMockup(
    rule: ComposeTestRule,
    name: String,
    device: MockDevice,
    dark: Boolean,
    fontScale: Float = 1f,
    outDir: String = MOCKUP_OUT_DIR,
    content: @Composable () -> Unit,
) {
    RuntimeEnvironment.setQualifiers(device.qualifiers(dark))
    val scenario = ActivityScenario.launch(ComponentActivity::class.java)
    scenario.onActivity { a ->
        a.setContent { HalTheme(darkTheme = dark) { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) { content() }
        } } }
    }
    rule.waitForIdle()
    File(outDir).mkdirs()
    rule.onRoot().captureRoboImage(
        "$outDir/$name-${device.id}-${if (dark) "dark" else "light"}.png",
    )
    scenario.close()
}

