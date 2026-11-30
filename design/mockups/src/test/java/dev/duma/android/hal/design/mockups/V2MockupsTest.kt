package dev.duma.android.hal.design.mockups

import dev.duma.android.hal.design.mockups.ui.v2.a.V2AHardwareInterfacesScreen
import dev.duma.android.hal.design.mockups.ui.v2.a.V2AInterfaceProvidersPhoneScreen
import dev.duma.android.hal.design.mockups.ui.v2.a.V2AOverviewScreen
import dev.duma.android.hal.design.mockups.ui.v2.b.V2BDeviceProvidersPhoneScreen
import dev.duma.android.hal.design.mockups.ui.v2.b.V2BHardwareDevicesPhoneScreen
import dev.duma.android.hal.design.mockups.ui.v2.b.V2BHardwareDevicesWideScreen
import dev.duma.android.hal.design.mockups.ui.v2.b.V2BOverviewScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val V2_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/v2"

/** Round 4: the two v2 concepts (fable-v2.md). One test per PNG. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class V2MockupsTest {
    @get:Rule val rule = createMockupRule()

    private fun shot(name: String, device: MockDevice, dark: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureMockup(rule, name, device, dark = dark, outDir = V2_OUT_DIR, content = content)

    // V2A
    @Test fun v2a_01_overview_phone_light() = shot("V2A-01-overview", MockDevice.Phone) { V2AOverviewScreen() }
    @Test fun v2a_02_overview_flex3_light() = shot("V2A-02-overview", MockDevice.Flex3) { V2AOverviewScreen() }
    @Test fun v2a_03_hardware_interfaces_flex3_light() = shot("V2A-03-hardware-interfaces", MockDevice.Flex3) { V2AHardwareInterfacesScreen() }
    @Test fun v2a_04_interface_providers_phone_light() = shot("V2A-04-interface-providers", MockDevice.Phone) { V2AInterfaceProvidersPhoneScreen() }
    @Test fun v2a_05_overview_flex3_dark() = shot("V2A-05-overview", MockDevice.Flex3, dark = true) { V2AOverviewScreen() }

    // V2B
    @Test fun v2b_01_overview_phone_light() = shot("V2B-01-overview", MockDevice.Phone) { V2BOverviewScreen() }
    @Test fun v2b_02_overview_flex3_light() = shot("V2B-02-overview", MockDevice.Flex3) { V2BOverviewScreen() }
    @Test fun v2b_03_hardware_devices_flex3_light() = shot("V2B-03-hardware-devices", MockDevice.Flex3) { V2BHardwareDevicesWideScreen() }
    @Test fun v2b_04_device_providers_phone_light() = shot("V2B-04-device-providers", MockDevice.Phone) { V2BDeviceProvidersPhoneScreen() }
    @Test fun v2b_05_hardware_devices_phone_dark() = shot("V2B-05-hardware-devices", MockDevice.Phone, dark = true) { V2BHardwareDevicesPhoneScreen() }
}
