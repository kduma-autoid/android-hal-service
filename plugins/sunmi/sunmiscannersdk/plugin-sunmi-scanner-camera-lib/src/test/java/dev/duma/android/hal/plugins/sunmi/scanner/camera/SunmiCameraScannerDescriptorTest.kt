package dev.duma.android.hal.plugins.sunmi.scanner.camera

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

class SunmiCameraScannerDescriptorTest {
    private val plugin = SunmiCameraScannerPlugin()

    @Test fun `the plugin is not experimental, lowest of the barcodeScanner providers, in every build`() = runTest {
        val descriptor = plugin.getDescriptor()
        assertFalse(descriptor.experimental)
        assertTrue(descriptor.allMethods.none { it.experimental })
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(40, descriptor.interfaces.single().priority)
    }

    @Test fun `the examples have every key the methods take and return`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(
            setOf("trigger", "stop", "startContinuous", "getStatus", "getDeviceInfo", "getSymbologies", "setSymbologies",
                "getSymbologyOptions", "setSymbologyOptions", "isIllumination", "setIllumination", "isPreview", "setPreview", "getDuplicateFilter", "setDuplicateFilter", "isBeep", "setBeep", "beep"),
            methods.keys,
        )
        fun output(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().output.toString()).jsonObject
        fun params(name: String) = Json.parseToJsonElement(methods.getValue(name).examples.first().input.toString()).jsonObject
        assertEquals(output("getSymbologies"), params("setSymbologies"))
        assertEquals(output("getSymbologyOptions"), params("setSymbologyOptions"))
        assertEquals(CameraScanSettings.symbologies.keys, output("getSymbologies").keys)
        assertEquals(CameraScanSettings.options.mapValues { it.value.keys }, output("getSymbologyOptions").mapValues { it.value.jsonObject.keys })
        // What is read can be written back.
        assertEquals(CameraScanSettings.symbologies.size, CameraScanSettings.parseSymbologies(params("setSymbologies")).size)
        assertEquals(CameraScanSettings.options.values.sumOf { it.size }, CameraScanSettings.parseOptions(params("setSymbologyOptions")).size)
        assertEquals(setOf("state", "available", "session", "illumination", "deviceBeep", "preview", "previewAllowed", "previewShown", "cameraService"), output("getStatus").keys)
        assertEquals(setOf("decoderVersion", "cameraId", "facing", "width", "height", "flash"), output("getDeviceInfo").keys)
        assertEquals(setOf("enabled"), output("isIllumination").keys)
        assertEquals(setOf("enabled"), params("setIllumination").keys)
        assertEquals(output("getDuplicateFilter"), params("setDuplicateFilter"))
        assertEquals(setOf("mode", "timeoutMs"), output("getDuplicateFilter").keys)
        val events = plugin.getDescriptor().allEvents.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(setOf("barcode", "stateChanged", "error"), events.keys)
        assertEquals(setOf("data", "format", "rawData", "aimId"), Json.parseToJsonElement(events.getValue("barcode").examples.first().payload.toString()).jsonObject.keys)
    }

    @Test fun `without initialization methods fail cleanly and invalid input is a bad request`() = runTest {
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"ITF":1}""") as CommandResult.Failure).code)
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.trigger", """{"timeout":5}""") as CommandResult.Failure).code)
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.configure", "{}") as CommandResult.Failure).code)
    }
}
