package dev.duma.android.hal.design.mockups

import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SampleScreenMockupTest {
    @get:Rule val rule = createMockupRule()

    @Test fun phoneLight() = captureMockup(rule, "sample", MockDevice.Phone, dark = false) { SampleScreen() }
    @Test fun phoneDark() = captureMockup(rule, "sample", MockDevice.Phone, dark = true) { SampleScreen() }
    @Test fun posLight() = captureMockup(rule, "sample", MockDevice.Pos, dark = false) { SampleScreen() }
    @Test fun phoneLightDialog() =
        captureMockup(rule, "sample-dialog", MockDevice.Phone, dark = false) { SampleScreen(showDialog = true) }
}
