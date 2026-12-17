package dev.duma.android.hal.plugins.sunmi.printerx.drawer

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.allMethods
import kotlinx.coroutines.runBlocking
import dev.duma.android.hal.descriptor.*
import dev.duma.android.hal.plugins.sunmi.printerx.drawer.handler.CashDrawerApiHandlerHal
import java.io.File
import kotlin.test.*

class DrawerDescriptorTest {
    @Test fun rejectsInvalidRequestsBeforeConnectingToPrinterX() = runBlocking {
        val plugin = SunmiPrinterXDrawerPlugin()
        for (input in listOf("{", "[]", """{"printerId":42}""", """{"unexpected":true}""")) {
            val result = plugin.execute("sunmi.printerx.drawer.isOpen", input)
            assertEquals(CommandResult.ErrorType.BAD_REQUEST, assertIs<CommandResult.Failure>(result).type)
        }
    }

    @Test fun exportAndCompare() {
        val contract = CashDrawerApiHandlerHal.contract
        val catalog = Catalog(SCHEMA_VERSION, listOf(contract))
        catalog.validate()
        val old = SunmiPrinterXDrawerPlugin().getDescriptor()
        assertEquals(listOf("sunmi.printerx.drawer.open", "sunmi.printerx.drawer.isOpen"), old.allMethods.map { it.name })
        assertEquals(listOf("direct", null), CashDrawerApiHandlerHal.routes.map { it.group })
        assertEquals("""{"printerId":""}""", old.allMethods.last().examples.first().input.toString())
        val file = File(checkNotNull(System.getProperty("hal.export.file")))
        file.parentFile?.mkdirs()
        file.writeText(contractJson.encodeToString(catalog))
    }
}
