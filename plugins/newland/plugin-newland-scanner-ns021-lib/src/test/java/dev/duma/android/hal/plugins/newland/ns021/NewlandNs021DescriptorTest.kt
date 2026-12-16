package dev.duma.android.hal.plugins.newland.ns021

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.allMethods
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewlandNs021DescriptorTest {
    private val plugin = NewlandNs021ScannerPlugin()

    @Test
    fun `the plugin provides barcodeScanner below the CEM200 and swallows no keys`() {
        val descriptor = plugin.getDescriptor()
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(104, descriptor.interfaces.single().priority)
        assertEquals(emptyList(), plugin.getKeyboardFilterRules())
    }

    @Test
    fun `the examples have every key the methods take and return`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        fun output(name: String) = Json.parseToJsonElement(methods.getValue(name).exampleOutput).jsonObject
        fun params(name: String) = Json.parseToJsonElement(methods.getValue(name).exampleParameters).jsonObject
        assertEquals(output("getSymbologies"), params("setSymbologies"))
        assertEquals(output("getSymbologyOptions"), params("setSymbologyOptions"))
        assertEquals(Ns021Settings.symbologies.keys, output("getSymbologies").keys)
        assertEquals(output("getDeviceInfo"), output("getStatus").getValue("device").jsonObject)
    }

    @Test
    fun `the keyboard mode notice points at setup codes the plugin lists, each starting with FNC3`() {
        val ids = plugin.getSetupCodes().map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertTrue(ids.containsAll(Ns021SetupCodes.keyboardModeNotice.setupCodes))
        assertTrue(plugin.getSetupCodes().all { it.readerInit && it.content.startsWith("@") })
    }

    @Test
    fun `without a scanner methods fail cleanly and unknown ones are unsupported`() = runTest {
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"MICRO_QR":true}""") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.rawCommand", "{}") as CommandResult.Failure).code)
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
    }
}
