package dev.duma.android.hal.plugins.sunmi.statuslight

import dev.duma.android.hal.descriptor.*
import java.io.File
import kotlin.test.*

class GeneratedContractTest {
    @Test fun export() {
        val spec = SunmiStatusLightPluginHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(spec))
        assertTrue(spec.methods.isNotEmpty())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }

    @Test fun aliasesCoverProviderFeatures() {
        val routes = SunmiStatusLightPluginHal.routes.implement(dev.duma.android.hal.interfaces.light,
            SunmiStatusLightPluginHal.aliases, SunmiStatusLightPluginHal.contract.bindings.single().features)
        assertEquals(SunmiStatusLightPluginHal.routes.size * 2, routes.size)
    }
}
