package dev.duma.android.hal.design.mockups

import dev.duma.android.hal.design.mockups.ui.spikes.s1.SettingsHomeScreen
import dev.duma.android.hal.design.mockups.ui.spikes.s1.SettingsTwoPaneScreen
import dev.duma.android.hal.design.mockups.ui.spikes.s2.DevicesPhoneScreen
import dev.duma.android.hal.design.mockups.ui.spikes.s2.DevicesSupportingPaneScreen
import dev.duma.android.hal.design.mockups.ui.spikes.s3.ControlRoomPhoneScreen
import dev.duma.android.hal.design.mockups.ui.spikes.s3.ControlRoomWideScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val SPIKE_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/spikes"

/** Round 3: alternative UI approaches (fable-spikes.md). One test per PNG. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SpikeMockupsTest {
    @get:Rule val rule = createMockupRule()

    private fun shot(name: String, device: MockDevice, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureMockup(rule, name, device, dark = false, outDir = SPIKE_OUT_DIR, content = content)

    @Test fun s1_01_settings_home_phone_light() = shot("S1-01-settings-home", MockDevice.Phone) { SettingsHomeScreen() }
    @Test fun s1_02_settings_two_pane_pos_light() = shot("S1-02-settings-two-pane", MockDevice.Pos) { SettingsTwoPaneScreen() }
    @Test fun s2_01_devices_phone_light() = shot("S2-01-devices", MockDevice.Phone) { DevicesPhoneScreen() }
    @Test fun s2_02_devices_supporting_pane_flex3_light() = shot("S2-02-devices-supporting-pane", MockDevice.Flex3) { DevicesSupportingPaneScreen() }
    @Test fun s3_01_control_room_flex3_light() = shot("S3-01-control-room", MockDevice.Flex3) { ControlRoomWideScreen() }
    @Test fun s3_02_control_room_phone_light() = shot("S3-02-control-room", MockDevice.Phone) { ControlRoomPhoneScreen() }
}
