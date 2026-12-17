package dev.duma.android.hal.export

import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.*

class ExportTest {
    @Test fun deterministicExport(@TempDir dir: File) {
        val command = Command("sample.stop", "Stop", "sample", listOf(CommandExample("Idle", buildJsonObject {})))
        val catalog = Catalog(SCHEMA_VERSION, listOf(Contract("sample", "Sample", "Host sample", 1, listOf(command))))
        val variants = dir.resolve("variants")
        export(catalog, dir, variants)
        assertEquals(catalog, contractJson.decodeFromString<Catalog>(dir.resolve("catalog.json").readText()))
        assertEquals(4, variants.listFiles()!!.size)
        assertTrue(dir.resolve("schemas/sample.stop.input.json").exists())
        assertFailsWith<IllegalArgumentException> { combine(listOf(catalog, catalog)) }
        export(combine(emptyList()), dir, variants)
        assertTrue(dir.resolve("schemas").listFiles()!!.isEmpty())
    }
}
