package dev.duma.android.hal.plugins.sunmi.scanner.ss2222

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.allMethods
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SunmiSs2222DescriptorTest {
    @Test fun `provider is available in both editions while diagnostics need development and super`() = runTest {
        val plugin = SunmiSs2222ScannerPlugin()
        val descriptor = plugin.getDescriptor()
        assertFalse(descriptor.experimental)
        assertEquals(110, descriptor.interfaces.single().priority)
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        for (operation in listOf("readParam", "setParams", "rawCommand")) {
            val method = descriptor.allMethods.find { it.name == "${plugin.pluginId}.$operation" }
            if (BuildConfig.WITH_EXPERIMENTAL) {
                assertTrue(method!!.experimental)
                assertTrue(method.superRequired)
            } else {
                assertEquals(null, method)
                assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.$operation", "{}") as CommandResult.Failure).code)
            }
        }
    }

    @Test fun `the examples have every key the methods take and return`() = runTest {
        val plugin = SunmiSs2222ScannerPlugin()
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        fun output(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().output.toString()).jsonObject
        fun params(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().input.toString()).jsonObject

        val status = plugin.execute("${plugin.pluginId}.getStatus", "{}") as CommandResult.Success
        assertEquals(Json.parseToJsonElement(status.body!!).jsonObject.keys, output("getStatus").keys)
        assertEquals(output("getDeviceInfo"), output("getStatus").getValue("device").jsonObject)
        assertEquals(setOf("model", "productId", "hardwareVersion", "firmwareVersion"), output("getDeviceInfo").keys)

        assertEquals(Ss2222Parameters.symbologies.keys, output("getSymbologies").keys)
        assertEquals(
            Ss2222SymbologyOptions.all.mapValues { it.value.keys },
            output("getSymbologyOptions").mapValues { it.value.jsonObject.keys },
        )
        // What is read can be written back, and the examples do not turn anything on.
        assertEquals(output("getSymbologies"), params("setSymbologies"))
        assertEquals(output("getSymbologyOptions"), params("setSymbologyOptions"))
        assertEquals(Ss2222Parameters.symbologies.values.toSet(), Ss2222Parameters.symbologies(params("setSymbologies")).keys)
        assertEquals(Ss2222SymbologyOptions.maxValues.keys, Ss2222SymbologyOptions.parse(params("setSymbologyOptions")).keys)
        // Read from a scanner with its factory settings.
        assertEquals(setOf("EAN13", "CODE128", "QR_CODE"), output("getSymbologies").filterValues { it.toString() == "true" }.keys)
        assertEquals(
            setOf(0x22, 0x23, 0x28, 0x29, 0xF216, 0xF280),
            Ss2222SymbologyOptions.all.values.flatMap { it.values }.filter { it.factory != 0 }.map { it.id }.toSet(),
        )
    }

    @Test fun `the scanner's keyboard is registered with HAL's keyboard filter by its USB id`() {
        // No accessibility service of its own any more: HAL's single filter swallows these keys.
        assertEquals(
            listOf(KeyboardFilterRule.UsbDevice(vendorId = 0x324F, productId = 0x0113)),
            SunmiSs2222ScannerPlugin().getKeyboardFilterRules(),
        )
    }

    @Test fun `invalid writes are rejected even with no hardware and unknown interface methods stay unsupported`() = runTest {
        val plugin = SunmiSs2222ScannerPlugin()
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"permanent":true}""") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("barcodeScanner.factoryReset", "{}") as CommandResult.Failure).code)
    }
}
