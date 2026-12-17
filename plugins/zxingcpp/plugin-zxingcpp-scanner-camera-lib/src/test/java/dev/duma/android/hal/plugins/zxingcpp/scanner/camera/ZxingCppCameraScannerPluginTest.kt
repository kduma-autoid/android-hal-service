package dev.duma.android.hal.plugins.zxingcpp.scanner.camera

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

class ZxingCppCameraScannerPluginTest {
    private val plugin = ZxingCppCameraScannerPlugin()

    @Test fun `the plugin is a stable barcodeScanner below the Sunmi camera scanner`() {
        val descriptor = plugin.getDescriptor()
        assertEquals("zxingcpp.scanner.camera", plugin.pluginId)
        assertFalse(descriptor.experimental)
        assertTrue(descriptor.allMethods.none { it.experimental })
        assertEquals("barcodeScanner", descriptor.interfaces.single().interfaceId)
        assertEquals(30, descriptor.interfaces.single().priority)
    }

    @Test fun `the descriptor has no symbology options, and its examples match the symbology table`() {
        val methods = plugin.getDescriptor().allMethods.associateBy { it.name.removePrefix("${plugin.pluginId}.") }
        assertEquals(
            setOf("trigger", "stop", "startContinuous", "getStatus", "getDeviceInfo", "getSymbologies", "setSymbologies",
                "isIllumination", "setIllumination", "isPreview", "setPreview", "getDuplicateFilter", "setDuplicateFilter", "isBeep", "setBeep", "beep"),
            methods.keys,
        )
        val symbologies = Json.parseToJsonElement(methods.getValue("getSymbologies").examples.first().output.toString()).jsonObject
        assertEquals(ZxingCppSettings.symbologies.keys, symbologies.keys)
        assertEquals(symbologies, Json.parseToJsonElement(methods.getValue("setSymbologies").examples.first().input.toString()).jsonObject)
        assertEquals(ZxingCppSettings.symbologies.size, ZxingCppSettings.parseSymbologies(symbologies).size)
        assertEquals(setOf("decoderVersion", "cameraId", "facing", "width", "height", "flash"),
            Json.parseToJsonElement(methods.getValue("getDeviceInfo").examples.first().output.toString()).jsonObject.keys)
        assertEquals(setOf("barcode", "stateChanged", "error"), plugin.getDescriptor().allEvents.map { it.name.removePrefix("${plugin.pluginId}.") }.toSet())
    }

    @Test fun `every symbology has a decoder format, and only ITF and the rare ones are off from the factory`() {
        assertEquals(ZxingCppSettings.symbologies.values.map { it.symbol }.toSet(), ZxingCppSettings.formats.keys)
        val off = ZxingCppSettings.factorySymbologies.filterValues { it.toString() == "false" }.keys
        assertEquals(setOf("ITF", "GS1_DATABAR_LIMITED", "MICRO_PDF417"), off)
        assertTrue(ZxingCppSettings.factoryValues.keys.all { it.config == DecoderSettings.ENABLE })
    }

    @Test fun `results map to interface formats and AIM ids`() {
        assertEquals("EAN13" to "]E0", ZxingCppSettings.describe(BarcodeDecoder.Decoded(Sym.EAN13, ByteArray(0))))
        assertEquals("UPC_A" to "]E0", ZxingCppSettings.describe(BarcodeDecoder.Decoded(Sym.UPCA, ByteArray(0))))
        assertEquals("QR_CODE" to "]Q1", ZxingCppSettings.describe(BarcodeDecoder.Decoded(Sym.QRCODE, ByteArray(0))))
        assertEquals("CODE128" to "]C1", ZxingCppSettings.describe(BarcodeDecoder.Decoded(Sym.CODE128, ByteArray(0), "]C1")))
        for (name in listOf("DATA_BAR_STK", "DATA_BAR_OMNI")) assertEquals(Sym.DATABAR, ZxingCppSettings.symbol(name))
        assertEquals(Sym.I25, ZxingCppSettings.symbol("ITF_14"))
        assertEquals(Sym.EAN13, ZxingCppSettings.symbol("ISBN"))
        assertEquals(Sym.NONE, ZxingCppSettings.symbol("MAXI_CODE"))
        // Every format HAL asks zxing-cpp for maps back to the symbology it was asked for.
        for ((symbol, formats) in ZxingCppSettings.formats) for (format in formats) assertEquals(symbol, ZxingCppSettings.symbol(format.name))
    }

    @Test fun `without initialization methods fail cleanly and options are not offered`() = runTest {
        assertEquals("bad_request", (plugin.execute("${plugin.pluginId}.setSymbologies", """{"HANXIN":true}""") as CommandResult.Failure).code)
        assertEquals("unavailable", (plugin.execute("${plugin.pluginId}.trigger", "{}") as CommandResult.Failure).code)
        assertEquals("unsupported_method", (plugin.execute("${plugin.pluginId}.getSymbologyOptions", "{}") as CommandResult.Failure).code)
    }

    @Test fun `UPC-A and UPC-E are reported in their own length, as the other decoders do`() {
        val all = ZxingCppSettings.formats.keys
        assertEquals(Sym.UPCA to "036000291452", ZxingCppSettings.normalize(Sym.EAN13, "0036000291452", all))
        assertEquals(Sym.EAN13 to "0036000291452", ZxingCppSettings.normalize(Sym.EAN13, "0036000291452", all - Sym.UPCA))
        // UPC-A with EAN-13 off: still UPC-A, which the decoder then keeps.
        assertEquals(Sym.UPCA to "036000291452", ZxingCppSettings.normalize(Sym.EAN13, "0036000291452", all - Sym.EAN13))
        assertEquals(Sym.EAN13 to "5901234123457", ZxingCppSettings.normalize(Sym.EAN13, "5901234123457", all))
        assertEquals(Sym.UPCE to "01234565", ZxingCppSettings.normalize(Sym.UPCE, "0012345000065", all))
        // One of each UPC-E pattern (last digit 0-2, 3, 4, 5-9), and number system 1.
        assertEquals("01234565", ZxingCppSettings.compressUpcE("012345000065"))
        assertEquals("04252614", ZxingCppSettings.compressUpcE("042100005264"))
        assertEquals("01234133", ZxingCppSettings.compressUpcE("012300000413"))
        assertEquals("01234145", ZxingCppSettings.compressUpcE("012340000015"))
        assertEquals("11234562", ZxingCppSettings.compressUpcE("112345000062"))
        assertEquals(null, ZxingCppSettings.compressUpcE("036000291452"))
    }
}
