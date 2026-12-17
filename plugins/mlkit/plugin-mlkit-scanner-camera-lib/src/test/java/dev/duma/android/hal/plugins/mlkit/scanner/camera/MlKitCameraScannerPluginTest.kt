package dev.duma.android.hal.plugins.mlkit.scanner.camera

import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.plugins.common.camerascanner.BarcodeDecoder
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MlKitCameraScannerPluginTest {
    private val plugin = MlKitCameraScannerPlugin()

    @Test fun `the plugin is a stable barcodeScanner below the Sunmi camera scanner`() {
        val descriptor = plugin.getDescriptor()
        assertEquals("mlkit.scanner.camera", plugin.pluginId)
        assertFalse(descriptor.experimental)
        assertTrue(descriptor.allMethods.none { it.experimental })
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(35, descriptor.interfaces.single().priority)
    }

    @Test fun `the descriptor has no symbology options, and its examples match the symbology table`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(
            setOf("trigger", "stop", "startContinuous", "getStatus", "getDeviceInfo", "getSymbologies", "setSymbologies",
                "isIllumination", "setIllumination", "isPreview", "setPreview", "getDuplicateFilter", "setDuplicateFilter", "isBeep", "setBeep", "beep"),
            methods.keys,
        )
        val symbologies = Json.parseToJsonElement(methods.getValue("getSymbologies").examples.first().output.toString()).jsonObject
        assertEquals(MlKitSettings.symbologies.keys, symbologies.keys)
        assertEquals(symbologies, Json.parseToJsonElement(methods.getValue("setSymbologies").examples.first().input.toString()).jsonObject)
        assertEquals(MlKitSettings.symbologies.size, MlKitSettings.parseSymbologies(symbologies).size)
        assertEquals(setOf("decoderVersion", "cameraId", "facing", "width", "height", "flash"),
            Json.parseToJsonElement(methods.getValue("getDeviceInfo").examples.first().output.toString()).jsonObject.keys)
        assertEquals(setOf("barcode", "stateChanged", "error"), plugin.getDescriptor().allEvents.map { it.name.removePrefix("${plugin.pluginId}.") }.toSet())
    }

    @Test fun `every symbology has a decoder format, and only ITF and the rare ones are off from the factory`() {
        assertEquals(MlKitSettings.symbologies.values.map { it.symbol }.toSet(), MlKitSettings.formats.keys)
        val off = MlKitSettings.factorySymbologies.filterValues { it.toString() == "false" }.keys
        assertEquals(setOf("ITF"), off)
        assertTrue(MlKitSettings.factoryValues.keys.all { it.config == DecoderSettings.ENABLE })
    }

    @Test fun `results map to interface formats and AIM ids`() {
        assertEquals("EAN13" to "]E0", MlKitSettings.describe(BarcodeDecoder.Decoded(Sym.EAN13, ByteArray(0))))
        assertEquals("UPC_A" to "]E0", MlKitSettings.describe(BarcodeDecoder.Decoded(Sym.UPCA, ByteArray(0))))
        assertEquals("QR_CODE" to "]Q1", MlKitSettings.describe(BarcodeDecoder.Decoded(Sym.QRCODE, ByteArray(0))))
        assertEquals("CODE128" to "]C1", MlKitSettings.describe(BarcodeDecoder.Decoded(Sym.CODE128, ByteArray(0), "]C1")))
        assertEquals(Sym.QRCODE, MlKitSettings.symbol(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE))
        assertEquals(Sym.NONE, MlKitSettings.symbol(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UNKNOWN))
    }

    @Test fun `without initialization methods fail cleanly and options are not offered`() = runTest {
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"HANXIN":true}""") as CommandResult.Failure).code)
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.getSymbologyOptions", "{}") as CommandResult.Failure).code)
    }
}
