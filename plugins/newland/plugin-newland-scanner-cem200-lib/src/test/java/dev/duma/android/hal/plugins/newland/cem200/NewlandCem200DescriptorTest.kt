package dev.duma.android.hal.plugins.newland.cem200

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.KeyboardFilterRule
import dev.duma.android.hal.contract.allMethods
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class NewlandCem200DescriptorTest {
    private val plugin = NewlandCem200ScannerPlugin()

    @Test
    fun `the plugin provides barcodeScanner below the SS2222 and registers its keyboard`() {
        val descriptor = plugin.getDescriptor()
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(105, descriptor.interfaces.single().priority)
        assertEquals(listOf(KeyboardFilterRule.UsbDevice(0x1EAB, 0x1D22)), plugin.getKeyboardFilterRules())
    }

    @Test
    fun `the examples have every key the methods take and return`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        fun output(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().output.toString()).jsonObject
        fun params(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().input.toString()).jsonObject
        assertEquals(output("getSymbologies"), params("setSymbologies"))
        assertEquals(output("getSymbologyOptions"), params("setSymbologyOptions"))
        assertEquals(Cem200Settings.symbologies.keys, output("getSymbologies").keys)
        assertEquals(Cem200Settings.options.mapValues { it.value.keys }, output("getSymbologyOptions").mapValues { it.value.jsonObject.keys })
        assertEquals(output("getDeviceInfo"), output("getStatus").getValue("device").jsonObject)
    }

    @Test
    fun `without a scanner methods fail cleanly and unknown ones are unsupported`() = runTest {
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"AZTEC":1}""") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.rawCommand", "{}") as CommandResult.Failure).code)
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
    }

    @Test
    fun `formats follow the AIM id and the length of the data`() {
        assertEquals("EAN13", NewlandCem200ScannerPlugin.format("]E0", 13))
        assertEquals("UPC_A", NewlandCem200ScannerPlugin.format("]E0", 12))
        assertEquals("EAN13", NewlandCem200ScannerPlugin.format("]E0", 12, ean13WithoutCheckDigit = true))
        assertEquals("UPC_E", NewlandCem200ScannerPlugin.format("]E0", 8))
        assertEquals("EAN8", NewlandCem200ScannerPlugin.format("]E4", 13)) // EAN-8 with its 5-digit add-on
        assertEquals("EAN13", NewlandCem200ScannerPlugin.format("]E3", 18))
        assertEquals("EAN13", NewlandCem200ScannerPlugin.format("]X0", 8)) // ISSN
        assertEquals("CODE128", NewlandCem200ScannerPlugin.format("]C0", 12))
        assertEquals("QR_CODE", NewlandCem200ScannerPlugin.format("]Q1", 3))
        assertEquals("CODE93", NewlandCem200ScannerPlugin.format("]G0", 3))
    }
}
