package dev.duma.android.hal.plugins.generic.demo

import dev.duma.android.hal.descriptor.*
import java.io.File
import dev.duma.android.hal.contract.CommandResult
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class GeneratedContractTest {
    @Test fun export() {
        val spec = BaseDemoPluginHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(spec, DemoAlphaPlugin().description, DemoBetaPlugin().description))
        assertTrue(spec.methods.isNotEmpty())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }

    @Test fun routesBothProviders() = runTest {
        val input = """{"text":"Hello"}"""
        val alpha = DemoAlphaPlugin()
        assertEquals(CommandResult.Success("""{"result":"HELLO"}"""), alpha.execute("demo.echo", input))
        assertEquals(CommandResult.Success("""{"result":"olleH"}"""), DemoBetaPlugin().execute("demo.echo", input))
        assertIs<CommandResult.Failure>(alpha.execute("demo.echo", """{"text":true}"""))
        assertIs<CommandResult.Failure>(alpha.execute("invalid.echo", input))
    }
}
