package dev.duma.android.hal.design.mockups

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    Pos("pos", "w1280dp-h800dp", "land", "mdpi", false);

    /** Qualifiers in Android's required order: size, orientation, night mode, density. */
    fun qualifiers(dark: Boolean) = "$size-$orientation-${if (dark) "night" else "notnight"}-$density"
}

const val MOCKUP_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/proposed"

fun createMockupRule(): ComposeTestRule = createEmptyComposeRule()

/**
 * Renders [content] inside a fake device frame (status bar + nav strip) and writes
 * `<name>-<device>-<light|dark>.png` to [MOCKUP_OUT_DIR]. Call from a Robolectric NATIVE-graphics test
 * that owns [rule] (see [createMockupRule]); the activity is launched here, after the qualifiers are
 * applied, so window size class and density match the device.
 */
fun captureMockup(
    rule: ComposeTestRule,
    name: String,
    device: MockDevice,
    dark: Boolean,
    content: @Composable () -> Unit,
) {
    RuntimeEnvironment.setQualifiers(device.qualifiers(dark))
    val scenario = ActivityScenario.launch(ComponentActivity::class.java)
    scenario.onActivity { a ->
        a.setContent { HalTheme(darkTheme = dark) { DeviceFrame(device, content) } }
    }
    rule.waitForIdle()
    File(MOCKUP_OUT_DIR).mkdirs()
    rule.onRoot().captureRoboImage(
        "$MOCKUP_OUT_DIR/$name-${device.id}-${if (dark) "dark" else "light"}.png",
    )
    scenario.close()
}

@Composable
private fun DeviceFrame(device: MockDevice, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("12:30", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                for (v in listOf(Icons.Filled.Wifi, Icons.Filled.SignalCellularAlt, Icons.Filled.BatteryFull)) {
                    Icon(v, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        if (device.gestureNav) {
            Box(Modifier.fillMaxWidth().height(24.dp).background(MaterialTheme.colorScheme.surface), Alignment.Center) {
                Box(
                    Modifier.width(108.dp).height(4.dp)
                        .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}
