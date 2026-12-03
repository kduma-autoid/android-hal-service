package dev.duma.android.hal.design.mockups

import androidx.compose.runtime.Composable
import dev.duma.android.hal.design.mockups.ui.round9.AccessScreenR9
import dev.duma.android.hal.design.mockups.ui.round9.AccessVariant
import dev.duma.android.hal.design.mockups.ui.round9.HardwareScreenR9
import dev.duma.android.hal.design.mockups.ui.round9.HwVariant
import dev.duma.android.hal.design.mockups.ui.round9.OverviewRunningScreen
import dev.duma.android.hal.design.mockups.ui.round9.OverviewStoppedScreen
import dev.duma.android.hal.design.mockups.ui.round9.ServerSettingsDialogTablet
import dev.duma.android.hal.design.mockups.ui.round9.ServerSettingsFullScreen
import dev.duma.android.hal.design.mockups.ui.round9.SettingsGroup
import dev.duma.android.hal.design.mockups.ui.round9.SettingsHubPhone
import dev.duma.android.hal.design.mockups.ui.round9.SettingsTwoPane
import dev.duma.android.hal.design.mockups.ui.round9.StoppedVariant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

const val ROUND9_OUT_DIR = "/home/vercel-sandbox/android-hal-service/.context/ui-review/screens/round9"

/** Round 9 proposals (fable-round9.md): R9-01..R9-10 recommended, R9-V-* alternative variants. Dark only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class Round9MockupsTest {
    @get:Rule val rule = createMockupRule()

    private fun shot(name: String, device: MockDevice, content: @Composable () -> Unit) =
        captureMockup(rule, name, device, dark = true, outDir = ROUND9_OUT_DIR, content = content)

    // Recommended mockups.
    @Test fun r01() = shot("R9-01-overview-stopped", MockDevice.Phone360) { OverviewStoppedScreen(StoppedVariant.A) }
    @Test fun r02() = shot("R9-02-overview-stopped", MockDevice.Tablet) { OverviewStoppedScreen(StoppedVariant.A) }
    @Test fun r03() = shot("R9-03-overview-running", MockDevice.Phone360) { OverviewRunningScreen() }
    @Test fun r04() = shot("R9-04-hardware-plugins", MockDevice.Phone360) { HardwareScreenR9(HwVariant.PluginsB) }
    @Test fun r05() = shot("R9-05-hardware-interfaces", MockDevice.Phone360) { HardwareScreenR9(HwVariant.InterfacesC) }
    @Test fun r06() = shot("R9-06-access-tokens", MockDevice.Tablet) { AccessScreenR9(AccessVariant.A) }
    @Test fun r06b() = shot("R9-06b-access-tokens-empty", MockDevice.Tablet) { AccessScreenR9(AccessVariant.AEmpty) }
    @Test fun r07() = shot("R9-07-settings-hub", MockDevice.Phone360) { SettingsHubPhone() }
    @Test fun r08() = shot("R9-08-settings-security", MockDevice.Tablet) { SettingsTwoPane(SettingsGroup.Security) }
    @Test fun r09() = shot("R9-09-server-settings", MockDevice.Phone360) { ServerSettingsFullScreen() }
    @Test fun r10() = shot("R9-10-server-settings", MockDevice.Tablet) { ServerSettingsDialogTablet() }

    // Alternative variants.
    @Test fun vStoppedB() = shot("R9-V-stopped-B", MockDevice.Phone360) { OverviewStoppedScreen(StoppedVariant.B) }
    @Test fun vStoppedC() = shot("R9-V-stopped-C", MockDevice.Phone360) { OverviewStoppedScreen(StoppedVariant.C) }
    @Test fun vStoppedAUnexpected() = shot("R9-V-stopped-A-unexpected", MockDevice.Phone360) { OverviewStoppedScreen(StoppedVariant.AUnexpected) }
    @Test fun vHardwareA() = shot("R9-V-hardware-A", MockDevice.Phone360) { HardwareScreenR9(HwVariant.PluginsA) }
    @Test fun vHardwareC() = shot("R9-V-hardware-C", MockDevice.Phone360) { HardwareScreenR9(HwVariant.InterfacesFirst) }
    @Test fun vAccessB() = shot("R9-V-access-B", MockDevice.Tablet) { AccessScreenR9(AccessVariant.B) }
    @Test fun vAccessC() = shot("R9-V-access-C", MockDevice.Tablet) { AccessScreenR9(AccessVariant.C) }
}
