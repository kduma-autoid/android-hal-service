package dev.duma.android.hal.plugins.sunmi.nfc

import dev.duma.android.hal.descriptor.*
import java.io.File
import kotlin.test.*

class GeneratedContractTest {
    @Test fun export() {
        val spec = SunmiNfcPluginHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(spec), NfcSnapshotShape.models)
        catalog.validate()
        assertEquals(spec.methods.first().outputs, spec.events.single().payload)
        assertTrue(spec.methods.isNotEmpty())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }
}
