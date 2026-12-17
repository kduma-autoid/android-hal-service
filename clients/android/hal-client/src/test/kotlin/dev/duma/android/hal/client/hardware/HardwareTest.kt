package dev.duma.android.hal.client.hardware

import dev.duma.android.hal.client.core.HalException
import kotlin.test.*

class HardwareTest {
    @Test fun omissionAndResponseDecoding() {
        assertEquals("{}", hardwareJson.encodeToString(SunmiPrinterxDrawerClient.IsOpenRequest()))
        assertFalse(decodeHardware<SunmiPrinterxDrawerClient.IsOpenResponse>("""{"result":false}""").result)
        assertFailsWith<HalException> { decodeHardware<SunmiPrinterxDrawerClient.IsOpenResponse>("{}") }
    }
}
