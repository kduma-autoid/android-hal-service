package dev.duma.android.hal.plugins.sunmi.tms.led.handler

import dev.duma.android.hal.descriptor.*
import java.io.File
import kotlin.test.*

class GeneratedContractTest {
    @Test fun export() {
        val spec = RgbLedHandlerHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(spec))
        assertTrue(spec.methods.isNotEmpty())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }

    @Test fun aliasesCoverProviderFeatures() {
        val routes = RgbLedHandlerHal.routes.implement(dev.duma.android.hal.interfaces.light,
            RgbLedHandlerHal.aliases, RgbLedHandlerHal.contract.bindings.single().features)
        assertEquals(RgbLedHandlerHal.routes.size * 2, routes.size)
    }
}
