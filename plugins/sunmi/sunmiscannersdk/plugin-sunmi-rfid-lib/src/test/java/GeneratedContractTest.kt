package dev.duma.android.hal.plugins.sunmi.rfid

import dev.duma.android.hal.descriptor.*
import java.io.File
import kotlin.test.*

class GeneratedContractTest {
    @Test fun export() {
        val spec = SunmiRfidPluginHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(spec), RfidResponse.models)
        assertTrue(spec.methods.isNotEmpty())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }
}
