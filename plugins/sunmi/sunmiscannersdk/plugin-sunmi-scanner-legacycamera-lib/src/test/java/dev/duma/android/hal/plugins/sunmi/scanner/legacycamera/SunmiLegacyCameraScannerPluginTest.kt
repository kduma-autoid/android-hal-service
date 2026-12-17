package dev.duma.android.hal.plugins.sunmi.scanner.legacycamera

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SunmiLegacyCameraScannerPluginTest {
    private val plugin = SunmiLegacyCameraScannerPlugin()

    @Test fun `the plugin is a barcodeScanner below the headless camera scanners`() {
        val descriptor = plugin.getDescriptor()
        assertFalse(descriptor.experimental)
        assertTrue(descriptor.allMethods.none { it.experimental })
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(25, descriptor.interfaces.single().priority)
    }

    @Test fun `the examples have every key the methods take and return`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(
            setOf("trigger", "stop", "getStatus", "getSymbologies", "setSymbologies", "isIllumination", "setIllumination", "isBeep", "setBeep"),
            methods.keys,
        )
        fun output(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().output.toString()).jsonObject
        fun params(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().input.toString()).jsonObject
        assertEquals(output("getSymbologies"), params("setSymbologies"))
        assertEquals(SunmiLegacyCameraScannerPlugin.SYMBOLOGY_EXTRAS.keys, output("getSymbologies").keys)
        assertEquals(SunmiLegacyCameraScannerPlugin.SYMBOLOGY_EXTRAS.size,
            SunmiLegacyCameraScannerPlugin.parseSymbologies(params("setSymbologies")).size)
        assertEquals(setOf("state", "available", "app", "illumination", "deviceBeep"), output("getStatus").keys)
        val events = plugin.getDescriptor().allEvents.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(setOf("barcode", "stateChanged", "error"), events.keys)
        assertEquals(setOf("data", "format", "rawData", "symbology"),
            Json.parseToJsonElement(events.getValue("barcode").examples.first().payload.toString()).jsonObject.keys)
    }

    @Test fun `Sunmi's symbol names map to HAL's formats`() {
        val cases = mapOf(
            "EAN-13" to "EAN13", "EAN13" to "EAN13", "EAN-8" to "EAN8", "UPC-A" to "UPC_A", "UPC-E" to "UPC_E",
            "Code 128" to "CODE128", "CODE-39" to "CODE39", "Code93" to "CODE93", "I2/5" to "ITF",
            "Interleaved 2 of 5" to "ITF", "Codabar" to "CODABAR", "QR Code" to "QR_CODE", "QR-Code" to "QR_CODE", "QRCODE" to "QR_CODE",
            "MicroQR" to "MICRO_QR", "DataMatrix" to "DATA_MATRIX", "PDF417" to "PDF417", "MicroPDF417" to "MICRO_PDF417",
            "Aztec" to "AZTEC", "DataBar" to "GS1_DATABAR", "DataBar-Exp" to "GS1_DATABAR_EXPANDED", "ISBN-13" to "EAN13",
            "Hanxin" to "HANXIN", "something new" to "UNKNOWN", "" to "UNKNOWN",
        )
        for ((name, format) in cases) assertEquals(format, SunmiLegacyCameraScannerPlugin.formatOf(name), name)
        assertEquals("UNKNOWN", SunmiLegacyCameraScannerPlugin.formatOf(null))
    }

    @Test fun `the light is on by default only where the camera is the scanner`() {
        for (model in listOf("T2mini", "T2mini_s", "D3 MINI", "D2mini", "T1mini")) {
            assertTrue(SunmiLegacyCameraScannerPlugin.lightByDefault(model), model)
        }
        for (model in listOf("L3", "FLEX 3", "T2", "V2s", null)) {
            assertFalse(SunmiLegacyCameraScannerPlugin.lightByDefault(model), "$model")
        }
    }

    @Test fun `without a context trigger is unavailable and invalid input is a bad request`() = runTest {
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.trigger", """{"timeout":5}""") as CommandResult.Failure).code)
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"ITF":1}""") as CommandResult.Failure).code)
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"FOO":true}""") as CommandResult.Failure).code)
        assertTrue(plugin.execute("${plugin.pluginId}.setSymbologies", """{"ITF":false}""") is CommandResult.Success)
        assertEquals("false", Json.parseToJsonElement((plugin.execute("${plugin.pluginId}.getSymbologies", "{}") as CommandResult.Success).body!!)
            .jsonObject.getValue("ITF").toString())
    }
}
