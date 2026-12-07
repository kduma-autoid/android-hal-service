package dev.duma.android.hal.plugins.sunmi.scanner.camera

import dev.duma.android.hal.plugins.sunmi.scanner.camera.CameraScanSettings.Cfg
import dev.duma.android.hal.plugins.common.camerascanner.DecoderSettings.Key
import dev.duma.android.hal.plugins.common.camerascanner.Sym
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals

class CameraScanSettingsTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun `factory symbologies are the decoder's documented defaults`() {
        val on = CameraScanSettings.factorySymbologies.filterValues { it.toString() == "true" }.keys
        val off = CameraScanSettings.factorySymbologies.keys - on
        assertEquals(setOf("ITF", "CODE11", "GS1_DATABAR_LIMITED", "MICRO_PDF417", "HANXIN"), off)
        assertEquals(CameraScanSettings.factorySymbologies, CameraScanSettings.decodeSymbologies(CameraScanSettings.factoryValues))
        assertEquals(CameraScanSettings.factoryOptions, CameraScanSettings.decodeOptions(CameraScanSettings.factoryValues))
    }

    @Test fun `symbology switches become ENABLE settings and anything else is refused`() {
        assertEquals(
            mapOf(Key(Sym.I25, Cfg.ENABLE) to 1, Key(Sym.QRCODE, Cfg.ENABLE) to 0),
            CameraScanSettings.parseSymbologies(json("""{"ITF":true,"QR_CODE":false}""")),
        )
        assertThrows<IllegalArgumentException> { CameraScanSettings.parseSymbologies(json("{}")) }
        assertThrows<IllegalArgumentException> { CameraScanSettings.parseSymbologies(json("""{"MAXICODE":true}""")) }
        assertThrows<IllegalArgumentException> { CameraScanSettings.parseSymbologies(json("""{"ITF":1}""")) }
    }

    @Test fun `ISBN is one choice written to both decoder switches, never both on`() {
        assertEquals(mapOf(CameraScanSettings.ISBN to CameraScanSettings.ISBN_13), CameraScanSettings.parseOptions(json("""{"EAN13":{"isbn":"isbn13"}}""")))
        assertEquals(
            listOf(Triple(Sym.ISBN10, Cfg.ENABLE, 0), Triple(Sym.ISBN13, Cfg.ENABLE, 1)),
            CameraScanSettings.decoderWrites(CameraScanSettings.ISBN, CameraScanSettings.ISBN_13),
        )
        assertEquals(
            listOf(Triple(Sym.ISBN10, Cfg.ENABLE, 1), Triple(Sym.ISBN13, Cfg.ENABLE, 0)),
            CameraScanSettings.decoderWrites(CameraScanSettings.ISBN, CameraScanSettings.ISBN_10),
        )
        assertThrows<IllegalArgumentException> { CameraScanSettings.parseOptions(json("""{"EAN13":{"isbn":"both"}}""")) }
    }

    @Test fun `inverse reading is set per 2D symbology`() {
        assertEquals(mapOf(Key(Sym.QRCODE, Cfg.ENABLE_INVERSE) to 1), CameraScanSettings.parseOptions(json("""{"QR_CODE":{"inverse":"inverseOnly"}}""")))
        assertEquals(listOf(Triple(Sym.DATA_MATRIX, Cfg.ENABLE_INVERSE, 0)), CameraScanSettings.decoderWrites(Key(Sym.DATA_MATRIX, Cfg.ENABLE_INVERSE), 0))
        assertThrows<IllegalArgumentException> { CameraScanSettings.parseOptions(json("""{"PDF417":{"inverse":"auto"}}""")) }
    }

    @Test fun `results map to interface formats and AIM ids by symbology`() {
        assertEquals("EAN13" to "]E0", CameraScanSettings.describe(Sym.EAN13))
        assertEquals("EAN8" to "]E4", CameraScanSettings.describe(Sym.EAN8))
        assertEquals("UPC_E" to "]E0", CameraScanSettings.describe(Sym.UPCE))
        assertEquals("EAN13" to "]X0", CameraScanSettings.describe(Sym.ISBN13))
        assertEquals("EAN13" to "]X0", CameraScanSettings.describe(Sym.ISBN10))
        assertEquals("QR_CODE" to "]Q1", CameraScanSettings.describe(Sym.QRCODE))
        assertEquals("DATA_MATRIX" to "]d1", CameraScanSettings.describe(Sym.DATA_MATRIX))
        assertEquals("ITF" to "]I0", CameraScanSettings.describe(Sym.I25))
        assertEquals("UNKNOWN" to null, CameraScanSettings.describe(99))
    }

    @Test fun `UPC-E gets its number system back, as the other decoders report it`() {
        assertEquals("01234565", String(CameraScanSettings.normalize(Sym.UPCE, "1234565".toByteArray())))
        assertEquals("01234565", String(CameraScanSettings.normalize(Sym.UPCE, "01234565".toByteArray())))
        assertEquals("1234565", String(CameraScanSettings.normalize(Sym.EAN8, "1234565".toByteArray())))
    }
}
